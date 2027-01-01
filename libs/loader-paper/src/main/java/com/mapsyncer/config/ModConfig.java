package com.mapsyncer.config;

import com.mapsyncer.mca.DimensionTypeInfo;
import com.mapsyncer.platform.UpdateMode;
import com.mapsyncer.util.PropertiesHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Properties;

import com.mapsyncer.config.DimensionConfigParser;
import com.mapsyncer.config.DimensionScanConfig;
import com.mapsyncer.config.ScanMode;

/* Paper server configuration. YAML overrides are applied by MapSyncerPaperPlugin. */
public final class ModConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger(ModConfig.class);
    private static volatile ServerConfig serverInstance;

    private ModConfig() {}

    public static synchronized ServerConfig getServerConfig(Path configDir) {
        if (serverInstance == null) {
            serverInstance = new ServerConfig(configDir.resolve("mapsyncer-server.properties"));
        }
        return serverInstance;
    }

    public static ServerConfig SERVER() {
        if (serverInstance == null) throw new IllegalStateException("Paper config not initialized");
        return serverInstance;
    }

    public static class ServerConfig {

        // ========== 通用设置 ==========
        private volatile boolean enableDebugLogging = false;
        private volatile int maxConcurrentRegions = ConcurrentRegionsConfig.AUTO;
        private volatile int maxSyncPacketSize = 262144;
        private volatile int syncSpeedLimitKBps = 1024;
        private volatile int syncRadiusRegions = 0;

        /**
         * 服务端统一标识名（多入口复用同一地图缓存）。
         * 客户端用此名而非 IP 命名存档目录，多个入口/域名/IP 映射到同一份地图缓存。
         * 留空则客户端回退到 IP 命名（兼容旧行为）。
         */
        private volatile String serverName = "";

        // ========== 增量更新设置 ==========
        private volatile UpdateMode incrementalUpdateMode = UpdateMode.DISABLED;
        private volatile int incrementalUpdateIntervalTicks = 6000;
        private volatile int scheduledUpdateHour = 4;
        private volatile int scheduledUpdateMinute = 0;

        // ========== 维度扫描配置 ==========
        private volatile ScanMode defaultScanMode = ScanMode.SURFACE;
        private volatile int defaultCaveStart = 63;
        private volatile List<String> dimensionConfigs = new ArrayList<>();

        /** 配置文件路径 */
        private final Path configFile;

        /**
         * 构造服务端配置
         *
         * @param configFile 配置文件路径
         */
        public ServerConfig(Path configFile) {
            this.configFile = configFile;
            load();
            // 初始化默认维度配置
            if (dimensionConfigs.isEmpty()) {
                dimensionConfigs = getDefaultDimensionConfigStrings();
            }
            // 首次启动时自动生成默认配置文件
            if (!Files.exists(configFile)) {
                save();
            }
        }

        /**
         * 获取原版维度的默认配置
         */
        private List<String> getDefaultDimensionConfigStrings() {
            return DimensionConfigParser.getDefaultDimensionConfigStrings();
        }

        /**
         * 从文件加载配置
         */
        private void load() {
            if (!Files.exists(configFile)) {
                return;
            }
            try {
                loadFromDisk();
            } catch (IOException | IllegalArgumentException e) {
                LOGGER.warn("Failed to load server config, using defaults: {}", e.getMessage());
            }
        }

        private void loadFromDisk() throws IOException {
            String fileText = Files.readString(configFile);
            Properties props = new Properties();
            try (StringReader reader = new StringReader(DimensionConfigParser.stripDimensionConfigsListBlock(fileText))) {
                props.load(reader);
            }

            boolean loadedEnableDebugLogging = Boolean.parseBoolean(
                    PropertiesHelper.get(props, "enableDebugLogging", "enable_debug_logging", "false"));
            int loadedMaxConcurrentRegions = ConcurrentRegionsConfig.clampConfigured(Integer.parseInt(
                    PropertiesHelper.get(props, "maxConcurrentRegions", "max_concurrent_regions", "0")));
            int loadedMaxSyncPacketSize = Integer.parseInt(
                    PropertiesHelper.get(props, "maxSyncPacketSize", "max_sync_packet_size", "262144"));
            int loadedSyncRadiusRegions = Math.max(0, Integer.parseInt(
                    PropertiesHelper.get(props, "syncRadiusRegions", "sync_radius_regions", "0")));
            int loadedSyncSpeedLimitKBps = Integer.parseInt(
                    PropertiesHelper.get(props, "syncSpeedLimitKBps", "sync_speed_limit_kbps", "1024"));
            String loadedServerName = PropertiesHelper.get(props, "serverName", "server_name", "");
            UpdateMode loadedIncrementalUpdateMode = UpdateMode.valueOf(
                    PropertiesHelper.get(props, "incrementalUpdateMode", "incremental_update_mode", "DISABLED"));
            int loadedIncrementalUpdateIntervalTicks = Integer.parseInt(
                    PropertiesHelper.get(props, "incrementalUpdateIntervalTicks", "incremental_update_interval_ticks", "6000"));
            int loadedScheduledUpdateHour = Integer.parseInt(
                    PropertiesHelper.get(props, "scheduledUpdateHour", "scheduled_update_hour", "4"));
            int loadedScheduledUpdateMinute = Integer.parseInt(
                    PropertiesHelper.get(props, "scheduledUpdateMinute", "scheduled_update_minute", "0"));
            ScanMode loadedDefaultScanMode = ScanMode.valueOf(
                    PropertiesHelper.get(props, "defaultScanMode", "default_scan_mode", "SURFACE"));
            int loadedDefaultCaveStart = Integer.parseInt(
                    PropertiesHelper.get(props, "defaultCaveStart", "default_cave_start", "63"));

            if (loadedScheduledUpdateHour < 0 || loadedScheduledUpdateHour > 23
                    || loadedScheduledUpdateMinute < 0 || loadedScheduledUpdateMinute > 59) {
                throw new IllegalArgumentException("Scheduled update time must be between 00:00 and 23:59");
            }
            if (loadedIncrementalUpdateIntervalTicks < 2400 || loadedIncrementalUpdateIntervalTicks > 72000) {
                throw new IllegalArgumentException("Incremental interval must be between 2400 and 72000 ticks");
            }
            if (loadedMaxSyncPacketSize <= 0) {
                throw new IllegalArgumentException("Maximum sync packet size must be positive");
            }
            List<String> loadedDimensions = DimensionConfigParser.loadDimensionConfigEntries(fileText, props);

            enableDebugLogging = loadedEnableDebugLogging;
            maxConcurrentRegions = loadedMaxConcurrentRegions;
            maxSyncPacketSize = loadedMaxSyncPacketSize;
            syncRadiusRegions = loadedSyncRadiusRegions;
            syncSpeedLimitKBps = loadedSyncSpeedLimitKBps;
            serverName = loadedServerName;
            incrementalUpdateMode = loadedIncrementalUpdateMode;
            incrementalUpdateIntervalTicks = loadedIncrementalUpdateIntervalTicks;
            scheduledUpdateHour = loadedScheduledUpdateHour;
            scheduledUpdateMinute = loadedScheduledUpdateMinute;
            defaultScanMode = loadedDefaultScanMode;
            defaultCaveStart = loadedDefaultCaveStart;
            dimensionConfigs = loadedDimensions;
            LOGGER.info("Loaded config from: {}", configFile);
        }

        public void reload() {
            try {
                loadFromDisk();
                DimensionConfigParser.invalidateCache();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException("Failed to reload " + configFile, e);
            }
        }

        public void save() {
            try {
                Files.createDirectories(configFile.getParent());

                StringBuilder sb = new StringBuilder();
                sb.append("# MapSyncer Server Configuration\n");
                sb.append("#\n");

                // ========== 通用设置 ==========
                sb.append("# ========================================\n");
                sb.append("# 通用设置 / General settings\n");
                sb.append("# ========================================\n");
                sb.append("#\n");
                sb.append("# 启用调试日志记录（用于地图生成过程调试）\n");
                sb.append("# Enable debug logging for map generation\n");
                sb.append("enableDebugLogging=" + enableDebugLogging + "\n");
                sb.append("\n");
                sb.append("# 同时转换区域数；0 = 自动（逻辑处理器数 - 2，最小 1，最大 16）\n");
                sb.append("# Max concurrent region conversions; 0 = auto (logical CPUs - 2, min 1, max 16)\n");
                sb.append("# 范围：0 - 16（0=自动） / Range: 0 - 16 (0=auto)\n");
                sb.append("maxConcurrentRegions=" + maxConcurrentRegions + "\n");
                sb.append("\n");
                sb.append("# 同步数据包最大字节数\n");
                sb.append("# Maximum sync packet size in bytes\n");
                sb.append("#\n");
                sb.append("# 大小选项供快速参考（均能被 1024KB/s 整除）：\n");
                sb.append("#   65536  = 64KB  （保守，1024KB/s 时每秒 16 包）\n");
                sb.append("#   131072 = 128KB （平衡，1024KB/s 时每秒 8 包）\n");
                sb.append("#   262144 = 256KB （推荐，1024KB/s 时每秒 4 包）\n");
                sb.append("#   524288 = 512KB （高效，1024KB/s 时每秒 2 包）\n");
                sb.append("#   1048576 = 1MB  （最大，1024KB/s 时每秒 1 包）\n");
                sb.append("# 默认：256KB（推荐），范围：64KB - 1MB\n");
                sb.append("#\n");
                sb.append("# Size options for quick reference (all divide 1024KB/s evenly):\n");
                sb.append("#   65536  = 64KB  (conservative, 16 packets/s at 1024KB/s)\n");
                sb.append("#   131072 = 128KB (balanced, 8 packets/s at 1024KB/s)\n");
                sb.append("#   262144 = 256KB (recommended, 4 packets/s at 1024KB/s)\n");
                sb.append("#   524288 = 512KB (efficient, 2 packets/s at 1024KB/s)\n");
                sb.append("#   1048576 = 1MB  (maximum, 1 packet/s at 1024KB/s)\n");
                sb.append("# Default: 256KB (recommended), Range: 64KB - 1MB\n");
                sb.append("maxSyncPacketSize=" + maxSyncPacketSize + "\n");
                sb.append("\n");
                sb.append("# 同步速度限制 KB/s（0 = 无限制）\n");
                sb.append("# Sync speed limit in KB/s (0 = unlimited)\n");
                sb.append("#\n");
                sb.append("# 速度选项供快速参考：\n");
                sb.append("#   100  = 100KB/s  （慢速，适合带宽受限）\n");
                sb.append("#   512  = 512KB/s  （中等，半 MiB）\n");
                sb.append("#   1024 = 1024KB/s = 1MiB/s （默认，推荐）\n");
                sb.append("#   5120 = 5120KB/s = 5MiB/s （快速，适合局域网）\n");
                sb.append("#   10240 = 10240KB/s = 10MiB/s （非常快）\n");
                sb.append("#\n");
                sb.append("# Speed options for quick reference:\n");
                sb.append("#   100  = 100KB/s  (slow, suitable for limited bandwidth)\n");
                sb.append("#   512  = 512KB/s  (moderate, half MiB)\n");
                sb.append("#   1024 = 1024KB/s = 1MiB/s (default, recommended)\n");
                sb.append("#   5120 = 5120KB/s = 5MiB/s (fast, suitable for LAN)\n");
                sb.append("#   10240 = 10240KB/s = 10MiB/s (very fast)\n");
                sb.append("#\n");
                sb.append("# 默认：1024（1MiB/s），范围：0 - 10240\n");
                sb.append("# Default: 1024 (1MiB/s), Range: 0 - 10240\n");
                sb.append("syncSpeedLimitKBps=" + syncSpeedLimitKBps + "\n");
                sb.append("# Player-centered region radius (square), current dimension only; 0 = unlimited\n");
                sb.append("syncRadiusRegions=" + syncRadiusRegions + "\n");
                sb.append("\n");
                sb.append("# ========================================\n");
                sb.append("# 多入口地图缓存复用 / Multi-Entry Cache Reuse\n");
                sb.append("# ========================================\n");
                sb.append("#\n");
                sb.append("# 服务端统一标识名（多入口复用同一地图缓存）\n");
                sb.append("# 客户端用此名而非 IP 命名存档目录，多个入口/域名/IP 映射到同一份地图缓存\n");
                sb.append("# 留空则客户端回退到 IP 命名（兼容旧行为）\n");
                sb.append("#\n");
                sb.append("# Server identity name for multi-entry cache reuse\n");
                sb.append("# Client uses this name instead of IP for save directory\n");
                sb.append("# Multiple entry points/domains/IPs share the same map cache\n");
                sb.append("# Leave empty to fall back to IP naming (backward compatible)\n");
                sb.append("serverName=" + serverName + "\n");
                sb.append("\n");

                // ========== 增量更新设置 ==========
                sb.append("# ========================================\n");
                sb.append("# 增量更新设置 / Incremental update settings\n");
                sb.append("# ========================================\n");
                sb.append("#\n");
                sb.append("# 增量更新模式：DISABLED（禁用），TICK（按 tick 周期更新），SCHEDULED（每日定时更新）\n");
                sb.append("# Incremental update mode: DISABLED (off), TICK (periodic by ticks), SCHEDULED (daily at specific time)\n");
                sb.append("incrementalUpdateMode=" + incrementalUpdateMode.name() + "\n");
                sb.append("\n");
                sb.append("# TICK 模式的更新间隔（20 ticks = 1 秒，默认 6000 = 5 分钟）\n");
                sb.append("# Interval in server ticks for TICK mode (20 ticks = 1 second, default 6000 = 5 minutes)\n");
                sb.append("# 范围：2400 - 72000 / Range: 2400 - 72000\n");
                sb.append("incrementalUpdateIntervalTicks=" + incrementalUpdateIntervalTicks + "\n");
                sb.append("\n");
                sb.append("# SCHEDULED 模式的更新时间（小时，0-23，使用服务器本地时区）\n");
                sb.append("# Hour of day for SCHEDULED mode (0-23, uses server's local timezone)\n");
                sb.append("scheduledUpdateHour=" + scheduledUpdateHour + "\n");
                sb.append("\n");
                sb.append("# SCHEDULED 模式的更新时间（分钟，0-59）\n");
                sb.append("# Minute of hour for SCHEDULED mode (0-59)\n");
                sb.append("scheduledUpdateMinute=" + scheduledUpdateMinute + "\n");
                sb.append("\n");

                // ========== 维度扫描配置 ==========
                sb.append("# ========================================\n");
                sb.append("# 维度扫描设置 / Dimension scan settings\n");
                sb.append("# ========================================\n");
                sb.append("#\n");
                sb.append("# 未在 dimension_configs 中的维度的默认层计划（SURFACE=仅地表，CAVE=单层洞穴）\n");
                sb.append("# Default layer plan fallback for dimensions not in dimension_configs\n");
                sb.append("# SURFACE = surface only; CAVE = single cave layer at defaultCaveStart\n");
                sb.append("defaultScanMode=" + defaultScanMode.name() + "\n");
                sb.append("\n");
                sb.append("# defaultScanMode=CAVE 时的 caveStart Y（对应 caves(Y) 层计划）\n");
                sb.append("# Cave start Y when defaultScanMode=CAVE (maps to layerPlan caves(Y))\n");
                sb.append("# 范围：-512 - 512 / Range: -512 - 512\n");
                sb.append("defaultCaveStart=" + defaultCaveStart + "\n");
                sb.append("\n");
                DimensionConfigParser.appendEntriesToPropertiesFile(sb, dimensionConfigs);

                Files.writeString(configFile, sb.toString());
                DimensionConfigParser.invalidateCache();

                LOGGER.info("Saved config to: {}", configFile);
            } catch (Exception e) {
                LOGGER.error("Failed to save config: {}", e.getMessage());
            }
        }

        // ========== Getter 方法 ==========

        public boolean getEnableDebugLogging() {
            return enableDebugLogging;
        }

        public int getMaxConcurrentRegions() {
            return maxConcurrentRegions;
        }

        public int getMaxSyncPacketSize() {
            return maxSyncPacketSize;
        }

        public int getSyncRadiusRegions() { return syncRadiusRegions; }

        public void setSyncRadiusRegions(int value) { syncRadiusRegions = Math.max(0, value); }

        public int getSyncSpeedLimitKBps() {
            return syncSpeedLimitKBps;
        }

        /**
         * 获取服务端统一标识名（多入口复用同一地图缓存）。
         * 留空表示未配置，客户端应回退到 IP 命名。
         */
        public String getServerName() {
            return serverName;
        }

        public UpdateMode getIncrementalUpdateMode() {
            return incrementalUpdateMode;
        }

        public int getIncrementalUpdateIntervalTicks() {
            return incrementalUpdateIntervalTicks;
        }

        public int getScheduledUpdateHour() {
            return scheduledUpdateHour;
        }

        public int getScheduledUpdateMinute() {
            return scheduledUpdateMinute;
        }

        public ScanMode getDefaultScanMode() {
            return defaultScanMode;
        }

        public int getDefaultCaveStart() {
            return defaultCaveStart;
        }

        public List<String> getDimensionConfigs() {
            return new ArrayList<>(dimensionConfigs);
        }

        // ========== Setter 方法 ==========

        public void setEnableDebugLogging(boolean value) {
            enableDebugLogging = value;
        }

        public void setMaxConcurrentRegions(int value) {
            maxConcurrentRegions = ConcurrentRegionsConfig.clampConfigured(value);
        }

        public void setMaxSyncPacketSize(int value) {
            maxSyncPacketSize = Math.max(65536, Math.min(1048576, value));
        }

        public void setSyncSpeedLimitKBps(int value) {
            syncSpeedLimitKBps = Math.max(0, Math.min(10240, value));
        }

        public void setIncrementalUpdateMode(UpdateMode value) {
            incrementalUpdateMode = value;
        }

        public void setIncrementalUpdateIntervalTicks(int value) {
            incrementalUpdateIntervalTicks = Math.max(2400, Math.min(72000, value));
        }

        public void setScheduledUpdateHour(int value) {
            scheduledUpdateHour = Math.max(0, Math.min(23, value));
        }

        public void setScheduledUpdateMinute(int value) {
            scheduledUpdateMinute = Math.max(0, Math.min(59, value));
        }

        public void setDefaultScanMode(ScanMode value) {
            defaultScanMode = value;
        }

        public void setDefaultCaveStart(int value) {
            defaultCaveStart = Math.max(-512, Math.min(512, value));
        }

        public void setDimensionConfigs(List<String> value) {
            dimensionConfigs = new ArrayList<>(value);
            DimensionConfigParser.invalidateCache();
        }

        /**
         * 解析维度配置列表
         */
        public List<DimensionScanConfig> parseDimensionConfigs() {
            return DimensionConfigParser.parseDimensionConfigs(dimensionConfigs);
        }

        /**
         * 解析单个配置字符串
         */
        private DimensionScanConfig parseConfigString(String configStr) {
            return DimensionConfigParser.parseConfigString(configStr);
        }

        /**
         * 获取特定维度的扫描配置
         */
        public DimensionScanConfig getConfigForDimension(String dimensionPath) {
            return DimensionConfigParser.getConfigForDimension(
                dimensionPath, dimensionConfigs, defaultScanMode, defaultCaveStart);
        }
    }
}