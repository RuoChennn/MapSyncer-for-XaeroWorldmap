package com.mapsyncer.network.payload;

import net.minecraft.network.FriendlyByteBuf;

/** Shared limits for decoding server-to-client region responses. */
public final class SyncResponseWireCodec {
    private static final int MAX_RESPONSE_ENTRIES = 16_384;

    private SyncResponseWireCodec() {}

    public static int readChunkCount(FriendlyByteBuf buf) {
        int count = buf.readInt();
        if (count < 0 || count > MAX_RESPONSE_ENTRIES) {
            throw new IllegalArgumentException("Invalid region response entry count: " + count);
        }
        return count;
    }

    public static ChunkMapData readChunk(FriendlyByteBuf buf) {
        int regionX = buf.readInt();
        int regionZ = buf.readInt();
        String dimension = buf.readUtf(SyncRequestPayload.MAX_META_STRING_LENGTH);
        byte[] data = buf.readByteArray(ChunkMapData.MAX_LEGACY_UNSPLIT_BYTES);
        long timestamp = buf.readLong();
        int caveLayer = buf.isReadable() && buf.readBoolean() ? buf.readInt() : Integer.MAX_VALUE;

        boolean split = buf.isReadable() && buf.readBoolean();
        int partIndex = split ? buf.readInt() : 0;
        int totalParts = split ? buf.readInt() : 0;
        ChunkMapData chunk = new ChunkMapData(regionX, regionZ, dimension, data, timestamp, caveLayer, partIndex, totalParts);
        if ((split && totalParts < 2) || !chunk.hasValidWirePartBounds()) {
            throw new IllegalArgumentException("Invalid region response fragment");
        }
        return chunk;
    }
}
