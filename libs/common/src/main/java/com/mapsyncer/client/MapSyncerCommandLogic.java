package com.mapsyncer.client;

import com.mapsyncer.util.DimensionApiHelper;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mapsyncer.network.NetworkManager;
import com.mapsyncer.network.payload.ClientMeta;
import com.mapsyncer.network.payload.SyncFlowControl;
import com.mapsyncer.network.payload.SyncRequestPayload;
import com.mapsyncer.platform.PlatformManager;
import com.mapsyncer.platform.XaeroReflectionHelper;
import com.mapsyncer.server.CacheCommandHandler;
import com.mapsyncer.util.ChatUtils;
import com.mapsyncer.util.ClientMessageHelper;
import com.mapsyncer.util.DimensionPathMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 地图同步命令业务逻辑。
 * 包含所有平台共享的命令处理逻辑，平台特定的命令注册由各平台薄包装器处理。
 */
public class MapSyncerCommandLogic {

    private static final Logger LOGGER = LoggerFactory.getLogger(MapSyncerCommandLogic.class);

    /** 同步请求最大重发次数（穿透丢包/服务端无响应时自动重发） */
    public static final int MAX_SYNC_RETRY = 3;

    /** 上次同步请求上下文（供自动重发） */
    private static String retryDimensionId = null;
    private static boolean retrySyncAll = false;
    private static boolean retrySilent = false;
    private static ClientMapTargets retryTargets = null;
    private static ClientTimestampCache retryTsCache = null;
    private static String retryXaeroDim = null;
    private static Map<String, ClientMeta> retryMetaMap = null;
    private static int retryCount = 0;

    /**
     * 显示命令帮助信息。
     *
     * @param hasServerPermission 是否有服务端权限（OP4+）
     */
    public static void showHelp(boolean hasServerPermission) {
        XaeroMapIntegrator.rejectHostSync(false);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        ClientMessageHelper.sendChatMessage(ChatUtils.prefix().append(ChatUtils.header("mapsyncer.command.help_header")));
        ClientMessageHelper.sendChatMessage(ChatUtils.desc("mapsyncer.command.help_sync"));
        ClientMessageHelper.sendChatMessage(ChatUtils.desc("mapsyncer.command.help_sync_dim"));
        ClientMessageHelper.sendChatMessage(ChatUtils.desc("mapsyncer.command.help_sync_all"));
        ClientMessageHelper.sendChatMessage(ChatUtils.desc("mapsyncer.command.help_autosync"));
        ClientMessageHelper.sendChatMessage(ChatUtils.header("mapsyncer.command.help_dimension_note"));

        if (hasServerPermission) {
            CacheCommandHandler.showHelp(ClientMessageHelper::sendChatMessage);
        }
    }

    /**
     * 提供维度名称建议（namespace:path 格式）。
     */
    public static void suggestDimensions(SuggestionsBuilder builder) {
        builder.suggest("minecraft:overworld");
        builder.suggest("minecraft:the_nether");
        builder.suggest("minecraft:the_end");
        builder.suggest("all");

        Set<String> added = new HashSet<>();

        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            for (ResourceKey<Level> key : mc.getConnection().levels()) {
                String suggestion = com.mapsyncer.util.DimensionApiHelper.getDimId(key);
                if (added.add(suggestion)) builder.suggest(suggestion);
            }
        }

