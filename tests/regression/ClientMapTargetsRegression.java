package com.mapsyncer.client;

import com.mapsyncer.network.payload.ChunkMapData;
import com.mapsyncer.util.HashUtils;
import com.mapsyncer.server.RegionSyncPolicy;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ClientMapTargetsRegression {
    private static final int SERVER_WORLD_ID = 123;

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(root.resolve("DIM1/mw$end"));
        Files.createDirectories(root.resolve("DIM1/caves"));
        Files.createDirectories(root.resolve("DIM-1/mw$nether"));
        Files.createDirectories(root.resolve("DIM-1/caves/3"));
        Files.createDirectories(root.resolve("null/mw$other"));
        Files.createDirectories(root.resolve("example$moon/caves"));
        byte[] data = regionZip();

        try {
            // Replicate a ZIP and scoped timestamp left at the dimension root by older clients.
            var misplaced = new ChunkMapData(9, 9, "DIM1", data);
            write(root, misplaced, true, "", "DIM1/9_9.zip");
            write(root, new ChunkMapData(8, 8, "null", data), false, "mw$other", "null/mw$other/8_8.zip");
            Map<String, String> selections = Map.of("DIM1", "", "DIM-1", "", "null", "cm$converted", "example$moon", "");
            var targets = ClientMapTargets.capture(root, selections);
            write(root, new ChunkMapData(-4, -3, "DIM1", data), false,
                    targets.folder("DIM1", SERVER_WORLD_ID), "DIM1/mw$end/-4_-3.zip");
            write(root, new ChunkMapData(0, 0, "DIM-1", data, 0, 3), false,
                    targets.folder("DIM-1", SERVER_WORLD_ID), "DIM-1/mw$nether/caves/3/0_0.zip");
            write(root, new ChunkMapData(0, 0, "DIM-1", data, 0, 5), false,
                    targets.folder("DIM-1", SERVER_WORLD_ID), "DIM-1/mw$nether/caves/5/0_0.zip");
            write(root, new ChunkMapData(-1, -1, "null", data), false,
                    targets.folder("null", SERVER_WORLD_ID), "null/cm$converted/-1_-1.zip");
            write(root, new ChunkMapData(0, 0, "example$moon", data), false,
                    targets.folder("example$moon", SERVER_WORLD_ID), "example$moon/mw$123/0_0.zip");

            ClientTimestampCache.getInstance(root).save();
            ClientTimestampCache.resetInstance();
            var next = scan(ClientMapTargets.capture(root, selections));
            check(next.isSuccess() && next.meta().keySet().equals(Set.of(
                    "DIM1/-4_-3", "DIM-1/caves/3/0_0", "DIM-1/caves/5/0_0", "null/-1_-1", "example$moon/0_0")),
                    "repeat scan reports exactly the synced ZIPs in the resolved folders: " + next.meta().keySet());
            String hash = HashUtils.computeFileHash(root.resolve("DIM1/mw$end/-4_-3.zip"));
            check(next.meta().values().stream().allMatch(meta -> hash.equals(meta.hash())),
                    "repeat scan uses the hash stored by the write queue");

            var nativeView = scan(new ClientMapTargets(root, Map.of("DIM1", "")));
            check(nativeView.isSuccess() && nativeView.meta().keySet().equals(Set.of("DIM1/9_9")),
                    "native view still scans dimension-root surface ZIPs");

            check(!ClientMapTargets.readyForAutoSync("DIM1", Map.of()), "missing current dimension must wait");
            check(!ClientMapTargets.readyForAutoSync("DIM1", selections), "empty current selection must wait");
            check(ClientMapTargets.readyForAutoSync("null", selections), "other dimensions may be unloaded");
            var inFlight = ClientMapTargets.capture(root, selections);
            Path later = Files.createDirectories(root.resolve("DIM1/mw$later"));
            Files.setLastModifiedTime(later, FileTime.fromMillis(System.currentTimeMillis() + 60_000));
            var selected = Map.of("DIM1", "mw$end");
            check(ClientMapTargets.readyForAutoSync("DIM1", selected), "current map is now ready");
            var joined = ClientMapTargets.capture(root, selected);
            check(joined.folder("DIM1", SERVER_WORLD_ID).equals("mw$end")
                    && joined.folder("DIM-1", SERVER_WORLD_ID).equals("mw$nether"),
                    "prefer selected map over a newer folder; retain other dimension fallback");
            var nextRequest = ClientMapTargets.capture(root, selections);
            check(nextRequest.folder("DIM1", SERVER_WORLD_ID).equals("mw$later"),
                    "a new request sees the newer fallback directory");
            write(root, new ChunkMapData(3, 4, "DIM1", data), false, inFlight.folder("DIM1", SERVER_WORLD_ID),
                    "DIM1/mw$end/3_4.zip");
            check(scan(inFlight).meta().containsKey("DIM1/3_4"),
                    "an in-flight request scans and writes the captured folder even if a newer one appears");
            verifyImportedMetadata(root.resolve("reuse"));
        } finally {
            ClientSyncWriteQueue.shutdown();
            ClientHashManager.shutdown();
        }
        System.out.println("ClientMapTargetsRegression passed");
    }

    private static void write(Path root, ChunkMapData chunk, boolean integratedHost, String folder,
            String expectedPath) throws Exception {
        var result = new CompletableFuture<XaeroMapDataHandler.RegionWriteResult>();
        ClientSyncWriteQueue.submit(chunk, root, SERVER_WORLD_ID, ClientTimestampCache.getInstance(root),
                integratedHost, folder, ClientSyncSession.get().generation(), result::complete);
        var written = result.get(10, TimeUnit.SECONDS);
        check(written != null && written.outputFile().equals(root.resolve(expectedPath)),
                "expected " + expectedPath + ", got " + written);
    }

    private static MetaScanResult scan(ClientMapTargets targets) throws Exception {
        // Use the production scan while leaving the Minecraft progress overlay inactive.
        var method = ClientHashManager.class.getDeclaredMethod("computeMetaForSyncWorker",
                Path.class, boolean.class, Path.class, ClientTimestampCache.class, ClientMapTargets.class);
        method.setAccessible(true);
        Path root = targets.root();
        return (MetaScanResult) method.invoke(null, root, false, root, ClientTimestampCache.getInstance(root), targets);
    }

    private static void verifyImportedMetadata(Path parent) throws Exception {
        Path source = parent.resolve("Multiplayer_source");
        Path target = parent.resolve("Multiplayer_target");
        Path relative = Path.of("DIM-1/mw$nether/caves/3/-1_2.zip");
        String key = "DIM-1/caves/3/-1_2";
        String scoped = ClientMapTargets.cacheKey("mw$nether", key);
        String other = ClientMapTargets.cacheKey("mw$other", key);
        Files.createDirectories(source.resolve(relative).getParent());
        Files.createDirectories(target.resolve(relative).getParent());
        Files.write(source.resolve(relative), regionZip(9));
        Files.write(target.resolve(relative), regionZip());
        String serverHash = HashUtils.computeFileHash(target.resolve(relative));
        check(!serverHash.equals(HashUtils.computeFileHash(source.resolve(relative))), "different imported bytes");
        Files.delete(target.resolve(relative));
        int generation = ClientSyncSession.get().generation();
        ClientSyncWriteQueue.reuseServerMap(source, "shared", generation);
        ClientTimestampCache cache = ClientTimestampCache.getInstance(target);
        for (String entry : Set.of(scoped, key, other, "null/0_0")) cache.update(entry, 100, serverHash);
        cache.save();
        ClientSyncWriteQueue.reuseServerMap(target, "shared", generation);
        check(Files.mismatch(source.resolve(relative), target.resolve(relative)) == -1, "missing ZIP imported");
        ClientTimestampCache.resetInstance();
        cache = ClientTimestampCache.getInstance(target);
        check(cache.get(scoped) == null && cache.get(key) == null, "drop both metadata keys on disk");
        check(cache.get(other) != null && cache.get("null/0_0") != null, "preserve unrelated records");
        var result = scan(ClientMapTargets.capture(target, Map.of("DIM-1", "mw$nether")));
        check(result.isSuccess() && !result.meta().containsKey(key)
                && RegionSyncPolicy.shouldTransfer(serverHash, 100, result.meta().get(key)),
                "older import must not suppress transfer even when copied today");
    }

    private static byte[] regionZip() throws Exception {
        return regionZip(1);
    }

    private static byte[] regionZip(int firstByte) throws Exception {
        var output = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry("region"));
            zip.write(new byte[]{(byte) firstByte, 2, 3, 4});
        }
        return output.toByteArray();
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
