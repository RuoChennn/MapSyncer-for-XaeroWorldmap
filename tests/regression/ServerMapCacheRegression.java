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
        ServerMapCache.reuse(old, "one", () -> true, Files::move);
        ServerMapCache.reuse(target, "", () -> true, Files::move);
        check(!Files.exists(target), "empty identity must not guess");
        ServerMapCache.reuse(target, "one", () -> false, Files::move);
        check(!Files.exists(target), "disconnected");
        Path different = root.resolve("Multiplayer_other");
        ServerMapCache.reuse(different, "two", () -> true, Files::move);
        check(!Files.exists(different.resolve(region)), "different servers");
        ServerMapCache.reuse(different, "one", () -> true, Files::move);
        check(!Files.exists(different.resolve(region)), "conflicting destination marker");
        Files.createDirectories(target.resolve(region).getParent());
        Files.writeString(target.resolve(region), "local");
        ServerMapCache.reuse(target, "one", () -> true, Files::move);
        check(Files.readString(target.resolve(region)).equals("local"), "preserve existing regions");
        check(Files.readString(target.resolve(cave)).equals("cave"), "missing cave");
        check(!Files.exists(target.resolve("settings.txt")), "region data only");
        Path lan = root.resolve("Multiplayer_LAN");
        ServerMapCache.reuse(lan, "one", () -> true, Files::move);
        check(!Files.exists(lan), "LAN isolation");
        Path limit = root.resolve("Multiplayer_limit");
        String unicode = "界".repeat(1365);
        try {
            ServerMapCache.reuse(limit, unicode + "ab", () -> true, Files::move);
            throw new AssertionError("4097 UTF-8 bytes must be rejected");
        } catch (java.io.IOException expected) {
            check(!Files.exists(limit), "oversized identity must not leave a marker");
        }
        ServerMapCache.reuse(limit, unicode + "a", () -> true, Files::move);
        Path marker = limit.resolve("mapsyncer_server_name.txt");
        check(Files.size(marker) == 4096, "accept exactly 4096 bytes");
        Files.writeString(marker, "x".repeat(4097));
        ServerMapCache.reuse(limit, "one", () -> true, Files::move);
        check(!Files.exists(limit.resolve(region)) && Files.size(marker) == 4097, "protect old oversized markers");

        for (String name : new String[]{"prod\\eu", "prod\\user", " leading =:#!", "世界\t\n\r\f\\"}) {
            var props = new java.util.Properties();
            var escaped = com.mapsyncer.util.PropertiesHelper.escapeValue(name);
            props.load(new java.io.StringReader("serverName=" + escaped + "\n"));
            check(name.equals(props.getProperty("serverName")), "serverName must round trip");
        }
        System.out.println("ServerMapCacheRegression passed");
    }
}
