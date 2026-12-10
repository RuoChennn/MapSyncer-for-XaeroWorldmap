package com.mapsyncer.server;

import java.util.function.BooleanSupplier;

/**
 * 服务端同步分发背压控制器：限制后台同步线程向主线程/网络层排队中的包数与字节数，
 * 避免同步上千个 region 时在任务队列或 Netty 发送缓冲中无限堆积导致 OOM。
 */
public final class SyncDispatchBackpressure {

    public static final int DEFAULT_MAX_IN_FLIGHT_PACKETS = 4;
    public static final long DEFAULT_MAX_IN_FLIGHT_BYTES = 4L * 1024L * 1024L;
    private static final long DEFAULT_POLL_INTERVAL_MS = 25L;

    private final int maxInFlightPackets;
    private final long maxInFlightBytes;
    private final long pollIntervalMs;
    private final Object lock = new Object();

    private int inFlightPackets = 0;
    private long inFlightBytes = 0L;
    private boolean cancelled = false;
    private long pendingAcknowledgment;
    private int acknowledgedPacketBytes;

    public SyncDispatchBackpressure() {
        this(DEFAULT_MAX_IN_FLIGHT_PACKETS, DEFAULT_MAX_IN_FLIGHT_BYTES, DEFAULT_POLL_INTERVAL_MS);
    }

    public SyncDispatchBackpressure(boolean waitForClient) {
        this(waitForClient ? 1 : DEFAULT_MAX_IN_FLIGHT_PACKETS,
                DEFAULT_MAX_IN_FLIGHT_BYTES, DEFAULT_POLL_INTERVAL_MS);
    }

    public SyncDispatchBackpressure(int maxInFlightPackets, long maxInFlightBytes, long pollIntervalMs) {
        this.maxInFlightPackets = Math.max(1, maxInFlightPackets);
        this.maxInFlightBytes = Math.max(1L, maxInFlightBytes);
        this.pollIntervalMs = Math.max(1L, pollIntervalMs);
    }

    /**
     * 计算单批次累积字节阈值：保留原有整包限速语义，同时封顶单批内存占用并避免 int 溢出。
     */
    public static int computeBatchThreshold(int maxPacketSize, int limitKBps) {
        int safePacketSize = Math.max(1, maxPacketSize);
        if (limitKBps <= 0) {
            return safePacketSize;
        }
        long limitBytesPerSec = (long) limitKBps * 1024L;
        long packetsPerSecond = Math.max(1L, limitBytesPerSec / safePacketSize);
        long maxBatchBytes = Math.max(safePacketSize, DEFAULT_MAX_IN_FLIGHT_BYTES);
        long actualThreshold = Math.min(packetsPerSecond * safePacketSize, maxBatchBytes);
        return (int) Math.min(actualThreshold, Integer.MAX_VALUE);
    }

    /**
     * 在后台同步线程上等待可用分发预算与网络通道可写状态。
     * 绝不可在服务端主线程或 Netty IO 线程调用。
     *
     * @return true 表示已获取预算并可继续入队；false 表示同步已取消、中断或会话失效
     */
    public boolean acquire(int packetBytes, BooleanSupplier stillActive, BooleanSupplier channelWritable) {
        int clampedBytes = Math.max(0, packetBytes);
        while (true) {
            if (Thread.currentThread().isInterrupted() || (stillActive != null && !stillActive.getAsBoolean())) {
                return false;
            }
            boolean writable = channelWritable == null || channelWritable.getAsBoolean();
            synchronized (lock) {
                if (cancelled) {
                    return false;
                }
                boolean hasBudget = inFlightPackets == 0
                        || (inFlightPackets < maxInFlightPackets
                            && inFlightBytes + clampedBytes <= maxInFlightBytes);
                if (writable && hasBudget) {
                    inFlightPackets++;
                    inFlightBytes += clampedBytes;
                    return true;
                }
                try {
                    lock.wait(pollIntervalMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
    }

    /**
     * 主线程完成该包派发（或入队失败）后释放对应预算。
     */
    public void release(int packetBytes) {
        int clampedBytes = Math.max(0, packetBytes);
        synchronized (lock) {
            if (inFlightPackets > 0) {
                inFlightPackets--;
            }
            inFlightBytes = Math.max(0L, inFlightBytes - clampedBytes);
            lock.notifyAll();
        }
    }

    public void expectAcknowledgment(long packetId, int packetBytes) {
        synchronized (lock) {
            pendingAcknowledgment = packetId;
            acknowledgedPacketBytes = packetBytes;
        }
    }

    public void acknowledge(long packetId) {
        synchronized (lock) {
            if (packetId == 0 || packetId != pendingAcknowledgment) {
                return;
            }
            pendingAcknowledgment = 0;
            release(acknowledgedPacketBytes);
        }
    }

    /**
     * 取消当前同步会话的背压等待，立即唤醒阻塞中的后台同步线程。
     */
    public void cancel() {
        synchronized (lock) {
            cancelled = true;
            lock.notifyAll();
        }
    }

    public int inFlightPackets() {
        synchronized (lock) {
            return inFlightPackets;
        }
    }

    public long inFlightBytes() {
        synchronized (lock) {
            return inFlightBytes;
        }
    }
}
