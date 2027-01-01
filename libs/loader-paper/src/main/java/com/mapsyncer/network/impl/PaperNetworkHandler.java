package com.mapsyncer.network.impl;

import com.mapsyncer.network.NetworkHandler;
import com.mapsyncer.network.PayloadContext;
import com.mapsyncer.network.payload.ServerInstalledPayload;
import com.mapsyncer.network.payload.ServerInstalledWireCodec;
import com.mapsyncer.network.payload.SyncProgressPayload;
import com.mapsyncer.network.payload.SyncRequestPayload;
import com.mapsyncer.network.payload.SyncRequestWireCodec;
import com.mapsyncer.network.payload.SyncResponsePayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.BiConsumer;

/**
 * Paper 网络实现：用 Bukkit 插件消息承载上游的 wire 编解码。
 */
public class PaperNetworkHandler implements NetworkHandler<ServerPlayer, Object> {

    private static final Logger LOGGER = LoggerFactory.getLogger(PaperNetworkHandler.class);

    private final Plugin plugin;
    private BiConsumer<SyncRequestPayload, PayloadContext> syncRequestHandler;
    private BiConsumer<SyncResponsePayload, PayloadContext> syncResponseHandler;
    private BiConsumer<SyncProgressPayload, PayloadContext> syncProgressHandler;
    private BiConsumer<ServerInstalledPayload, PayloadContext> serverInstalledHandler;

    public PaperNetworkHandler(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override public void registerHandlers(Object event) { /* Paper 侧在插件里注册 */ }

    @Override
    public void sendToServer(SyncRequestPayload payload) {
        throw new UnsupportedOperationException("server-side only");
    }

    @Override
    public void sendToPlayer(ServerPlayer player, SyncResponsePayload payload) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            writeSyncResponse(buf, payload);
            sendRaw(player, "mapsyncer:sync_response", buf);
        } finally {
            buf.release();
        }
    }

    @Override
    public void sendToPlayer(ServerPlayer player, SyncProgressPayload payload) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeInt(payload.processed());
            buf.writeInt(payload.total());
            buf.writeUtf(payload.status() == null ? "" : payload.status());
            sendRaw(player, "mapsyncer:sync_progress", buf);
        } finally {
            buf.release();
        }
    }

    @Override
    public void sendToPlayer(ServerPlayer player, ServerInstalledPayload payload) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ServerInstalledWireCodec.write(buf, payload);
            sendRaw(player, "mapsyncer:server_installed", buf);
        } finally {
            buf.release();
        }
    }

    static void writeSyncResponse(FriendlyByteBuf buf, SyncResponsePayload payload) {
        buf.writeInt(payload.worldId());
        buf.writeInt(payload.chunks().size());
        for (com.mapsyncer.network.payload.ChunkMapData d : payload.chunks()) {
            buf.writeInt(d.regionX);
            buf.writeInt(d.regionZ);
            buf.writeUtf(d.dimension);
            buf.writeByteArray(d.data);
            buf.writeLong(d.timestampSeconds);
            boolean hasCave = d.caveLayer != Integer.MAX_VALUE;
            buf.writeBoolean(hasCave);
            if (hasCave) buf.writeInt(d.caveLayer);
            buf.writeBoolean(d.totalParts > 1);
            if (d.totalParts > 1) {
                buf.writeInt(d.partIndex);
                buf.writeInt(d.totalParts);
            }
        }
        buf.writeBoolean(payload.isComplete());
        buf.writeUtf(payload.status() == null ? "" : payload.status());
    }

    private void sendRaw(ServerPlayer player, String channel, FriendlyByteBuf buf) {
        final byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        Runnable send = () -> {
            Player target = player.getBukkitEntity();
            if (target.isOnline() && target.getListeningPluginChannels().contains(channel)) {
                target.sendPluginMessage(plugin, channel, bytes);
            }
        };
        if (Bukkit.isPrimaryThread()) send.run();
        else Bukkit.getScheduler().runTask(plugin, send);
    }

    /** 插件消息入口：解码 sync_request 并转交业务逻辑 */
    public void onPluginMessage(Player player, String channel, byte[] data) {
        if (!"mapsyncer:sync_request".equals(channel)) return;
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
        try {
            SyncRequestPayload payload = SyncRequestWireCodec.read(buf);
            if (syncRequestHandler != null) {
                syncRequestHandler.accept(payload, new PayloadContext(player));
            }
        } catch (RuntimeException t) {
            LOGGER.warn("Failed to decode sync_request from {}", player.getName(), t);
        } finally {
            buf.release();
        }
    }

    @Override public void registerSyncResponseHandler(BiConsumer<SyncResponsePayload, PayloadContext> h) { this.syncResponseHandler = h; }
    @Override public void registerSyncProgressHandler(BiConsumer<SyncProgressPayload, PayloadContext> h) { this.syncProgressHandler = h; }
    @Override public void registerServerInstalledHandler(BiConsumer<ServerInstalledPayload, PayloadContext> h) { this.serverInstalledHandler = h; }
    @Override public void registerSyncRequestHandler(BiConsumer<SyncRequestPayload, PayloadContext> h) { this.syncRequestHandler = h; }

    @Override
    public void enqueueWork(PayloadContext context, Runnable work) {
        if (Bukkit.isPrimaryThread()) work.run();
        else Bukkit.getScheduler().runTask(plugin, work);
    }

    @Override
    public ServerPlayer getPlayerFromContext(PayloadContext context) {
        Object ctx = context.getPlatformContext();
        if (ctx instanceof Player p && p.isOnline()) {
            return ((org.bukkit.craftbukkit.entity.CraftPlayer) p).getHandle();
        }
        return null;
    }
}
