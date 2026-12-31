package com.mapsyncer.client;

import java.nio.file.Files;
import java.nio.file.Path;

public final class ServerMapCacheRegression {
    private static void check(boolean value, String reason) {
        if (!value) throw new AssertionError(reason);
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path old = root.resolve("Multiplayer_old");
        Path target = root.resolve("Multiplayer_current");
        Path region = Path.of("null/mw$world/-2_3.zip");
        Path cave = Path.of("null/mw$world/caves/4/0_0.zip");
        Files.createDirectories(old.resolve(cave).getParent());
        Files.writeString(old.resolve(region), "old");
        Files.writeString(old.resolve(cave), "cave");
        Files.writeString(old.resolve("settings.txt"), "do not copy");
        ServerMapCache.reuse(old, "one", () -> true);
        ServerMapCache.reuse(target, "", () -> true);
        check(!Files.exists(target), "empty identity must not guess");
        ServerMapCache.reuse(target, "one", () -> false);
        check(!Files.exists(target), "disconnected");
        Path different = root.resolve("Multiplayer_other");
        ServerMapCache.reuse(different, "two", () -> true);
        check(!Files.exists(different.resolve(region)), "different servers");
        ServerMapCache.reuse(different, "one", () -> true);
        check(!Files.exists(different.resolve(region)), "conflicting destination marker");
        Files.createDirectories(target.resolve(region).getParent());
        Files.writeString(target.resolve(region), "local");
        ServerMapCache.reuse(target, "one", () -> true);
        check(Files.readString(target.resolve(region)).equals("local"), "preserve existing regions");
        check(Files.readString(target.resolve(cave)).equals("cave"), "missing cave");
        check(!Files.exists(target.resolve("settings.txt")), "region data only");
        Path lan = root.resolve("Multiplayer_LAN");
        ServerMapCache.reuse(lan, "one", () -> true);
        check(!Files.exists(lan), "LAN isolation");
        System.out.println("ServerMapCacheRegression: 8 assertions passed");
    }
}
