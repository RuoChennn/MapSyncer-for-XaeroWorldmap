package com.mapsyncer.client;

import com.mapsyncer.platform.XaeroReflectionHelper;

import java.util.Queue;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Retain coordinates only, never an evicted Xaero leaf. */
public record PendingRegionLoad(int regionX, int regionZ, int caveLayer, String dimension, String folder,
                                int retriesLeft) {
    public PendingRegionLoad(int regionX, int regionZ, int caveLayer, String dimension, String folder) {
        // Bound the drain phase if Xaero never finishes loading a damaged region.
        this(regionX, regionZ, caveLayer, dimension, folder, 40);
    }

    /** Complete with a null leaf when no reload is needed. */
    public static void drain(Queue<PendingRegionLoad> queue, boolean unlimited,
                             Function<PendingRegionLoad, Object> lookup,
                             BiConsumer<PendingRegionLoad, Object> complete) {
        // Even in unlimited mode, appended retries must wait until the next tick.
        int budget = unlimited ? queue.size() : 1;
        while (budget-- > 0) {
            PendingRegionLoad item = queue.poll();
            if (item == null) break;
            Object leaf = lookup.apply(item);
            var action = XaeroReflectionHelper.deferredReloadAction(leaf);
            if (action == XaeroReflectionHelper.ReloadAction.RETRY && item.retriesLeft > 0) {
                queue.add(new PendingRegionLoad(item.regionX, item.regionZ, item.caveLayer,
                        item.dimension, item.folder, item.retriesLeft - 1));
            } else {
                complete.accept(item, action == XaeroReflectionHelper.ReloadAction.RELOAD ? leaf : null);
            }
        }
    }
}
