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

/** The Xaero folders used for both the request metadata and its response. */
record ClientMapTargets(Path root, Map<String, String> folders) {
    private static final Pattern REGION = Pattern.compile("(?:caves/-?\\d+/)?-?\\d+_-?\\d+\\.zip");

    ClientMapTargets {
        root = root.toAbsolutePath().normalize();
        folders = Map.copyOf(folders);
    }

    static ClientMapTargets capture(Path root) throws IOException {
        Map<String, String> folders = new HashMap<>(XaeroReflectionHelper.getSelectedMultiworlds());
        folders.keySet().removeIf(dimension -> !DimensionPathMapping.isSafeXaeroFolder(dimension));
        if (Files.isDirectory(root)) {
            try (var dims = Files.newDirectoryStream(root, Files::isDirectory)) {
                for (Path dim : dims) {
                    String name = dim.getFileName().toString();
                    if (DimensionPathMapping.isSafeXaeroFolder(name) && !folders.containsKey(name)) {
                        Path fallback = XaeroMapDataHandler.findExistingMwDir(dim);
                        if (fallback != null) {
                            folders.put(name, fallback.getFileName().toString());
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
        if (relative.getNameCount() < 2) {
            return false;
        }
        String folder = folders.get(relative.getName(0).toString());
        if (folder == null) {
            return false;
        }
        int firstRegionComponent = 1;
        if (!folder.isEmpty()) {
            if (relative.getNameCount() < 3 || !folder.equals(relative.getName(1).toString())) {
                return false;
            }
            firstRegionComponent++;
        }
        return REGION.matcher(relative.subpath(firstRegionComponent, relative.getNameCount())
                .toString().replace('\\', '/')).matches();
    }

    static String cacheKey(String folder, String protocolKey) {
        return "@" + Base64.getUrlEncoder().withoutPadding().encodeToString(folder.getBytes(StandardCharsets.UTF_8))
                + "/" + protocolKey;
    }

    static boolean stillSelected(String dimension, String folder) {
        String current = XaeroReflectionHelper.getSelectedMultiworld(dimension);
        return current == null || folder == null || current.equals(folder);
    }
}
