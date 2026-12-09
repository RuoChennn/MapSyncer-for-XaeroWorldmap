package com.mapsyncer.client;

import com.mapsyncer.network.NetworkHandler;
import com.mapsyncer.network.NetworkManager;
import com.mapsyncer.network.payload.ChunkMapData;
import com.mapsyncer.network.payload.SyncFlowControl;
import com.mapsyncer.network.payload.SyncRequestPayload;
import com.mapsyncer.server.SyncDispatchBackpressure;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Regression tests for server dispatch backpressure and bounded client write queue. */
public final class SyncBackpressureRegression {

    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) {
            throw new AssertionError(message);
        }
    }

    private static byte[] validRegionZip() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("region"));
            zip.write(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        Path fixtures = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(fixtures);

        // 1. Batch threshold calculation: caps memory and avoids int overflow
        check(SyncDispatchBackpressure.computeBatchThreshold(900_000, 0) == 900_000,
                "unlimited speed uses single packet threshold");
        check(SyncDispatchBackpressure.computeBatchThreshold(900_000, 2048) == 1_800_000,
                "normal speed limit keeps packet-aligned batching");
        check(SyncDispatchBackpressure.computeBatchThreshold(1_000_000, 100_000)
                == SyncDispatchBackpressure.DEFAULT_MAX_IN_FLIGHT_BYTES,
                "high speed limit caps batch memory");
        check(SyncDispatchBackpressure.computeBatchThreshold(1_000_000, Integer.MAX_VALUE)
                == SyncDispatchBackpressure.DEFAULT_MAX_IN_FLIGHT_BYTES,
                "extreme speed limit must not overflow int");

        // 2. Oversized single packet does not deadlock when inFlightPackets == 0
        SyncDispatchBackpressure oversized = new SyncDispatchBackpressure(2, 1024, 5);
        check(oversized.acquire(4096, () -> true, () -> true),
                "single packet larger than byte budget must still be allowed when idle");
        check(oversized.inFlightPackets() == 1 && oversized.inFlightBytes() == 4096,
                "in-flight counters track oversized packet");
        oversized.release(4096);
        check(oversized.inFlightPackets() == 0 && oversized.inFlightBytes() == 0,
                "release resets in-flight counters");

        // 3. Packet/byte caps & Netty channel writability backpressure across 1,500 regions
        final int totalRegions = 1500;
        final int packetBytes = 512;
        SyncDispatchBackpressure limiter = new SyncDispatchBackpressure(4, 2048, 2);
        AtomicBoolean writable = new AtomicBoolean(false);
        AtomicInteger dispatched = new AtomicInteger();
        AtomicInteger maxPacketsObserved = new AtomicInteger();
        AtomicLong maxBytesObserved = new AtomicLong();
        CountDownLatch firstBlocked = new CountDownLatch(1);
        CountDownLatch allDone = new CountDownLatch(totalRegions);

        Thread producer = new Thread(() -> {
            for (int i = 0; i < totalRegions; i++) {
                if (i == 0) {
                    firstBlocked.countDown();
                }
                boolean acquired = limiter.acquire(packetBytes, () -> true, writable::get);
                if (!acquired) {
                    throw new AssertionError("unexpected abort at region " + i);
                }
                maxPacketsObserved.accumulateAndGet(limiter.inFlightPackets(), Math::max);
                maxBytesObserved.accumulateAndGet(limiter.inFlightBytes(), Math::max);
                dispatched.incrementAndGet();
                // Simulate async server-thread consumption
                Thread consumer = new Thread(() -> {
                    try {
                        Thread.sleep(0, 100_000);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    } finally {
                        limiter.release(packetBytes);
                        allDone.countDown();
                    }
                });
                consumer.setDaemon(true);
                consumer.start();
            }
        }, "test-sync-producer");
        producer.setDaemon(true);
        producer.start();

        check(firstBlocked.await(2, TimeUnit.SECONDS), "producer started");
        Thread.sleep(20);
        check(dispatched.get() == 0, "unwritable channel must hold back dispatch");
        writable.set(true);

        producer.join(15_000);
        check(!producer.isAlive(), "producer finished all 1500 regions");
        check(allDone.await(15, TimeUnit.SECONDS), "all 1500 regions released");
        check(dispatched.get() == totalRegions, "all 1500 regions dispatched");
        check(maxPacketsObserved.get() <= 4, "in-flight packets stayed within cap: " + maxPacketsObserved.get());
        check(maxBytesObserved.get() <= 2048, "in-flight bytes stayed within cap: " + maxBytesObserved.get());
        check(limiter.inFlightPackets() == 0 && limiter.inFlightBytes() == 0,
                "in-flight counters return to zero");

        // 4. Cancel immediately wakes a blocked producer without deadlock
        SyncDispatchBackpressure cancelLimiter = new SyncDispatchBackpressure(1, 512, 500);
        check(cancelLimiter.acquire(512, () -> true, () -> true), "first acquire fills budget");
        AtomicBoolean secondResult = new AtomicBoolean(true);
        CountDownLatch waiting = new CountDownLatch(1);
        Thread blockedProducer = new Thread(() -> {
            waiting.countDown();
            secondResult.set(cancelLimiter.acquire(512, () -> true, () -> true));
        });
        blockedProducer.setDaemon(true);
        blockedProducer.start();
        check(waiting.await(2, TimeUnit.SECONDS), "blocked producer entered wait");
        Thread.sleep(15);
        cancelLimiter.cancel();
        blockedProducer.join(2000);
        check(!blockedProducer.isAlive(), "cancel must unblock waiting producer promptly");
        check(!secondResult.get(), "cancelled acquire must return false");

        // 5. ClientSyncWriteQueue byte budget reservation logic
        AtomicLong counter = new AtomicLong(0);
        check(ClientSyncWriteQueue.tryReserveBytes(counter, 1000, 1500), "first reservation succeeds");
        check(!ClientSyncWriteQueue.tryReserveBytes(counter, 600, 1500), "exceeding byte budget returns false");
        check(counter.get() == 1000, "failed reservation does not mutate counter");
        check(ClientSyncWriteQueue.tryReserveBytes(counter, 500, 1500), "exact fit succeeds");
        check(counter.get() == 1500, "counter reflects reserved bytes");
        AtomicLong emptyCounter = new AtomicLong(0);
        check(!ClientSyncWriteQueue.tryReserveBytes(emptyCounter, 5000, 1500),
                "oversized writes must not bypass the memory bound");

        // Old peers still use the existing request/response layout. Only opted-in clients acknowledge data.
        SyncRequestPayload optedIn = SyncFlowControl.splitRequest(Map.of(), false, "null", false)[0];
        check(SyncFlowControl.supportsAcknowledgments(optedIn), "client advertises support");
        check(!SyncFlowControl.supportsAcknowledgments(new SyncRequestPayload(Map.of())),
                "legacy requests do not wait for acknowledgments");
        check(SyncFlowControl.packetId("ok") == 0, "legacy responses do not require acknowledgment");
        long packetId = SyncFlowControl.packetId(SyncFlowControl.responseStatus(42));
        SyncRequestPayload ack = SyncFlowControl.acknowledgment(packetId);
        check(packetId == 42 && SyncFlowControl.isAcknowledgment(ack) && ack.requestId() == packetId,
                "every flow-controlled response has a matching acknowledgment");
        SyncDispatchBackpressure window = new SyncDispatchBackpressure(true);
        check(window.acquire(512, () -> true, () -> true), "first response may be sent");
        window.expectAcknowledgment(packetId, 512);
        window.acknowledge(packetId + 1);
        check(window.inFlightPackets() == 1, "stale acknowledgment cannot advance the transfer");
        CountDownLatch waitingForWrite = new CountDownLatch(1);
        CountDownLatch nextBatch = new CountDownLatch(1);
        Thread next = new Thread(() -> {
            waitingForWrite.countDown();
            if (window.acquire(512, () -> true, () -> true)) {
                nextBatch.countDown();
                window.release(512);
            }
        });
        next.setDaemon(true);
        next.start();
        check(waitingForWrite.await(2, TimeUnit.SECONDS), "sender is waiting for the preceding write");
        check(!nextBatch.await(50, TimeUnit.MILLISECONDS), "next response waits for the client, with a writable channel");
        window.acknowledge(packetId);
        check(nextBatch.await(2, TimeUnit.SECONDS), "client write completion opens the next slot");
        next.join(2000);
        window.acknowledge(packetId);
        check(window.inFlightPackets() == 0 && window.inFlightBytes() == 0, "duplicate acknowledgment is harmless");

        AtomicLong sentAck = new AtomicLong();
        NetworkManager.initialize((NetworkHandler<?, ?>) Proxy.newProxyInstance(
                NetworkHandler.class.getClassLoader(), new Class<?>[]{NetworkHandler.class}, (proxy, method, args2) -> {
                    if (!method.getName().equals("sendToServer")) {
                        throw new AssertionError(method);
                    }
                    sentAck.set(((SyncRequestPayload) args2[0]).requestId());
                    return null;
                }));
        int generation = ClientSyncSession.get().generation();
        var batch = new ClientSyncWriteQueue.Batch(null, generation, packetId);
        batch.addWrite();
        batch.completeOne();
        check(sentAck.get() == 0, "an inline rejection cannot acknowledge before all submissions");
        batch.addWrite();
        batch.completeOne();
        check(sentAck.get() == 0, "ending submission cannot acknowledge unfinished writes");
        batch.completeOne();
        check(sentAck.get() == packetId, "the final write result acknowledges the batch");
        new ClientSyncWriteQueue.Batch(null, generation, packetId + 1).completeOne();
        check(sentAck.get() == packetId + 1, "fragment-only responses are acknowledged");

        // Hold all workers, then fill the waiting queue. Rejection must return without writing on the caller.
        byte[] zipBytes = validRegionZip();
        Path serverDir = fixtures.resolve("client-write-queue");
        Files.createDirectories(serverDir);
        int workers = Math.max(2, Runtime.getRuntime().availableProcessors() / 4);
        CountDownLatch busyWorkers = new CountDownLatch(workers);
        CountDownLatch releaseWorkers = new CountDownLatch(1);
        CountDownLatch writesDone = new CountDownLatch(ClientSyncWriteQueue.MAX_QUEUED_WRITES);
        AtomicInteger succeeded = new AtomicInteger();
        Thread receivingThread = Thread.currentThread();
        AtomicBoolean wroteOnCaller = new AtomicBoolean();
        try {
            for (int i = 0; i < workers; i++) {
                ClientSyncWriteQueue.submit(
                        new ChunkMapData(i, 0, "null", zipBytes, 1700000000L + i, Integer.MAX_VALUE),
                        serverDir, 1, null, true, null, generation, result -> {
                            if (result != null && Thread.currentThread() == receivingThread) {
                                wroteOnCaller.set(true);
                            }
                            busyWorkers.countDown();
                            try {
                                releaseWorkers.await();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        });
            }
            check(busyWorkers.await(10, TimeUnit.SECONDS), "all background workers are occupied");
            for (int i = 0; i < ClientSyncWriteQueue.MAX_QUEUED_WRITES; i++) {
                ClientSyncWriteQueue.submit(
                        new ChunkMapData(workers + i, 0, "null", zipBytes, 1700000000L + i, Integer.MAX_VALUE),
                        serverDir, 1, null, true, null, generation, result -> {
                            if (result != null) {
                                succeeded.incrementAndGet();
                            }
                            writesDone.countDown();
                        });
            }
            AtomicBoolean rejected = new AtomicBoolean();
            ClientSyncWriteQueue.submit(new ChunkMapData(
                    -1, 0, "null", zipBytes, 1700000000L, Integer.MAX_VALUE),
                    serverDir, 1, null, true, null, generation, result -> {
                        rejected.set(result == null);
                        if (result != null && Thread.currentThread() == receivingThread) {
                            wroteOnCaller.set(true);
                        }
                    });
            check(rejected.get() && !wroteOnCaller.get(), "saturation reports failure without caller-thread I/O");
        } finally {
            releaseWorkers.countDown();
        }
        check(writesDone.await(15, TimeUnit.SECONDS), "all accepted writes completed");
        check(succeeded.get() == ClientSyncWriteQueue.MAX_QUEUED_WRITES, "all accepted writes succeeded");
        check(!ClientSyncWriteQueue.hasPendingWrites(), "pending writes drained to zero");
        check(ClientSyncWriteQueue.queuedBytes() == 0, "queued bytes drained to zero");
        ClientSyncWriteQueue.shutdown();

        System.out.println("SyncBackpressureRegression: " + checks + " assertions passed");
    }
}
