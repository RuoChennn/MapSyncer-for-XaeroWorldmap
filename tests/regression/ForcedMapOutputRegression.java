package com.mapsyncer.server;

import com.mapsyncer.mca.RegionConverterStandalone.ConvertedRegion;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class ForcedMapOutputRegression {
    public static void main(String[] args) throws IOException {
        Path root = Path.of(args[0]);
        Path active = root.resolve("null/cm$converted");
        Path unrelated = root.resolve("null/mw$other");
        Path old = XaeroWriter.writeRegionFile(active, new ConvertedRegion(0, 0, new byte[] {1})).path();
        Path stale = XaeroWriter.writeRegionFile(active, new ConvertedRegion(1, 0, new byte[] {1})).path();
        Path other = XaeroWriter.writeRegionFile(unrelated, new ConvertedRegion(0, 0, new byte[] {1})).path();
        byte[] originalBytes = Files.readAllBytes(old);
        Path blocked = active.resolve("caves");
        Files.writeString(blocked, "blocks creating cave output");

        try (var staged = new ForcedMapOutput(root)) {
            XaeroWriter.writeRegionFile(staged.output(), new ConvertedRegion(0, 0, new byte[] {2}));
            XaeroWriter.writeRegionFile(staged.output().resolve("caves/3"), new ConvertedRegion(0, 0, new byte[] {3}));
            try {
                staged.publish(active, "null", false);
                throw new AssertionError("Forced publish should fail when the cave directory is blocked");
            } catch (IOException expected) {
                check(Arrays.equals(Files.readAllBytes(old), originalBytes), "previous region must be preserved");
                check(Files.exists(stale), "stale regions are kept on failure");
            }
        }

        Files.delete(blocked);
        try (var staged = new ForcedMapOutput(root)) {
            var newZip = XaeroWriter.writeRegionFile(staged.output(), new ConvertedRegion(0, 0, new byte[] {2}));
            var index = staged.publish(active, "null", false);
            check(index.get("null/0_0").hash().equals(newZip.crc32Hash()), "successful replacement index");
            check(!Arrays.equals(Files.readAllBytes(old), originalBytes), "new region has been published");
            check(!Files.exists(stale), "obsolete regions are cleared only after publication");
            check(Files.exists(other), "other Xaero maps survive publication");
        }
        System.out.println("Forced map publication regression passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
