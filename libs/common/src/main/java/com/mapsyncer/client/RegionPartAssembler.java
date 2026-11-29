package com.mapsyncer.client;

import com.mapsyncer.network.payload.ChunkMapData;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Bounds both the number and the total bytes of incomplete region responses. */
final class RegionPartAssembler {
    private static final int MAX_PENDING_REGIONS = 64;
    private static final int MAX_PENDING_BYTES = 32 * 1024 * 1024;
    private static final long EXPIRES_AFTER = TimeUnit.MINUTES.toNanos(2);

    private record Key(int x, int z, String dimension, int layer) {}

    private static final class Pending {
        final ChunkMapData[] parts;
        final long timestamp;
        final long arrived = System.nanoTime();
        int received;
        int bytes;

        Pending(ChunkMapData part) {
            parts = new ChunkMapData[part.totalParts];
            timestamp = part.timestampSeconds;
        }
    }

    private final Map<Key, Pending> regions = new HashMap<>();
    private int pendingBytes;

    synchronized ChunkMapData accept(ChunkMapData part) {
        if (!part.hasValidWirePartBounds()) {
            throw new IllegalArgumentException("Invalid region fragment bounds");
        }
        Key key = new Key(part.regionX, part.regionZ, part.dimension, part.caveLayer);
        Pending pending = regions.get(key);
        if (pending != null && (pending.parts.length != part.totalParts || pending.timestamp != part.timestampSeconds)) {
            remove(key, pending);
            throw new IllegalArgumentException("Inconsistent fragments for one region");
        }
        if (part.totalParts <= 1) {
            return part;
        }
        if (pending == null) {
            if (regions.size() >= MAX_PENDING_REGIONS) {
                throw new IllegalArgumentException("Too many incomplete map regions");
            }
            pending = new Pending(part);
            regions.put(key, pending);
        }
        ChunkMapData previous = pending.parts[part.partIndex];
        if (previous != null) {
            if (!Arrays.equals(previous.data, part.data)) {
                remove(key, pending);
                throw new IllegalArgumentException("Conflicting duplicate region fragment");
            }
            return null;
        }
        if (pendingBytes + part.data.length > MAX_PENDING_BYTES) {
            remove(key, pending);
            throw new IllegalArgumentException("Incomplete map regions exceed the byte budget");
        }

        pending.parts[part.partIndex] = part;
        pending.bytes += part.data.length;
        pendingBytes += part.data.length;
        if (++pending.received < pending.parts.length) {
            return null;
        }

        remove(key, pending);
        byte[] data = new byte[pending.bytes];
        int offset = 0;
        for (ChunkMapData fragment : pending.parts) {
            System.arraycopy(fragment.data, 0, data, offset, fragment.data.length);
            offset += fragment.data.length;
        }
        return new ChunkMapData(part.regionX, part.regionZ, part.dimension, data, part.timestampSeconds, part.caveLayer);
    }

    synchronized int discardExpired() {
        int discarded = 0;
        long now = System.nanoTime();
        var iterator = regions.values().iterator();
        while (iterator.hasNext()) {
            Pending pending = iterator.next();
            if (now - pending.arrived >= EXPIRES_AFTER) {
                pendingBytes -= pending.bytes;
                iterator.remove();
                discarded++;
            }
        }
        return discarded;
    }

    synchronized boolean hasIncomplete() {
        return !regions.isEmpty();
    }

    synchronized void clear() {
        regions.clear();
        pendingBytes = 0;
    }

    private void remove(Key key, Pending pending) {
        regions.remove(key);
        pendingBytes -= pending.bytes;
    }
}
