package com.mapsyncer.client;

import com.mapsyncer.network.payload.ChunkMapData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 同步收包后的 region zip 异步写盘队列。
 * 文件 IO 与时间戳缓存更新在后台线程执行；Xaero 反射重载仍由调用方在主线程调度。
 */
public final class ClientSyncWriteQueue {

    private static final Logger LOGGER = LoggerFactory.getLogger(ClientSyncWriteQueue.class);

    private static final int IO_THREADS = Math.max(2, Runtime.getRuntime().availableProcessors() / 4);

    private static volatile ExecutorService executor = null;

    private static volatile AtomicInteger pendingWrites = new AtomicInteger(0);

    private ClientSyncWriteQueue() {}

    private static ExecutorService getExecutor() {
        ExecutorService current = executor;
        if (current != null && !current.isShutdown()) {
            return current;
        }
        synchronized (ClientSyncWriteQueue.class) {
            current = executor;
            if (current == null || current.isShutdown()) {
                executor = Executors.newFixedThreadPool(IO_THREADS, r -> {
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

    /**
     * 异步写入 region zip，并在 IO 线程更新内存中的时间戳缓存。
     * 若线程池不可用，仍会通过 callback 通知失败（result=null），避免同步状态悬挂。
     *
     * @param callback 写盘完成回调（在 IO 线程或当前线程调用）
     */
    public static void submit(ChunkMapData chunk, Path serverDir, int worldId,
            ClientTimestampCache tsCache, boolean integratedHost,
            String selectedMultiworld, int generation,
            Consumer<XaeroMapDataHandler.RegionWriteResult> callback) {
        final AtomicInteger writeCounter = pendingWrites;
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
                            synchronized (session) {
                                if (!session.isCurrent(generation)) {
                                    return false;
                                }
                                XaeroMapDataHandler.replaceRegionFile(source, prepared.outputFile());
                                if (tsCache != null) {
                                    Path dimensionDir = serverDir.resolve(chunk.dimension);
                                    String folder = dimensionDir.equals(prepared.mwDir())
                                            ? "" : prepared.mwDir().getFileName().toString();
                                    tsCache.update(ClientMapTargets.cacheKey(folder,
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
                writeCounter.decrementAndGet();
                invokeCallback(chunk, callback, result);
            }
        };

        try {
            getExecutor().execute(task);
        } catch (RejectedExecutionException e) {
            writeCounter.decrementAndGet();
            LOGGER.error("Sync write queue rejected task for ({}, {}), executor shutdown?",
                    chunk.regionX, chunk.regionZ, e);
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
                    ClientSyncSession session = ClientSyncSession.get();
                    synchronized (session) {
                        if (session.isCurrent(generation)) {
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

    public static void shutdown() {
        synchronized (ClientSyncWriteQueue.class) {
            if (executor != null) {
                executor.shutdownNow();
                executor = null;
            }
        }
        pendingWrites = new AtomicInteger(0);
        LOGGER.debug("ClientSyncWriteQueue shutdown");
    }
}
