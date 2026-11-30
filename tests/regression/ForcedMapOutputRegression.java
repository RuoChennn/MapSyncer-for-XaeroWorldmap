package com.mapsyncer.server;

import com.mapsyncer.mca.RegionConverterStandalone.ConvertedRegion;
import com.sun.nio.file.ExtendedOpenOption;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class ForcedMapOutputRegression {
    public static void main(String[] args) throws Exception {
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
        if (File.separatorChar == '\\') {
            occupiedRegionZip(root.resolve("windows-region"));
        }
    }

    private static void occupiedRegionZip(Path output) throws Exception {
        Path zip = XaeroWriter.writeRegionFile(output, new ConvertedRegion(0, 0, new byte[] {1})).path();
        byte[] original = Files.readAllBytes(zip);
        var replacement = new ConvertedRegion(0, 0, new byte[] {2});
        try (var handle = FileChannel.open(zip, StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_DELETE)) {
            try {
                XaeroWriter.writeRegionFile(output, replacement);
                throw new AssertionError("A persistently occupied ZIP must fail publication");
            } catch (AccessDeniedException expected) {
                check(Arrays.equals(Files.readAllBytes(zip), original), "occupied ZIP must remain intact");
            }
        }
        try (var files = Files.list(output)) {
            check(files.toList().equals(java.util.List.of(zip)), "failed publish must remove its temporary ZIP");
        }

        var result = new FutureTask<>(() -> XaeroWriter.writeRegionFile(output, replacement));
        var writer = new Thread(result, "test-region-replace");
        try (var handle = FileChannel.open(zip, StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_DELETE)) {
            writer.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!result.isDone() && writer.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < deadline) {
                Thread.sleep(1);
            }
            check(writer.getState() == Thread.State.TIMED_WAITING, "denied replacement should wait briefly to retry");
            Thread.sleep(1_600);
            check(!result.isDone(), "keep retrying through the observed Xaero world-load sharing window");
            check(Arrays.equals(Files.readAllBytes(zip), original), "old ZIP is readable until replacement");
        }
        check(result.get(5, TimeUnit.SECONDS).path().equals(zip), "publish after the reader closes");
        check(!Arrays.equals(Files.readAllBytes(zip), original), "replacement ZIP is published");
        System.out.println("Windows occupied region ZIP regression passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
