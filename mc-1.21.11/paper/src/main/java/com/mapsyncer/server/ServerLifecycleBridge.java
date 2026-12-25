package com.mapsyncer.server;

import com.mapsyncer.platform.PlatformManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Paper 侧停服清理（去掉上游的客户端相关清理项）。 */
public final class ServerLifecycleBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger(ServerLifecycleBridge.class);

    private ServerLifecycleBridge() {}

    public static void onServerStopped() {
        try {
            ConversionOrchestrator.shutdownExecutor();
            GenerationCache.resetInstance();
            McaTimestampCache.resetInstance();
            BlockPropertyResolver.clearCache();
            PlatformManager.getPlatform().clearBlockPropertiesCache();
            ServerSyncHandlerLogic.cleanup();
            ServerMapCache.configure(java.nio.file.Path.of("server_map_cache"), null);
            DimensionRegistry.resetRegistration();
            LOGGER.info("Singleton cache cleanup completed");
        } catch (Throwable t) {
            LOGGER.warn("Cleanup failed", t);
        }
    }
}
