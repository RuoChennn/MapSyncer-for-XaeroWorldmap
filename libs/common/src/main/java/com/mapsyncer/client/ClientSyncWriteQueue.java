package com.mapsyncer.client;

import com.mapsyncer.network.NetworkManager;
import com.mapsyncer.network.payload.ChunkMapData;
import com.mapsyncer.network.payload.SyncFlowControl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 同步收包后的 region zip 异步写盘队列。
 * 文件 IO 与时间戳缓存更新在后台线程执行；Xaero 反射重载仍由调用方在主线程调度。
 */
public final class ClientSyncWriteQueue {

    private static final Logger LOGGER = LoggerFactory.getLogger(ClientSyncWriteQueue.class);

    private static final Object REGION_PUBLICATION_LOCK = new Object();
    private static final Object TIMESTAMP_SAVE_LOCK = new Object();

    private static final int IO_THREADS = Math.max(2, Runtime.getRuntime().availableProcessors() / 4);

    static final int MAX_QUEUED_WRITES = 32;

    // One assembled region plus the remaining chunks from a single response.
    static final long MAX_QUEUED_BYTES = 33L * 1024L * 1024L;

    private static volatile ExecutorService executor = null;

    private static volatile AtomicInteger pendingWrites = new AtomicInteger(0);

    private static volatile AtomicLong queuedBytes = new AtomicLong(0L);

    private ClientSyncWriteQueue() {}

    /** Imported ZIPs have no trustworthy server timestamp or hash at this endpoint. */
    static void reuseServerMap(Path directory, String name, int generation) throws IOException {
        ClientSyncSession session = ClientSyncSession.get();
        if (!session.isCurrent(generation)) return;
        Path root = directory.toAbsolutePath().normalize();
        class Importer implements ServerMapCache.RegionPublisher {
            ClientTimestampCache cache;
            boolean dirty;

            @Override
            public void publish(Path temporary, Path destination) throws IOException {
                if (!session.isCurrent(generation)) return;
                if (cache == null) cache = ClientTimestampCache.getInstance(root);
                String key = ClientHashManager.buildRelativePath(destination, root);
                String scoped = ClientMapTargets.cacheKey(root, destination, key);
                synchronized (REGION_PUBLICATION_LOCK) {
                    if (!session.isCurrent(generation)) return;
                    Files.move(temporary, destination);
                    // Invalidate only after a successful move. A concurrent sync may have won.
                    if (cache.get(scoped) != null || cache.get(key) != null) {
                        cache.remove(scoped);
                        cache.remove(key);
                        dirty = true;
                    }
                }
            }
        }
        Importer importer = new Importer();
        try {
            ServerMapCache.reuse(root, name, () -> session.isCurrent(generation), importer);
        } finally {
            if (importer.dirty) {
                synchronized (TIMESTAMP_SAVE_LOCK) {
                    ClientTimestampCache active = ClientTimestampCache.getInstance(null);
                    if (active == null || active == importer.cache) importer.cache.save();
                }
            }
        }
    }

    private static ExecutorService getExecutor() {
        ExecutorService current = executor;
        if (current != null && !current.isShutdown()) {
            return current;
        }
        synchronized (ClientSyncWriteQueue.class) {
            current = executor;
            if (current == null || current.isShutdown()) {
                executor = new ThreadPoolExecutor(
                        IO_THREADS,
                        IO_THREADS,
                        0L,
                        TimeUnit.MILLISECONDS,
                        new LinkedBlockingQueue<>(MAX_QUEUED_WRITES),
                        r -> {
                            Thread t = new Thread(r, "mapsyncer-sync-io");
                            t.setDaemon(true);
                            return t;
                        });
                LOGGER.debug("ClientSyncWriteQueue executor (re)created");
            }
            return executor;
        }
    }

    public static boolean hasPendingWrites() {
        return pendingWrites.get() > 0;
    }

    public static long queuedBytes() {
        return queuedBytes.get();
    }

    static boolean tryReserveBytes(AtomicLong counter, int bytes, long limit) {
        int clamped = Math.max(0, bytes);
        while (true) {
            long current = counter.get();
            if (current + clamped > limit) {
                return false;
            }
            if (counter.compareAndSet(current, current + clamped)) {
                return true;
            }
        }
    }

