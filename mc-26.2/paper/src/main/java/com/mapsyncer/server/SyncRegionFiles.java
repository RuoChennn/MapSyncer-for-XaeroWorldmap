package com.mapsyncer.server;

import com.mapsyncer.network.payload.ChunkMapData;
import com.mapsyncer.util.HashUtils;
import com.mapsyncer.util.PropertiesCacheIO.TimestampHashEntry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reuses ZIP validation and hashes until the underlying file changes. */
final class SyncRegionFiles {
    private static final int MAX_MEMOIZED_FILES = 50_000;

    private record Version(long size, FileTime modified, Object fileKey) {
        static Version read(Path path) throws IOException {
            var attributes = Files.readAttributes(path, BasicFileAttributes.class);
            return new Version(attributes.size(), attributes.lastModifiedTime(), attributes.fileKey());
        }
    }

    private record Inspected(Version version, TimestampHashEntry metadata) {}

    private static final Map<Path, Inspected> inspected = Collections.synchronizedMap(new LinkedHashMap<>(128, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Path, Inspected> eldest) {
            return size() > MAX_MEMOIZED_FILES;
        }
    });

    private SyncRegionFiles() {}

    static TimestampHashEntry inspect(Path path) throws IOException {
        Version version = Version.read(path);
        Inspected existing = inspected.get(path);
        if (existing != null && existing.version().equals(version)) {
            return existing.metadata();
        }
        byte[] data = version.size() > ChunkMapData.MAX_REGION_BYTES ? null : readZip(path);
        if (!version.equals(Version.read(path))) {
            throw new IOException("Region changed while being read: " + path);
        }
        TimestampHashEntry metadata = data == null ? null
                : new TimestampHashEntry(version.modified().toMillis() / 1000, HashUtils.computeHash(data));
        inspected.put(path, new Inspected(version, metadata));
        return metadata;
    }

    static byte[] readZip(Path path) throws IOException {
        try (var stream = Files.newInputStream(path)) {
            byte[] data = stream.readNBytes(ChunkMapData.MAX_REGION_BYTES + 1);
            return data.length <= ChunkMapData.MAX_REGION_BYTES && HashUtils.isValidRegionZip(data) ? data : null;
        }
    }

    static void clear() {
        inspected.clear();
    }
}
