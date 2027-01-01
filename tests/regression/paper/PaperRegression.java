package com.mapsyncer.network.impl;

import com.mapsyncer.network.payload.*;
import com.mapsyncer.platform.PlatformType;
import com.mapsyncer.platform.impl.PaperPlatform;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.List;

/** Runs against the exact Paper classpath without starting a game server. */
public final class PaperRegression {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        Class.forName("com.mapsyncer.paper.MapSyncerPaperPlugin", false, PaperRegression.class.getClassLoader())
                .getDeclaredMethods();
        var platform = new PaperPlatform();
        check(platform.getType() == PlatformType.PAPER);
        check(platform.getMinecraftVersion().equals(args[0]));
        platform.setPacketSize(28000);
        check(platform.getMaxSyncPacketSize() == 28000);
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var surface = new ChunkMapData(-1, 2, "null", new byte[]{1});
            var cave = new ChunkMapData(-3, 4, "DIM-1", new byte[28001], 123L, 3);
            var part = ChunkMapData.split(cave)[1];
            var response = new SyncResponsePayload(List.of(surface, part), false, 42, SyncFlowControl.responseStatus(7));
            PaperNetworkHandler.writeSyncResponse(buf, response);
            check(buf.readInt() == 42 && SyncResponseWireCodec.readChunkCount(buf) == 2);
            var first = SyncResponseWireCodec.readChunk(buf);
            check(first.regionX == -1 && first.caveLayer == Integer.MAX_VALUE);
            var second = SyncResponseWireCodec.readChunk(buf);
            check(second.caveLayer == 3 && second.partIndex == 1 && second.totalParts == 2
                    && second.timestampSeconds == 123L && second.data.length == 1);
            check(!buf.readBoolean() && SyncFlowControl.packetId(buf.readUtf()) == 7 && !buf.isReadable());
            SyncRequestWireCodec.write(buf, SyncFlowControl.acknowledgment(7));
            var network = new PaperNetworkHandler(null);
            var received = new java.util.concurrent.atomic.AtomicLong();
            network.registerSyncRequestHandler((packet, context) -> received.set(packet.requestId()));
            byte[] data = new byte[buf.readableBytes()];
            buf.readBytes(data);
            network.onPluginMessage(null, "mapsyncer:sync_request", data);
            check(received.get() == 7);
        } finally {
            buf.release();
        }
        System.out.println("PASS Paper " + args[0]);
    }
}
