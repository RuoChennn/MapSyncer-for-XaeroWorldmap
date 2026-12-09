package com.mapsyncer.platform.impl;

import com.mapsyncer.config.ConcurrentRegionsConfig;
import com.mapsyncer.config.DimensionScanConfig;
import com.mapsyncer.config.ModConfig;
import com.mapsyncer.mca.DimensionTypeInfo;
import com.mapsyncer.platform.BlockProperties;
import com.mapsyncer.platform.Platform;
import com.mapsyncer.platform.PlatformType;
import com.mapsyncer.platform.UpdateMode;
import com.mapsyncer.server.BlockPropertyResolver;
import com.mapsyncer.util.DimensionPathMapping;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Paper 平台实现：复用上游 Fabric 实现的结构，去掉客户端相关部分。
 */
public class PaperPlatform implements Platform {

    private static final Logger LOGGER = LoggerFactory.getLogger(PaperPlatform.class);

    private MinecraftServer server;
    private static final Map<String, BlockProperties> blockPropertiesCache = new HashMap<>();

    public void setServer(MinecraftServer server) {
        this.server = server;
    }

    public MinecraftServer getServer() {
        return server;
    }

    @Override public PlatformType getType() { return PlatformType.FABRIC; }
    @Override public String getServerCommandPrefix() { return "mapsyncerpaper"; }
    @Override public String getMinecraftVersion() { return "26.3"; }
    @Override public int getMajorVersion() { return 26; }
    @Override public String getPlatformName() { return "Paper 26.3"; }
    @Override public boolean isClientEnvironment() { return false; }

    // ===== 方块属性 =====

    @Override
    public BlockProperties getBlockProperties(String blockName) {
        BlockProperties cached = blockPropertiesCache.get(blockName);
        if (cached != null) return cached;
        try {
            ResourceLocation loc = ResourceLocation.tryParse(blockName);
            Optional<Block> blockOpt = BuiltInRegistries.BLOCK.getOptional(loc);
            if (blockOpt.isEmpty()) {
                BlockProperties fallback = new BlockProperties(
                        false, false, false, false, false, false, false, false,
                        false, false, 15, 0, false, 0xFFFFFF);
                blockPropertiesCache.put(blockName, fallback);
                return fallback;
            }
            BlockPropertyResolver.BlockProperties props = BlockPropertyResolver.getProperties(blockName);
            BlockProperties result = new BlockProperties(
                    props.isAir(), props.isWater(), props.isLava(), props.isFluid(),
                    props.isTransparent(), props.isInvisible(), props.isFlower(), props.isPlant(),
                    props.isGrassBlock(), props.isGlowing(), props.lightBlock(), props.lightEmission(),
                    props.canBeWaterlogged(), mapColorOf(blockOpt.get()));
            blockPropertiesCache.put(blockName, result);
            return result;
        } catch (Exception e) {
            LOGGER.debug("Failed to get block properties for {}: {}", blockName, e.getMessage());
            return BlockProperties.EMPTY;
        }
    }

    /** 服务端取色：用原版 MapColor（没有客户端贴图采样） */
    private int mapColorOf(Block block) {
        try {
            BlockState state = block.defaultBlockState();
            MapColor mc = state.getMapColor(null, null);
            return mc == null ? 0xFFFFFF : mc.col;
        } catch (Throwable t) {
            return 0xFFFFFF;
        }
    }

    @Override public int getPatternColor(String blockName) { return 0xFFFFFF; }

    // ===== 世界信息 =====

    @Override public int getDefaultMinBuildHeight() { return -64; }
    @Override public int getDefaultMaxBuildHeight() { return 320; }

    // ===== 维度 =====

    @Override public String getXaeroDimensionPath(String dimensionId) {
        return DimensionPathMapping.getInstance().toXaeroDimension(dimensionId);
    }

    @Override public DimensionTypeInfo getDimensionTypeInfo(String dimensionId) {
        return DimensionTypeInfo.fromDimensionId(dimensionId);
    }

    // ===== 配置 =====

