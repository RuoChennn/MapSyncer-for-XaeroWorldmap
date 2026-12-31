package com.mapsyncer.client;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.function.BooleanSupplier;

/** Seed missing regions only from explicitly identified multiplayer endpoints. */
final class ServerMapCache {
    private static final String MARKER = "mapsyncer_server_name.txt";
    private ServerMapCache() {}

    static void reuse(Path target, String identity, BooleanSupplier connected) throws IOException {
        if (identity == null || identity.isBlank() || !connected.getAsBoolean()) return;
        String name = identity.trim();
        Path root = target.getParent();
        if (root == null || !multiplayer(target) || Files.isSymbolicLink(target)) return;
        Files.createDirectories(target);
        Path marker = target.resolve(MARKER);
        if (Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
            if (!matches(marker, name)) return;
        } else {
            Files.writeString(marker, name, StandardOpenOption.CREATE_NEW);
        }
        try (var siblings = Files.list(root)) {
            for (Path source : siblings.sorted().toList()) {
                if (!connected.getAsBoolean()) return;
                if (source.equals(target) || !multiplayer(source) ||
                        !Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS) ||
                        !matches(source.resolve(MARKER), name)) continue;
                try (var files = Files.walk(source)) {
                    var it = files.iterator();
                    while (connected.getAsBoolean() && it.hasNext()) {
                        Path file = it.next();
                        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ||
                                !file.getFileName().toString().matches("-?\\d+_-?\\d+\\.zip")) continue;
                        Path dest = target.resolve(source.relativize(file));
                        if (Files.exists(dest, LinkOption.NOFOLLOW_LINKS)) continue;
                        for (Path dir = dest.getParent(); !dir.equals(target); dir = dir.getParent()) {
                            if (Files.isSymbolicLink(dir)) throw new IOException("Linked map folder: " + dir);
                        }
                        Files.createDirectories(dest.getParent());
                        Path temp = Files.createTempFile(dest.getParent(), "mapsyncer-", ".tmp");
                        try {
                            Files.copy(file, temp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                            if (connected.getAsBoolean() && Files.mismatch(file, temp) == -1) {
                                Files.move(temp, dest);
                            }
                        } catch (FileAlreadyExistsException ignored) {
                            // Xaero or an active sync wrote the region first.
                        } finally {
                            Files.deleteIfExists(temp);
                        }
                    }
                }
            }
        }
    }

    private static boolean matches(Path marker, String name) throws IOException {
        return Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                && Files.size(marker) <= 4096 && name.equals(Files.readString(marker).trim());
    }

    private static boolean multiplayer(Path dir) {
        String id = dir.getFileName().toString();
        return id.startsWith("Multiplayer_") && !id.equals("Multiplayer_LAN") && !id.equals("Multiplayer_Singleplayer");
    }
}
