package com.mapsyncer.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.function.BooleanSupplier;

/** Seed missing regions only from explicitly identified multiplayer endpoints. */
final class ServerMapCache {
    private static final String MARKER = "mapsyncer_server_name.txt";
    private static final int MAX_MARKER_BYTES = 4096;
    private static final java.util.regex.Pattern REGION = java.util.regex.Pattern.compile(
            "[^/]+/(?:[^/]+/)?(?:caves/-?\\d+/)?-?\\d+_-?\\d+\\.zip");

    @FunctionalInterface
    interface RegionPublisher {
        void publish(Path temporary, Path destination) throws IOException;
    }

    private ServerMapCache() {}

    static void reuse(Path target, String identity, BooleanSupplier connected,
                      RegionPublisher publisher) throws IOException {
        if (identity == null || identity.isBlank() || !connected.getAsBoolean()) return;
        String name = identity.trim();
        if (name.getBytes(StandardCharsets.UTF_8).length > MAX_MARKER_BYTES) {
            throw new IOException("serverName exceeds " + MAX_MARKER_BYTES + " UTF-8 bytes; shorten it before rejoining");
        }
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
                        Path relative = source.relativize(file);
                        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ||
                                !REGION.matcher(relative.toString().replace('\\', '/')).matches()) continue;
                        Path dest = target.resolve(relative);
                        if (Files.exists(dest, LinkOption.NOFOLLOW_LINKS)) continue;
                        for (Path dir = dest.getParent(); !dir.equals(target); dir = dir.getParent()) {
                            if (Files.isSymbolicLink(dir)) throw new IOException("Linked map folder: " + dir);
                        }
                        Files.createDirectories(dest.getParent());
                        Path temp = Files.createTempFile(dest.getParent(), "mapsyncer-", ".tmp");
                        try {
                            Files.copy(file, temp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                            if (connected.getAsBoolean() && Files.mismatch(file, temp) == -1) {
                                publisher.publish(temp, dest);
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
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) return false;
        if (Files.size(marker) > MAX_MARKER_BYTES) {
            System.getLogger(ServerMapCache.class.getName()).log(System.Logger.Level.WARNING,
                    "Oversized server marker {0}. Verify the server identity, shorten serverName, "
                            + "then remove this marker and reconnect.", marker);
            return false;
        }
        return name.equals(Files.readString(marker).trim());
    }

    private static boolean multiplayer(Path dir) {
        String id = dir.getFileName().toString();
        return id.startsWith("Multiplayer_") && !id.equals("Multiplayer_LAN") && !id.equals("Multiplayer_Singleplayer");
    }
}
