package com.mapsyncer.server;

import com.mapsyncer.util.HashUtils;
import com.mapsyncer.util.PropertiesCacheIO.TimestampHashEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Keeps the displayed map intact until every forced conversion task succeeds. */
final class ForcedMapOutput implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(ForcedMapOutput.class);
    private static final String REGION_PATH = "(?:caves/-?\\d+/)?-?\\d+_-?\\d+\\.zip";
    private static final Pattern REGION = Pattern.compile(REGION_PATH);
    private static final Pattern LEGACY_REGION = Pattern.compile("(?:mw\\$[^/]+/)?" + REGION_PATH);

    private final Path directory;
    private final Path output;
    private final Path backup;
    private boolean retainBackup;

    ForcedMapOutput(Path cacheRoot) throws IOException {
        Path parent = cacheRoot.getParent();
        directory = Files.createTempDirectory(parent != null ? parent : cacheRoot, ".mapsyncer-force-");
        output = directory.resolve("output");
        backup = directory.resolve("backup");
    }

    Path output() {
        return output;
    }

    Map<String, TimestampHashEntry> publish(Path target, String dimension, boolean includeLegacy) throws IOException {
        List<Path> generated = list(output, REGION);
        if (generated.isEmpty()) {
            throw new IOException("Forced conversion did not produce any region ZIPs");
        }
        long timestamp = System.currentTimeMillis() / 1000;
        Map<String, TimestampHashEntry> index = new HashMap<>();
        for (Path relative : generated) {
            String key = relative.toString().replace('\\', '/');
            index.put(dimension + "/" + key.substring(0, key.length() - 4),
                    new TimestampHashEntry(timestamp, HashUtils.computeFileHash(output.resolve(relative))));
        }

        List<Path> originals = list(target, includeLegacy ? LEGACY_REGION : REGION);
        for (Path relative : originals) {
            Path saved = backup.resolve(relative);
            Files.createDirectories(saved.getParent());
            Files.copy(target.resolve(relative), saved, StandardCopyOption.COPY_ATTRIBUTES);
        }

        var originalPaths = java.util.Set.copyOf(originals);
        for (Path relative : generated) {
            if (!originalPaths.contains(relative) && !Files.notExists(target.resolve(relative))) {
                throw new IOException("Destination could not be backed up: " + target.resolve(relative));
            }
        }

        List<Path> touched = new ArrayList<>();
        try {
            for (Path relative : generated) {
                Path destination = target.resolve(relative);
                Files.createDirectories(destination.getParent());
                touched.add(relative);
                replace(output.resolve(relative), destination);
            }
            var generatedPaths = java.util.Set.copyOf(generated);
            for (Path relative : originals) {
                if (!generatedPaths.contains(relative)) {
                    touched.add(relative);
                    Files.deleteIfExists(target.resolve(relative));
                }
            }
        } catch (IOException e) {
            for (int i = touched.size() - 1; i >= 0; i--) {
                Path relative = touched.get(i);
                try {
                    Path saved = backup.resolve(relative);
                    if (Files.exists(saved)) {
                        replace(saved, target.resolve(relative));
                    } else {
                        Files.deleteIfExists(target.resolve(relative));
                    }
                } catch (IOException rollbackError) {
                    retainBackup = true;
                    e.addSuppressed(rollbackError);
                }
            }
            throw e;
        }
        return index;
    }

    private static List<Path> list(Path root, Pattern pattern) throws IOException {
        if (Files.notExists(root)) {
            return List.of();
        }
        try (var files = Files.walk(root)) {
            return files.filter(Files::isRegularFile).map(root::relativize)
                    .filter(path -> pattern.matcher(path.toString().replace('\\', '/')).matches()).toList();
        } catch (java.io.UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private static void replace(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Override
    public void close() {
        if (retainBackup) {
            LOGGER.error("Forced map rollback was incomplete. Remaining backups: {}", backup);
            return;
        }
        try (var files = Files.walk(directory)) {
            for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException | java.io.UncheckedIOException e) {
            LOGGER.warn("Unable to clean forced map staging directory {}", directory, e);
        }
    }
}
