package com.mapsyncer.paper;

import com.mapsyncer.config.ModConfig;
import com.mapsyncer.network.NetworkManager;
import com.mapsyncer.network.impl.PaperNetworkHandler;
import com.mapsyncer.platform.PlatformManager;
import com.mapsyncer.platform.impl.PaperPlatform;
import com.mapsyncer.server.ConversionOrchestrator;
import com.mapsyncer.server.PlayerJoinHandlerLogic;
import com.mapsyncer.server.ServerMapCache;
import com.mapsyncer.server.ServerSyncHandlerLogic;
import com.mapsyncer.platform.UpdateMode;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import com.mapsyncer.server.DimensionRegistry;
import com.mapsyncer.server.ServerLifecycleBridge;
import com.mapsyncer.util.DimensionPathMapping;
import net.minecraft.server.MinecraftServer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

/**
 * MapSyncer Paper 插件（26.3）—— 服务端读 region 文件生成 Xaero 地图缓存。
 */
public final class MapSyncerPaperPlugin extends JavaPlugin implements Listener, PluginMessageListener, org.bukkit.command.TabCompleter {

    private PaperPlatform platform;
    private PaperNetworkHandler networkHandler;
    private MinecraftServer mcServer;
    private boolean platformReady = false;

    @Override
    public void onEnable() {
        migrateLegacyConfig();
        try {
            saveDefaultConfig();
        } catch (Throwable t) {
            getLogger().warning("config.yml missing in jar, using built-in defaults: " + t.getMessage());
        }

        ModConfig.getServerConfig(getDataFolder().toPath());
        platform = new PaperPlatform();
        PlatformManager.initialize(platform);
        DimensionPathMapping.getInstance().initialize(26);

        networkHandler = new PaperNetworkHandler(this);
        NetworkManager.initialize(networkHandler);

        getServer().getMessenger().registerIncomingPluginChannel(this, "mapsyncer:sync_request", this);
        getServer().getMessenger().registerOutgoingPluginChannel(this, "mapsyncer:sync_response");
        getServer().getMessenger().registerOutgoingPluginChannel(this, "mapsyncer:sync_progress");
        getServer().getMessenger().registerOutgoingPluginChannel(this, "mapsyncer:server_installed");
        getServer().getPluginManager().registerEvents(this, this);

        mcServer = ((CraftServer) Bukkit.getServer()).getServer();
        platform.setServer(mcServer);
        DimensionRegistry.registerAllDimensions(mcServer);
        platformReady = true;
        // 与上游一致：服务端加载即启动增量更新（TICK/SCHEDULED），不是等有人进服
        if (ModConfig.SERVER().getIncrementalUpdateMode() != UpdateMode.DISABLED) {
            com.mapsyncer.server.IncrementalUpdateHandlerLogic.getInstance().start(mcServer);
        }

        // 注册上游的 sync_request 处理器（服务端同步协议）
        ServerSyncHandlerLogic.registerHandlers();
        ServerSyncHandlerLogic.WORLD_ID_OVERRIDE = getConfig().getInt("world-id", 0);
        if (ServerSyncHandlerLogic.WORLD_ID_OVERRIDE > 0) {
            getLogger().info("worldId override = " + ServerSyncHandlerLogic.WORLD_ID_OVERRIDE);
        }
        applyUpdateModeFromConfig();

        // 每 tick 驱动增量更新（与上游 ServerTickEvents.END_SERVER_TICK 对齐）；
        // 玩家残留清理按 100 tick 一次。
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            try {
                com.mapsyncer.server.IncrementalUpdateHandlerLogic.getInstance().onServerTick();
            } catch (Throwable t) {
                getLogger().log(java.util.logging.Level.FINE, "incremental tick failed", t);
            }
        }, 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            try {
                PlayerJoinHandlerLogic.onServerTick(mcServer);
            } catch (Throwable t) {
                getLogger().warning("tick handler failed: " + t);
            }
        }, 100L, 100L);

        getLogger().info("MapSyncer Paper enabled, cache dir = " + ServerMapCache.snapshot().root());
    }

    @Override
    public void onDisable() {
        if (!platformReady) return;
        try {
            ServerLifecycleBridge.onServerStopped();
        } catch (Throwable t) {
            getLogger().warning("cleanup failed: " + t);
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!platformReady) return;
        try {
            org.bukkit.craftbukkit.entity.CraftPlayer cp =
                    (org.bukkit.craftbukkit.entity.CraftPlayer) event.getPlayer();
            PlayerJoinHandlerLogic.onPlayerJoin(cp.getHandle(), mcServer);
            getLogger().info("join handler done for " + event.getPlayer().getName());
        } catch (Throwable t) {
            getLogger().warning("join handler failed for " + event.getPlayer().getName() + ": " + t);
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (!platformReady) return;
        try {
            PlayerJoinHandlerLogic.onPlayerLeave(event.getPlayer().getUniqueId());
        } catch (Throwable t) {
            getLogger().warning("quit handler failed: " + t);
        }
    }

    /** 0.1.x 的 config.yml 结构完全不同，备份后重写，避免读到 update-mode: 0 这类旧值 */
    private void migrateLegacyConfig() {
        try {
            java.io.File cfg = new java.io.File(getDataFolder(), "config.yml");
            if (!cfg.isFile()) return;
            String text = new String(java.nio.file.Files.readAllBytes(cfg.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            if (text.contains("server-version") || text.contains("auto-sync-interval-minutes")) {
                java.io.File backup = new java.io.File(getDataFolder(), "config.legacy.yml");
                java.nio.file.Files.move(cfg.toPath(), backup.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                getLogger().info("legacy config.yml backed up to config.legacy.yml, writing new defaults");
            }
        } catch (Throwable t) {
            getLogger().warning("config migration failed: " + t);
        }
    }

    /** config.yml 同步到上游 ModConfig（兼容数字写法） */
    private void applyUpdateModeFromConfig() {
        try {
            String rawMode = String.valueOf(getConfig().get("update-mode", "tick")).trim();
            int ticks = getConfig().getInt("incremental-update-interval-ticks", 6000);
            UpdateMode parsed = switch (rawMode.toLowerCase()) {
                case "0", "disabled", "off", "none" -> UpdateMode.DISABLED;
                case "2", "scheduled", "daily" -> UpdateMode.SCHEDULED;
                case "1", "tick", "on" -> UpdateMode.TICK;
                default -> UpdateMode.TICK;
            };
            if (ticks <= 0) ticks = 6000;   // 旧配置里是 0，按默认 5 分钟

            ModConfig.SERVER().setIncrementalUpdateMode(parsed);
            ModConfig.SERVER().setIncrementalUpdateIntervalTicks(ticks);

            // 0 是合法值（= 不限制），不能再用 >0 判断，否则用户改成 0 会被旧值顶掉
            if (getConfig().contains("sync-radius-regions")) {
                ModConfig.SERVER().setSyncRadiusRegions(
                        Math.max(0, getConfig().getInt("sync-radius-regions", 0)));
            }
            if (getConfig().contains("max-sync-packet-size")) {
                int packet = getConfig().getInt("max-sync-packet-size", 28000);
                if (packet > 0) ModConfig.SERVER().setMaxSyncPacketSize(packet);
            }
            int concurrent = getConfig().getInt("max-concurrent-regions", 4);
            if (concurrent > 0) ModConfig.SERVER().setMaxConcurrentRegions(concurrent);
            int kbps = getConfig().getInt("sync-speed-limit-kbps", 0);
            ModConfig.SERVER().setSyncSpeedLimitKBps(kbps);
            ModConfig.SERVER().setEnableDebugLogging(getConfig().getBoolean("debug-logging", false));

            // 定时模式的时/分也从 config.yml 读
            if (parsed == UpdateMode.SCHEDULED) {
                ModConfig.SERVER().setScheduledUpdateHour(getConfig().getInt("scheduled-update-hour", 4));
                ModConfig.SERVER().setScheduledUpdateMinute(getConfig().getInt("scheduled-update-minute", 0));
            }
            ModConfig.SERVER().save();

            getLogger().info("applied config: update-mode=" + parsed
                    + ", intervalTicks=" + ticks
                    + ", radius=" + ModConfig.SERVER().getSyncRadiusRegions()
                    + ", packet=" + ModConfig.SERVER().getMaxSyncPacketSize()
                    + ", concurrent=" + ModConfig.SERVER().getMaxConcurrentRegions());
        } catch (Throwable t) {
            getLogger().warning("applyUpdateMode failed: " + t);
        }
    }

    @EventHandler
    public void onServerLoad(ServerLoadEvent event) {
        if (!platformReady) return;
        mcServer = ((CraftServer) Bukkit.getServer()).getServer();
        platform.setServer(mcServer);
        DimensionRegistry.registerAllDimensions(mcServer);
        getLogger().info("Server loaded, world container = " + Bukkit.getWorldContainer());
    }

    private static final java.util.List<String> SUBCOMMANDS = java.util.List.of(
            "help", "generate", "radius", "status", "incremental", "reloadconfig", "selftest", "syncnow");

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp() && !sender.hasPermission("mapsyncer.admin")) {
            sender.sendMessage("§c需要 OP 或 mapsyncer.admin 权限。");
            return true;
        }
        if (args.length == 0) {
            sendHelp(sender, label);
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "help": sendHelp(sender, label); return true;
            case "status": showStatus(sender); return true;
            case "selftest": runSelfTest(sender); return true;
            case "syncnow":
                notifyOnlinePlayers();
                sender.sendMessage("§a已向在线玩家推送 MapSyncer 通知，客户端会立即请求同步");
                return true;
            case "reloadconfig":
            case "reload":
                reloadConfig();
                applyUpdateModeFromConfig();
                sender.sendMessage("§a配置已重新加载");
                return true;
            case "radius": return handleRadius(sender, args);
            case "incremental": return handleIncremental(sender, args);
            case "generate": return handleGenerate(sender, args);
            default:
                sender.sendMessage("§c未知子命令: " + args[0]);
                sendHelp(sender, label);
                return true;
        }
    }

    private void sendHelp(CommandSender sender, String label) {
        sender.sendMessage("§eMapSyncer Paper 命令：");
        sender.sendMessage("§7/" + label + " generate [维度|all] [--force]  §8生成缓存（可强制重生成）");
        sender.sendMessage("§7/" + label + " generate <维度> <x> <z>        §8生成单个 region");
        sender.sendMessage("§7/" + label + " radius [区域数]                §8查看/设置同步半径（0=不限）");
        sender.sendMessage("§7/" + label + " incremental off|tick [间隔]|scheduled [时 [分]]  §8增量更新策略");
        sender.sendMessage("§7/" + label + " status                        §8缓存与同步状态");
        sender.sendMessage("§7/" + label + " reloadconfig                  §8重载配置");
        sender.sendMessage("§7/" + label + " selftest                      §8路径/分片自检（不需要客户端）");
        sender.sendMessage("§7/" + label + " syncnow                       §8通知在线玩家立即同步");
    }

    private boolean handleRadius(CommandSender sender, String[] args) {
        if (args.length == 1) {
            sender.sendMessage("§7当前同步半径: " + ModConfig.SERVER().getSyncRadiusRegions()
                    + " 个 region（0 = 不限）");
            return true;
        }
        try {
            int n = Integer.parseInt(args[1]);
            ModConfig.SERVER().setSyncRadiusRegions(Math.max(0, n));
            ModConfig.SERVER().save();
            getConfig().set("sync-radius-regions", Math.max(0, n));
            saveConfig();
            sender.sendMessage("§a同步半径已设为 " + Math.max(0, n) + "（0 = 不限），已写入 config.yml");
        } catch (NumberFormatException e) {
            sender.sendMessage("§c需要整数，例如 /" + "mapsyncerpaper radius 3");
        }
        return true;
    }

    private boolean handleIncremental(CommandSender sender, String[] args) {
        String mode;
        try {
            if (args.length < 2) {
                sender.sendMessage("§7增量模式: " + ModConfig.SERVER().getIncrementalUpdateMode()
                        + ", intervalTicks=" + ModConfig.SERVER().getIncrementalUpdateIntervalTicks()
                        + ", 定时=" + ModConfig.SERVER().getScheduledUpdateHour()
                        + ":" + String.format("%02d", ModConfig.SERVER().getScheduledUpdateMinute()));
                return true;
            }
            mode = args[1].toLowerCase();
            switch (mode) {
                case "off", "disabled" -> {
                    ModConfig.SERVER().setIncrementalUpdateMode(UpdateMode.DISABLED);
                    sender.sendMessage("§a增量更新已关闭");
                }
                case "tick" -> {
                    int interval = args.length > 2 ? Integer.parseInt(args[2]) : 6000;
                    interval = Math.max(2400, Math.min(72000, interval));
                    ModConfig.SERVER().setIncrementalUpdateMode(UpdateMode.TICK);
                    ModConfig.SERVER().setIncrementalUpdateIntervalTicks(interval);
                    sender.sendMessage("§a增量模式 = TICK，间隔 " + interval + " tick（"
                            + (interval / 20 / 60) + " 分钟）");
                }
                case "scheduled" -> {
                    int hour = args.length > 2 ? Integer.parseInt(args[2]) : 4;
                    int minute = args.length > 3 ? Integer.parseInt(args[3]) : 0;
                    if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
                        sender.sendMessage("§c时间范围: 时 0-23，分 0-59");
                        return true;
                    }
                    ModConfig.SERVER().setIncrementalUpdateMode(UpdateMode.SCHEDULED);
                    ModConfig.SERVER().setScheduledUpdateHour(hour);
                    ModConfig.SERVER().setScheduledUpdateMinute(minute);
                    sender.sendMessage("§a增量模式 = SCHEDULED，每天 " + hour + ":"
                            + String.format("%02d", minute));
                }
                default -> {
                    sender.sendMessage("§c用法: incremental off|tick [间隔]|scheduled [时 [分]]");
                    return true;
                }
            }
            ModConfig.SERVER().save();
            writeIncrementalToConfig();
            restartIncrementalHandler();
        } catch (NumberFormatException e) {
            sender.sendMessage("§c参数需要是整数");
        }
        return true;
    }

    /** 把增量设置写回 config.yml，避免与 properties 两份值不一致 */
    private void writeIncrementalToConfig() {
        try {
            UpdateMode m = ModConfig.SERVER().getIncrementalUpdateMode();
            getConfig().set("update-mode", switch (m) {
                case DISABLED -> "disabled";
                case SCHEDULED -> "scheduled";
                default -> "tick";
            });
            getConfig().set("incremental-update-interval-ticks",
                    ModConfig.SERVER().getIncrementalUpdateIntervalTicks());
            getConfig().set("scheduled-update-hour", ModConfig.SERVER().getScheduledUpdateHour());
            getConfig().set("scheduled-update-minute", ModConfig.SERVER().getScheduledUpdateMinute());
            saveConfig();
        } catch (Throwable t) {
            getLogger().log(java.util.logging.Level.WARNING, "writeIncrementalToConfig failed", t);
        }
    }

    private void restartIncrementalHandler() {
        try {
            com.mapsyncer.server.IncrementalUpdateHandlerLogic logic =
                    com.mapsyncer.server.IncrementalUpdateHandlerLogic.getInstance();
            logic.stop();
            if (ModConfig.SERVER().getIncrementalUpdateMode() != UpdateMode.DISABLED) {
                logic.start(mcServer);
            }
        } catch (Throwable t) {
            getLogger().log(java.util.logging.Level.WARNING, "restart incremental handler failed", t);
        }
    }

    private boolean handleGenerate(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("§c用法: generate [维度|all] [--force] 或 generate <维度> <x> <z>");
            return true;
        }
        String target = args[1];
        boolean force = false;
        Integer rx = null, rz = null;
        for (int i = 2; i < args.length; i++) {
            if (args[i].equalsIgnoreCase("--force")) {
                force = true;
            } else {
                try {
                    if (rx == null) rx = Integer.parseInt(args[i]);
                    else if (rz == null) rz = Integer.parseInt(args[i]);
                } catch (NumberFormatException e) {
                    sender.sendMessage("§c无法识别的参数: " + args[i]);
                    return true;
                }
            }
        }
        boolean doAll = target.equalsIgnoreCase("all") || target.equals("*");
        java.util.List<String> dims = availableDimensions();
        if (!doAll && !dims.contains(target)) {
            sender.sendMessage("§c未知维度: " + target);
            sender.sendMessage("§7可用维度: " + String.join(", ", dims) + "，或用 all");
            return true;
        }
        if (doAll && (force || rx != null)) {
            sender.sendMessage("§call 不支持 --force 或单区域参数");
            return true;
        }
        if (rx != null && rz == null) {
            sender.sendMessage("§c单区域需要同时给出 x 和 z");
            return true;
        }

        final String dim = doAll ? null : target;
        final boolean doForce = force;
        final Integer fx = rx, fz = rz;
        sender.sendMessage("§a开始生成" + (doAll ? "（全部维度）" : "：" + target)
                + (doForce ? "（强制）" : "") + (fx != null ? "（region " + fx + "," + fz + "）" : "") + " …");

        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            boolean ok;
            String err = null;
            try {
                if (dim == null) {
                    ok = ConversionOrchestrator.generateAll(mcServer);
                } else if (fx != null) {
                    var key = ConversionOrchestrator.parseDimensionId(dim, mcServer);
                    ok = key != null && ConversionOrchestrator.generateSingleRegion(mcServer, key, fx, fz)
                            != ConversionOrchestrator.SingleRegionResult.CONVERSION_FAILED;
                } else if (doForce) {
                    ok = ConversionOrchestrator.generateDimensionForce(mcServer, dim);
                } else {
                    ok = ConversionOrchestrator.generateDimension(mcServer, dim);
                }
            } catch (Throwable t) {
                ok = false;
                err = t.toString();
                getLogger().log(java.util.logging.Level.WARNING, "generate failed", t);
            }
            final boolean fok = ok;
            final String ferr = err;
            Bukkit.getScheduler().runTask(this, () -> {
                notifyOnlinePlayers();
                sender.sendMessage("§a生成结束 ok=" + fok
                        + " processed=" + ConversionOrchestrator.getProcessedCount()
                        + " updated=" + ConversionOrchestrator.getUpdatedCount()
                        + " skipped=" + ConversionOrchestrator.getSkippedCount()
                        + " status=" + ConversionOrchestrator.getStatus()
                        + (ferr == null ? "" : " §c错误: " + ferr));
            });
            getLogger().info("generate done: ok=" + fok
                    + " processed=" + ConversionOrchestrator.getProcessedCount()
                    + " updated=" + ConversionOrchestrator.getUpdatedCount());
        });
        return true;
    }

    private void showStatus(CommandSender sender) {
        sender.sendMessage("§eMapSyncer Paper 状态");
        sender.sendMessage("§7缓存目录: " + ServerMapCache.snapshot().root());
        sender.sendMessage("§7增量模式: " + ModConfig.SERVER().getIncrementalUpdateMode()
                + "，intervalTicks=" + ModConfig.SERVER().getIncrementalUpdateIntervalTicks()
                + "，定时=" + ModConfig.SERVER().getScheduledUpdateHour() + ":"
                + String.format("%02d", ModConfig.SERVER().getScheduledUpdateMinute()));
        sender.sendMessage("§7同步半径: " + ModConfig.SERVER().getSyncRadiusRegions()
                + "，world-id: " + ServerSyncHandlerLogic.WORLD_ID_OVERRIDE);
        sender.sendMessage("§7转换状态: " + ConversionOrchestrator.getStatus()
                + "，processed=" + ConversionOrchestrator.getProcessedCount()
                + "，updated=" + ConversionOrchestrator.getUpdatedCount()
                + "，skipped=" + ConversionOrchestrator.getSkippedCount());
        try {
            for (ConversionOrchestrator.DimensionCacheStats st : ConversionOrchestrator.getCacheStats()) {
                sender.sendMessage("§7 - " + st.dimension() + ": " + st.regionCount()
                        + " 个 region，" + String.format("%.1f", st.sizeMB()) + " MB");
            }
        } catch (Throwable t) {
            sender.sendMessage("§7 (缓存统计不可用: " + t + ")");
        }
        sender.sendMessage("§7在线玩家: " + Bukkit.getOnlinePlayers().size());
    }

    @Override
    public java.util.List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (args.length == 1) {
            for (String s : SUBCOMMANDS) if (s.startsWith(args[0].toLowerCase())) out.add(s);
            return out;
        }
        String sub = args[0].toLowerCase();
        if (sub.equals("generate")) {
            if (args.length == 2) {
                for (String d : availableDimensions()) if (d.startsWith(args[1])) out.add(d);
                if ("all".startsWith(args[1].toLowerCase())) out.add("all");
                return out;
            }
            if (args.length == 3) {
                if ("--force".startsWith(args[2])) out.add("--force");
                out.add("<x>");
                return out;
            }
            if (args.length == 4) { out.add("<z>"); return out; }
        }
        if (sub.equals("radius") && args.length == 2) {
            for (String s : new String[]{"0","1","2","3","5","8","10"}) if (s.startsWith(args[1])) out.add(s);
            return out;
        }
        if (sub.equals("incremental")) {
            if (args.length == 2) {
                for (String s : new String[]{"off","tick","scheduled"}) if (s.startsWith(args[1].toLowerCase())) out.add(s);
                return out;
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("tick")) {
                for (String s : new String[]{"2400","6000","12000","24000"}) if (s.startsWith(args[2])) out.add(s);
                return out;
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("scheduled")) {
                for (int h = 0; h < 24; h++) { String s = String.valueOf(h); if (s.startsWith(args[2])) out.add(s); }
                return out;
            }
            if (args.length == 4 && args[1].equalsIgnoreCase("scheduled")) {
                for (String s : new String[]{"0","15","30","45"}) if (s.startsWith(args[3])) out.add(s);
                return out;
            }
        }
        return out;
    }

    private void notifyOnlinePlayers() {
        try {
            long lastGen = com.mapsyncer.server.GenerationCache
                    .getInstance(ServerMapCache.snapshot().root()).getLastGenerationTime();
            com.mapsyncer.platform.UpdateMode mode = ModConfig.SERVER().getIncrementalUpdateMode();
            int ticks = ModConfig.SERVER().getIncrementalUpdateIntervalTicks();
            int interval = com.mapsyncer.server.AutoSyncConfig.computeInterval(mode, ticks);
            com.mapsyncer.network.payload.ServerInstalledPayload payload =
                    new com.mapsyncer.network.payload.ServerInstalledPayload(
                            com.mapsyncer.MapSyncer.VERSION, lastGen, interval, mode, ticks,
                            ModConfig.SERVER().getServerName());
            int sent = 0;
            for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
                if (!p.getListeningPluginChannels().contains("mapsyncer:server_installed")) continue;
                networkHandler.sendToPlayer(((org.bukkit.craftbukkit.entity.CraftPlayer) p).getHandle(), payload);
                sent++;
            }
            getLogger().info("notified " + sent + "/" + Bukkit.getOnlinePlayers().size()
                    + " players (lastGen=" + lastGen + ", interval=" + interval + "min)");
        } catch (Throwable t) {
            getLogger().log(java.util.logging.Level.WARNING, "notifyOnlinePlayers failed", t);
        }
    }

    private java.util.List<String> availableDimensions() {
        java.util.List<String> list = new java.util.ArrayList<>();
        try {
            for (net.minecraft.server.level.ServerLevel level : mcServer.getAllLevels()) {
                list.add(level.dimension().identifier().toString());
            }
        } catch (Throwable t) {
            getLogger().warning("enumerate dimensions failed: " + t);
        }
        if (list.isEmpty()) list.add("minecraft:overworld");
        return list;
    }

    /**
     * 不依赖客户端，自检缓存目录/路径解析/分片数量。
     * 专门用来验证 sync 阶段的路径处理（relativize 混用绝对/相对会抛异常）。
     */
    private void runSelfTest(CommandSender sender) {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            StringBuilder sb = new StringBuilder();
            try {
                java.nio.file.Path root = ServerMapCache.snapshot().root().toAbsolutePath().normalize();
                sb.append("cache root = ").append(root).append("\n");
                if (!java.nio.file.Files.isDirectory(root)) {
                    sb.append("cache dir missing");
                } else {
                    int totalZips = 0;
                    long totalBytes = 0;
                    try (java.util.stream.Stream<java.nio.file.Path> dims = java.nio.file.Files.list(root)) {
                        for (java.nio.file.Path dimDir : dims.filter(java.nio.file.Files::isDirectory).toList()) {
                            String xaeroDim = dimDir.getFileName().toString();
                            int count = 0;
                            long bytes = 0;
                            try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(dimDir)) {
                                for (java.nio.file.Path zip : files.filter(f -> f.getFileName().toString().endsWith(".zip")).toList()) {
                                    // 关键：复刻 sync 阶段的路径解析
                                    String relative = root.relativize(zip.toAbsolutePath().normalize())
                                            .toString().replace('\\', '/');
                                    long size = java.nio.file.Files.size(zip);
                                    count++;
                                    bytes += size;
                                    int parts = Math.max(1, (int) ((size + 27999) / 28000));
                                    if (count <= 3) {
                                        sb.append("  ").append(xaeroDim).append(" ← ").append(relative)
                                          .append(" (").append(size).append("B, ").append(parts).append(" parts)\n");
                                    }
                                }
                            }
                            totalZips += count;
                            totalBytes += bytes;
                            sb.append(xaeroDim).append(": ").append(count).append(" zips, ").append(bytes).append("B\n");
                        }
                    }
                    sb.append("total ").append(totalZips).append(" zips, ").append(totalBytes).append("B");
                }
            } catch (Throwable t) {
                sb.append("SELFTEST FAILED: ").append(t);
                getLogger().log(java.util.logging.Level.WARNING, "selftest failed", t);
            }
            String out = sb.toString();
            getLogger().info("selftest:\n" + out);
            Bukkit.getScheduler().runTask(this, () -> {
                for (String line : out.split("\n")) sender.sendMessage("\u00a77" + line);
            });
        });
    }


    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        networkHandler.onPluginMessage(player, channel, message);
    }
}
