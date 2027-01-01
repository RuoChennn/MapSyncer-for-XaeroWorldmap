package com.mapsyncer.server;

/** Paper has no client caches to release. */
public final class ServerLifecycleBridge {
    private ServerLifecycleBridge() {}

    public static void onServerStopped() {
        ServerCleanup.onServerStopped();
    }
}
