package com.mapsyncer.server;

import com.mapsyncer.platform.PlatformManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 服务端生命周期统一入口 — 三 Loader 停服时必须执行相同清理清单。
 */
public final class ServerCleanup {

    private static final Logger LOGGER = LoggerFactory.getLogger(ServerCleanup.class);

    private ServerCleanup() {}

    /**
     * 服务端停止时的完整清理（checklist）。
     */
    public static void onServerStopped() {
        LOGGER.info("Server stopped, cleaning up singleton cache instances");

        IncrementalUpdateHandlerLogic.resetInstance();
        ConversionOrchestrator.shutdownExecutor();

        GenerationCache.resetInstance();
        McaTimestampCache.resetInstance();

        BlockPropertyResolver.clearCache();
        PlatformManager.getPlatform().clearBlockPropertiesCache();

        ServerSyncHandlerLogic.cleanup();
        ServerMapCache.configure(java.nio.file.Path.of("server_map_cache"), null);
        DimensionRegistry.resetRegistration();

        LOGGER.info("Singleton cache cleanup completed");
    }
}