        Path baseDir = XaeroMapIntegrator.getCurrentServerDirectory();
        if (baseDir != null) {
            try (Stream<Path> dirs = Files.list(baseDir)) {
                dirs.filter(Files::isDirectory)
                    .filter(p -> !p.getFileName().toString().startsWith("mw$"))
                    .forEach(p -> {
                        String dirName = p.getFileName().toString();
                        String suggestion = xaeroDirToDimensionId(dirName);
                        if (suggestion != null && !suggestion.isEmpty() && !added.contains(suggestion)) {
                            builder.suggest(suggestion);
                            added.add(suggestion);
                        }
                    });
            } catch (IOException e) {
                LOGGER.warn("Failed to scan Xaero directory", e);
            }
        }
    }

    /**
     * 将 Xaero 目录名转换为维度 ID。
     */
    public static String xaeroDirToDimensionId(String dirName) {
        if ("null".equals(dirName)) return "overworld";
        if ("DIM-1".equals(dirName)) return "the_nether";
        if ("DIM1".equals(dirName)) return "the_end";
        if (dirName.contains("$")) return DimensionPathMapping.getInstance().getPathFromXaero(dirName);
        if (dirName.startsWith("DIM")) return "";
        return dirName;
    }

    /**
     * 同步指定维度。
     */
    public static int executeSyncDimension(String dimInput) {
        if (XaeroMapIntegrator.rejectHostSync(false)) return 0;
        if ("all".equalsIgnoreCase(dimInput)) {
            return executeSyncAll(false);
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return 0;

        String dimensionId = resolveDimensionId(dimInput, mc.level);
        sendSyncRequest(mc, dimensionId, false, false);

        return 1;
    }

    /**
     * 同步所有维度。
     */
    public static int executeSyncAll(boolean silent) {
        if (XaeroMapIntegrator.rejectHostSync(silent)) return 0;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return 0;

        sendSyncRequest(mc, "all", true, silent);
        return 1;
    }

    /**
     * 同步当前维度。
     */
    public static int executeSyncCurrentDim() {
        if (XaeroMapIntegrator.rejectHostSync(false)) return 0;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return 0;

        ResourceKey<Level> currentDim = mc.level.dimension();
        String dimensionId = DimensionApiHelper.getDimId(currentDim);
        sendSyncRequest(mc, dimensionId, false, false);

        return 1;
    }

    /**
     * 解析用户输入的维度名称为完整维度 ID。
     */
    public static String resolveDimensionId(String input, ClientLevel level) {
        switch (input.toLowerCase()) {
            case "overworld": return "minecraft:overworld";
            case "nether": case "the_nether": return "minecraft:the_nether";
            case "end": case "the_end": return "minecraft:the_end";
        }

        if (input.contains(":")) return input;

        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            String match = null;
            for (ResourceKey<Level> key : mc.getConnection().levels()) {
                String id = com.mapsyncer.util.DimensionApiHelper.getDimId(key);
                if (id.substring(id.indexOf(':') + 1).equals(input)) {
                    if (match != null) return "minecraft:" + input; // ambiguous: require full ID
                    match = id;
                }
            }
            if (match != null) return match;
        }

        return "minecraft:" + input;
    }

    /**
     * 发送同步请求到服务端。
     */
    public static void sendSyncRequest(Minecraft mc, String dimensionId, boolean syncAll, boolean silent) {
        sendSyncRequest(mc, dimensionId, syncAll, silent, XaeroReflectionHelper.getSelectedMultiworlds());
    }

    /** Return false only while Xaero is still resolving the current map. Runs on the client thread. */
    static boolean tryAutoSync(Minecraft mc, boolean periodic) {
        if (!PlatformManager.getPlatform().isClientAutoSyncEnabled() || XaeroMapIntegrator.isIntegratedServerHost()
                || MapPacketHandler.isSyncInProgress() || ClientHashManager.isComputingMeta()) return true;
        if (mc.player == null || mc.level == null) return false;
        String current = DimensionPathMapping.getInstance().toXaeroDimension(DimensionApiHelper.getDimId(mc.level.dimension()));
        var selections = XaeroReflectionHelper.getSelectedMultiworlds();
        if (!ClientMapTargets.readyForAutoSync(current, selections)) return false;
        if (periodic) {
            AutoSyncManager.markPeriodicSync();
        } else {
            ClientMessageHelper.sendChatMessage(ChatUtils.prefix().append(ChatUtils.desc("mapsyncer.autosync.start")));
            AutoSyncManager.markStarted();
        }
        sendSyncRequest(mc, "all", true, true, selections);
        return true;
    }

    private static void sendSyncRequest(Minecraft mc, String dimensionId, boolean syncAll, boolean silent,
                                        Map<String, String> selections) {
        if (XaeroMapIntegrator.rejectHostSync(silent)) return;
        if (MapPacketHandler.isSyncInProgress() || ClientHashManager.isComputingMeta()) {
            if (mc.player != null) {
                ClientMessageHelper.sendChatMessage(ChatUtils.error("mapsyncer.sync.in_progress"));
            }
            return;
        }

        resetSyncRetry();
        Path serverDir = XaeroMapIntegrator.getCurrentServerDirectory();
        if (serverDir == null) {
            ClientMessageHelper.sendChatMessage(ChatUtils.error("mapsyncer.sync.hash_scan_failed"));
            return;
        }
        ClientMapTargets targets;
        try {
            targets = ClientMapTargets.capture(serverDir, selections);
        } catch (IOException | java.nio.file.DirectoryIteratorException e) {
            LOGGER.warn("Cannot capture the selected Xaero folders", e);
            ClientMessageHelper.sendChatMessage(ChatUtils.error("mapsyncer.sync.hash_scan_failed"));
            return;
        }
        ClientTimestampCache tsCache = ClientTimestampCache.getInstance(targets.root());
        String xaeroDim = syncAll ? null : DimensionPathMapping.getInstance().toXaeroDimension(dimensionId);
        if (!tsCache.cacheFileExists()) {
            Map<String, ClientMeta> initialMeta = syncAll ? Map.of()
                    : Map.of(xaeroDim + "/_placeholder_", new ClientMeta(0, "00000000"));
            dispatchSyncRequest(mc, dimensionId, syncAll, targets, tsCache, xaeroDim, initialMeta, silent);
            return;
        }
        Path scanDir = syncAll ? targets.root() : targets.root().resolve(xaeroDim);

        final int hashGeneration = ClientSyncSession.get().generation();
        final var hashConnection = mc.getConnection();
        ClientHashManager.computeMetaForSyncAsync(scanDir, targets, result ->
                mc.execute(() -> {
                    if (mc.player == null || mc.getConnection() != hashConnection
                            || !ClientSyncSession.get().isCurrent(hashGeneration)) {
                        return;
                    }
                    if (!result.isSuccess()) {
                        if (result.failedFiles() > 0) {
                            ClientMessageHelper.sendChatMessage(
                                    ChatUtils.error("mapsyncer.sync.hash_scan_partial", result.failedFiles()));
                        } else {
                            ClientMessageHelper.sendChatMessage(
                                    ChatUtils.error("mapsyncer.sync.hash_scan_failed"));
                        }
                        return;
                    }
                    LOGGER.debug("Sync hash scan complete: {} entries", result.meta().size());
                    dispatchSyncRequest(mc, dimensionId, syncAll, targets, tsCache, xaeroDim, result.meta(), silent);
                }));
    }

    private static void dispatchSyncRequest(Minecraft mc, String dimensionId, boolean syncAll,
            ClientMapTargets targets, ClientTimestampCache tsCache, String xaeroDim,
            Map<String, ClientMeta> metaMap, boolean silent) {
        if (XaeroMapIntegrator.rejectHostSync(silent)) return;
        if (silent && !PlatformManager.getPlatform().isClientAutoSyncEnabled()) {
            AutoSyncManager.markComplete();
            AutoSyncManager.clearPeriodicSync();
            resetSyncRetry();
            return;
        }
        if (MapPacketHandler.isSyncInProgress()) {
            if (mc.player != null) {
                ClientMessageHelper.sendChatMessage(ChatUtils.error("mapsyncer.sync.in_progress"));
            }
            return;
        }

        // 保存请求上下文，供服务端无响应/分包丢失时自动重发
        retryDimensionId = dimensionId;
        retrySyncAll = syncAll;
        retrySilent = silent;
        retryTargets = targets;
        retryTsCache = tsCache;
        retryXaeroDim = xaeroDim;
        retryMetaMap = metaMap;

        LOGGER.debug("Sending sync request with {} entries (serverDir={})", metaMap.size(), targets.root());

        SyncRequestPayload[] parts;
        try {
            parts = SyncFlowControl.splitRequest(metaMap, syncAll,
                    syncAll ? "" : (xaeroDim != null ? xaeroDim : ""), silent);
        } catch (IllegalArgumentException e) {
            resetSyncRetry();
            LOGGER.warn("Sync request skipped: {}", e.getMessage());
            AutoSyncManager.markComplete();
            AutoSyncManager.clearPeriodicSync();
            ClientMessageHelper.sendChatMessage(ChatUtils.error("mapsyncer.sync.metadata_too_large"));
            return;
        }

        if (tsCache != null) {
            Set<String> dimensions = new HashSet<>();
            if (syncAll) {
                dimensions.add("all");
            } else {
                dimensions.add(xaeroDim);
            }
            String command = syncAll ? "/mapsyncer sync all" : "/mapsyncer sync " + dimensionId;
            tsCache.markSyncStartAsync(dimensions, command, ClientSyncSession.get().generation());
        }

        ClientSyncSession.get().setMapTargets(targets);
        for (SyncRequestPayload part : parts) {
            NetworkManager.sendToServer(part);
        }
        SyncProgressTracker.startTracking();
    }

    /**
     * 重发上次的同步请求（服务端在线但无响应 / 服务端通知分包未到齐时调用）。
     *
     * <p>用保存的 metaMap 直接 dispatch，跳过重复哈希扫描。
     * 达到 {@link #MAX_SYNC_RETRY} 次后放弃并提示用户。</p>
     */
    public static void retryLastSyncRequest() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        if (retryMetaMap == null || retryTargets == null) {
            LOGGER.debug("No previous sync request to retry");
            return;
        }
        if (retryCount >= MAX_SYNC_RETRY) {
            SyncProgressTracker.cancelTracking();
            resetSyncRetry();
            AutoSyncManager.markComplete();
            AutoSyncManager.clearPeriodicSync();
            if (mc.player != null) {
                ClientMessageHelper.sendChatMessage(ChatUtils.error("mapsyncer.sync.server_unresponsive"));
            }
            LOGGER.warn("Sync request retry limit reached ({}), giving up", MAX_SYNC_RETRY);
            return;
        }
        retryCount++;
        SyncProgressTracker.cancelTracking();
        LOGGER.info("Retrying sync request ({}/{})", retryCount, MAX_SYNC_RETRY);
        dispatchSyncRequest(mc, retryDimensionId, retrySyncAll, retryTargets,
                retryTsCache, retryXaeroDim, retryMetaMap, retrySilent);
    }

    /** 同步成功 / 收到 abort / 断线 / 新请求时重置自动重发计数 */
    public static void resetSyncRetry() {
        retryCount = 0;
        retryDimensionId = null;
        retryTargets = null;
        retryTsCache = null;
        retryXaeroDim = null;
        retryMetaMap = null;
    }

    /**
     * 在维度目录下查找 mw$worldId 目录。
     */
    public static Path findMwDir(Path dimDir) {
        if (dimDir == null) return null;
        String selected = com.mapsyncer.platform.XaeroReflectionHelper.getSelectedMultiworld(dimDir.getFileName().toString());
        if (selected != null && (selected.isEmpty() || XaeroMapDataHandler.isSafeMultiworld(selected))) {
            return selected.isEmpty() ? dimDir : dimDir.resolve(selected);
        }
        if (!dimDir.toFile().exists()) return null;
        try (var dirs = Files.list(dimDir)) {
            Path mw = dirs.filter(p -> p.getFileName().toString().startsWith("mw$") && Files.isDirectory(p))
                    .findFirst().orElse(null);
            if (Minecraft.getInstance().hasSingleplayerServer()) return dimDir;
            return mw;
        } catch (IOException e) {
            return null;
        }
    }

    /** 显示客户端自动同步开关状态 */
    public static int executeAutoSyncStatus() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return 0;
        boolean enabled = PlatformManager.getPlatform().isClientAutoSyncEnabled();
        ClientMessageHelper.sendChatMessage(
                ChatUtils.prefix().append(ChatUtils.desc(
                        enabled ? "mapsyncer.autosync.client.enabled" : "mapsyncer.autosync.client.disabled")));
        XaeroMapIntegrator.rejectHostSync(false);
        return 1;
    }

    /** 设置客户端自动同步开关并持久化 */
    public static int setClientAutoSync(boolean enabled) {
        PlatformManager.getPlatform().setClientAutoSyncEnabled(enabled);
        if (!enabled || XaeroMapIntegrator.isIntegratedServerHost()) {
            AutoSyncManager.stopPeriodicSync();
        }
        return executeAutoSyncStatus();
    }
}