    @Override public int getSyncRadiusRegions() { return ModConfig.SERVER().getSyncRadiusRegions(); }
    @Override public void setSyncRadiusRegions(int r) { ModConfig.SERVER().setSyncRadiusRegions(r); }
    @Override public int getSyncSpeedLimitKBps() { return ModConfig.SERVER().getSyncSpeedLimitKBps(); }
    @Override public int getMaxSyncPacketSize() { return ModConfig.SERVER().getMaxSyncPacketSize(); }
    @Override public int getMaxConcurrentRegions() { return ConcurrentRegionsConfig.resolve(ModConfig.SERVER().getMaxConcurrentRegions()); }
    @Override public boolean isDebugLoggingEnabled() { return ModConfig.SERVER().getEnableDebugLogging(); }
    @Override public int getClientHashThreads() { return 1; }
    @Override public int getMapRegionLoadIntervalTicks() { return 1; }
    @Override public boolean isIntegratedHostSilentUpdateEnabled() { return false; }
    @Override public boolean isClientAutoSyncEnabled() { return false; }
    @Override public void setClientAutoSyncEnabled(boolean enabled) { }
    @Override public UpdateMode getIncrementalUpdateMode() { return ModConfig.SERVER().getIncrementalUpdateMode(); }
    @Override public int getIncrementalUpdateIntervalTicks() { return ModConfig.SERVER().getIncrementalUpdateIntervalTicks(); }
    @Override public int getScheduledUpdateHour() { return ModConfig.SERVER().getScheduledUpdateHour(); }
    @Override public int getScheduledUpdateMinute() { return ModConfig.SERVER().getScheduledUpdateMinute(); }
    @Override public void setIncrementalUpdateMode(UpdateMode m) { ModConfig.SERVER().setIncrementalUpdateMode(m); }
    @Override public void setIncrementalUpdateIntervalTicks(int i) { ModConfig.SERVER().setIncrementalUpdateIntervalTicks(i); }
    @Override public void setScheduledUpdateHour(int h) { ModConfig.SERVER().setScheduledUpdateHour(h); }
    @Override public void setScheduledUpdateMinute(int m) { ModConfig.SERVER().setScheduledUpdateMinute(m); }
    @Override public void saveConfig() { ModConfig.SERVER().save(); }
    @Override public void reloadConfig() { ModConfig.SERVER().reload(); }
    @Override public java.util.List<String> getDimensionConfigs() { return ModConfig.SERVER().getDimensionConfigs(); }
    @Override public void setDimensionConfigs(java.util.List<String> c) { ModConfig.SERVER().setDimensionConfigs(c); }
    @Override public java.util.List<DimensionScanConfig> parseDimensionConfigs() { return ModConfig.SERVER().parseDimensionConfigs(); }
    @Override public DimensionScanConfig getConfigForDimension(String p) { return ModConfig.SERVER().getConfigForDimension(p); }

    // ===== 路径 =====

    @Override
    public Path getServerMapCacheDir() {
        // 与 ConversionOrchestrator / ServerMapCache 使用同一根目录，避免生成到 A 却从 B 读
        return com.mapsyncer.server.ConversionOrchestrator.getCacheDir();
    }

    @Override public Path getClientXaeroWorldMapDir() { return null; }
    @Override public String getCurrentServerDirectoryName() { return "Multiplayer_Server"; }
    @Override public String getServerName() { return ModConfig.SERVER().getServerName(); }
    @Override public Logger getLogger() { return LOGGER; }

    // ===== 工具 =====

    @Override
    public boolean matchesBlockPattern(String blockName, String pattern) {
        String name = blockName.toLowerCase();
        return name.endsWith(pattern.toLowerCase()) || name.contains(pattern.toLowerCase());
    }

    @Override
    public Map<String, String> parseBlockProperties(String blockStateString) {
        Map<String, String> props = new HashMap<>();
        int s = blockStateString.indexOf('['), e = blockStateString.lastIndexOf(']');
        if (s >= 0 && e > s) {
            for (String pair : blockStateString.substring(s + 1, e).split(",")) {
                String[] kv = pair.split("=");
                if (kv.length == 2) props.put(kv[0].trim(), kv[1].trim());
            }
        }
        return props;
    }

    private final Set<String> updatedRegions = new HashSet<>();

    @Override
    public void recordUpdatedRegions(Set<RegionCoord> regions) {
        for (RegionCoord c : regions) updatedRegions.add(c.x() + "," + c.z() + "," + c.caveLayer());
    }

    public Set<String> getUpdatedRegions() { return updatedRegions; }

    @Override public void clearBlockPropertiesCache() { blockPropertiesCache.clear(); }
}