    /**
     * 异步写入 region zip，并在 IO 线程更新内存中的时间戳缓存。
     * 队列饱和或线程池不可用时通过 callback 通知失败，避免在收包线程写盘。
     *
     * @param callback 写盘完成回调（在 IO 线程或当前线程调用）
     */
    public static void submit(ChunkMapData chunk, Path serverDir, int worldId,
            ClientTimestampCache tsCache, boolean integratedHost,
            String selectedMultiworld, int generation,
            Consumer<XaeroMapDataHandler.RegionWriteResult> callback) {
        final int chunkBytes = chunk != null && chunk.data != null ? chunk.data.length : 0;
        final AtomicInteger writeCounter = pendingWrites;
        final AtomicLong byteCounter = queuedBytes;
        if (!tryReserveBytes(byteCounter, chunkBytes, MAX_QUEUED_BYTES)) {
            invokeCallback(chunk, callback, null);
            return;
        }
        writeCounter.incrementAndGet();
        Runnable task = () -> {
            XaeroMapDataHandler.RegionWriteResult result = null;
            try {
                ClientSyncSession session = ClientSyncSession.get();
                if (!session.isCurrent(generation)) {
                    return;
                }
                result = XaeroMapDataHandler.writeChunkData(chunk, serverDir, worldId, integratedHost, selectedMultiworld,
                        (source, prepared) -> {
                            // Serialize old and new workers without making session invalidation wait for disk I/O.
                            synchronized (REGION_PUBLICATION_LOCK) {
                                if (!session.isCurrent(generation)) {
                                    return false;
                                }
                                XaeroMapDataHandler.replaceRegionFile(source, prepared.outputFile());
                                if (!session.isCurrent(generation)) {
                                    return false;
                                }
                                if (tsCache != null) {
                                    tsCache.update(ClientMapTargets.cacheKey(serverDir, prepared.outputFile(),
                                            XaeroMapDataHandler.buildRelativePathForCache(chunk)),
                                            chunk.timestampSeconds, prepared.crc32Hash());
                                }
                                XaeroMapDataHandler.clearRegionCacheFiles(prepared.mwDir(),
                                        new XaeroMapDataHandler.RegionCoord(chunk.regionX, chunk.regionZ, chunk.caveLayer));
                                return true;
                            }
                        });
            } catch (Exception e) {
                LOGGER.error("Async region write failed for ({}, {})", chunk.regionX, chunk.regionZ, e);
            } finally {
                byteCounter.addAndGet(-chunkBytes);
                writeCounter.decrementAndGet();
                invokeCallback(chunk, callback, result);
            }
        };

        try {
            getExecutor().execute(task);
        } catch (RejectedExecutionException e) {
            byteCounter.addAndGet(-chunkBytes);
            writeCounter.decrementAndGet();
            LOGGER.debug("Sync write queue rejected task for ({}, {})", chunk.regionX, chunk.regionZ);
            invokeCallback(chunk, callback, null);
        }
    }

    private static void invokeCallback(ChunkMapData chunk,
            Consumer<XaeroMapDataHandler.RegionWriteResult> callback,
            XaeroMapDataHandler.RegionWriteResult result) {
        try {
            callback.accept(result);
        } catch (Exception e) {
            LOGGER.error("Sync write callback failed for ({}, {})", chunk.regionX, chunk.regionZ, e);
        }
    }

    /** 异步持久化时间戳缓存（避免主线程阻塞）。 */
    public static void saveTimestampCacheAsync(ClientTimestampCache tsCache, int generation) {
        if (tsCache == null) {
            return;
        }
        try {
            getExecutor().execute(() -> {
                try {
                    synchronized (TIMESTAMP_SAVE_LOCK) {
                        if (ClientSyncSession.get().isCurrent(generation)) {
                            tsCache.save();
                        }
                    }
                } catch (Exception e) {
                    LOGGER.warn("Async timestamp cache save failed", e);
                }
            });
        } catch (RejectedExecutionException e) {
            LOGGER.warn("Async timestamp cache save rejected", e);
        }
    }

    /** Used on the client main thread to track when a response can be acknowledged. */
    static final class Batch {
        // Keep one count until submission ends, including packets containing only fragments.
        private int pending = 1;
        private final ClientTimestampCache timestampCache;
        private final int generation;
        private final long packetId;
        private boolean hasWrites;

        Batch(ClientTimestampCache timestampCache, int generation, long packetId) {
            this.timestampCache = timestampCache;
            this.generation = generation;
            this.packetId = packetId;
        }

        void addWrite() {
            hasWrites = true;
            pending++;
        }

        boolean hasWrites() {
            return hasWrites;
        }

        void completeOne() {
            ClientSyncSession session = ClientSyncSession.get();
            if (--pending != 0 || !session.isCurrent(generation)) {
                return;
            }
            if (hasWrites) {
                saveTimestampCacheAsync(timestampCache, generation);
            }
            if (packetId != 0) {
                session.noteResponse();
                NetworkManager.sendToServer(SyncFlowControl.acknowledgment(packetId));
            }
        }
    }

    public static void shutdown() {
        synchronized (ClientSyncWriteQueue.class) {
            if (executor != null) {
                executor.shutdownNow();
                executor = null;
            }
        }
        pendingWrites = new AtomicInteger(0);
        queuedBytes = new AtomicLong(0L);
        LOGGER.debug("ClientSyncWriteQueue shutdown");
    }
}
