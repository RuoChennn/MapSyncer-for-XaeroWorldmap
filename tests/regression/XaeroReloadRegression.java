import com.mapsyncer.client.PendingRegionLoad;
import com.mapsyncer.platform.XaeroReflectionHelper.ReloadAction;
import java.util.ArrayDeque;
import java.util.ArrayList;
import com.mapsyncer.platform.XaeroReflectionHelper;

/** Issue #40: an existing Xaero leaf may contain only metadata. */
public final class XaeroReloadRegression {
    public static final class Leaf {
        public byte loadState;
        public boolean shouldCache;
        boolean terrain;
        public void setHasHadTerrain() { terrain = true; }
    }

    private static void bind(String name, Object value) throws Exception {
        var field = XaeroReflectionHelper.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    public static void main(String[] args) throws Exception {
        bind("initialized", true);
        bind("loadStateField", Leaf.class.getField("loadState"));
        bind("shouldCacheField", Leaf.class.getField("shouldCache"));
        bind("setHasHadTerrainMethod", Leaf.class.getMethod("setHasHadTerrain"));
        if (XaeroReflectionHelper.deferredReloadAction(null) != ReloadAction.SKIP) throw new AssertionError("missing leaf");
        int queued = 0;
        for (int i = 0; i < 11078; i++) {
            Leaf leaf = new Leaf();
            byte state = (byte) (i % 2 == 0 ? 0 : 4);
            leaf.loadState = state;
            if (XaeroReflectionHelper.deferredReloadAction(leaf) != ReloadAction.SKIP) queued++;
            if (!leaf.shouldCache || !leaf.terrain || leaf.loadState != state)
                throw new AssertionError("dormant leaf not marked for native reload");
        }
        if (queued != 0) throw new AssertionError("queued " + queued + " dormant leaves");
        for (byte state : new byte[]{1, 2, 3}) {
            Leaf leaf = new Leaf();
            leaf.loadState = state;
            ReloadAction expected = state == 1 ? ReloadAction.RETRY
                    : state == 2 ? ReloadAction.RELOAD : ReloadAction.SKIP;
            if (XaeroReflectionHelper.deferredReloadAction(leaf) != expected
                    || leaf.loadState != state || leaf.shouldCache || leaf.terrain)
                throw new AssertionError("active leaf state " + state);
        }
        for (boolean unlimited : new boolean[]{false, true}) {
            checkRetry(unlimited);
        }
        System.out.println("XaeroReloadRegression passed");
    }

    private static void checkRetry(boolean unlimited) {
        var queue = new ArrayDeque<PendingRegionLoad>();
        var results = new ArrayList<Object>();
        var item = new PendingRegionLoad(-2, 3, 4, "example:sky", "mw$42");
        Leaf leaf = new Leaf();
        leaf.loadState = 1;
        queue.add(item);
        PendingRegionLoad.drain(queue, unlimited, p -> leaf, (p, region) -> results.add(region));
        if (queue.size() != 1 || queue.element().retriesLeft() != item.retriesLeft() - 1
                || !results.isEmpty() || leaf.loadState != 1)
            throw new AssertionError("loading leaf must wait for the next tick");

        leaf.loadState = 2;
        PendingRegionLoad.drain(queue, unlimited, p -> leaf, (p, region) -> results.add(region));
        if (!queue.isEmpty() || results.size() != 1 || results.get(0) != leaf)
            throw new AssertionError("reload exactly once after the old read finishes");

        leaf.loadState = 1;
        queue.add(item);
        PendingRegionLoad.drain(queue, unlimited, p -> leaf, (p, region) -> results.add(region));
        PendingRegionLoad.drain(queue, unlimited, p -> null, (p, region) -> results.add(region));
        if (!queue.isEmpty() || results.size() != 2 || results.get(1) != null)
            throw new AssertionError("do not recreate an evicted leaf");

        queue.add(item);
        for (int i = 0; i <= item.retriesLeft(); i++) {
            PendingRegionLoad.drain(queue, unlimited, p -> leaf, (p, region) -> results.add(region));
        }
        if (!queue.isEmpty() || results.size() != 3 || results.get(2) != null || leaf.loadState != 1)
            throw new AssertionError("stuck read must not block session cleanup");
    }
}
