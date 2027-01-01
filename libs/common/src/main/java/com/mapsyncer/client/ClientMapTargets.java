package com.mapsyncer.client;

import com.mapsyncer.platform.XaeroReflectionHelper;
import com.mapsyncer.util.DimensionPathMapping;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** The Xaero folders used for both halves of a multiplayer sync request. */
record ClientMapTargets(Path root, Map<String, String> folders) {
    private static final Pattern REGION = Pattern.compile("(?:caves/-?\\d+/)?-?\\d+_-?\\d+\\.zip");

    ClientMapTargets {
        root = root.toAbsolutePath().normalize();
        folders = Map.copyOf(folders);
    }

    static boolean readyForAutoSync(String currentDimension, Map<String, String> selections) {
        // A recent folder is not evidence of which multiworld the player has joined.
        return currentDimension != null && !selections.getOrDefault(currentDimension, "").isBlank();
    }

    static ClientMapTargets capture(Path root, Map<String, String> selections) throws IOException {
        Map<String, String> folders = new HashMap<>(selections);
        // In multiplayer an empty selection means Xaero has not loaded that dimension's map.
        folders.entrySet().removeIf(entry -> entry.getValue().isEmpty()
                || !DimensionPathMapping.isSafeXaeroFolder(entry.getKey()));
        if (Files.isDirectory(root)) {
            try (var dims = Files.newDirectoryStream(root, Files::isDirectory)) {
                for (Path dim : dims) {
                    String name = dim.getFileName().toString();
                    if (DimensionPathMapping.isSafeXaeroFolder(name) && !folders.containsKey(name)) {
                        String fallback = XaeroMapDataHandler.findExistingMultiworldFolder(dim);
                        if (fallback != null) {
                            folders.put(name, fallback);
                        }
                    }
                }
            }
        }
        return new ClientMapTargets(root, folders);
    }

    String folder(String dimension, int worldId) {
        return folders.getOrDefault(dimension, "mw$" + worldId);
    }

    boolean includes(Path file) {
        Path relative = root.relativize(file);
        String folder = regionFolder(relative);
        if (folder == null || !folder.equals(folders.get(relative.getName(0).toString()))) {
            return false;
        }
        int firstRegionComponent = folder.isEmpty() ? 1 : 2;
        return REGION.matcher(relative.subpath(firstRegionComponent, relative.getNameCount())
                .toString().replace('\\', '/')).matches();
    }

    private static String regionFolder(Path relative) {
        // A surface ZIP has one component after the folder, a cave ZIP has caves/<layer>/<file>.
        return switch (relative.getNameCount()) {
            case 2, 4 -> "";
            case 3, 5 -> relative.getName(1).toString();
            default -> null;
        };
    }

    static String cacheKey(Path root, Path regionFile, String protocolKey) {
        return cacheKey(regionFolder(root.relativize(regionFile)), protocolKey);
    }

    static String cacheKey(String folder, String protocolKey) {
        return "@" + Base64.getUrlEncoder().withoutPadding().encodeToString(folder.getBytes(StandardCharsets.UTF_8))
                + "/" + protocolKey;
    }

    static boolean stillSelected(String dimension, String folder) {
        String current = XaeroReflectionHelper.getSelectedMultiworld(dimension);
        return current == null || current.isEmpty() || folder == null || current.equals(folder);
    }
}
