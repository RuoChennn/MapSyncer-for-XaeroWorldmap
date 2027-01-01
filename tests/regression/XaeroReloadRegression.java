import com.mapsyncer.client.PendingRegionLoad;
import com.mapsyncer.platform.XaeroReflectionHelper.ReloadAction;
import java.nio.file.Path;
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

    public static final class SyncProcessor extends HostSilentMapRegression.Processor {
        SyncProcessor() {
            super(Path.of("test-root"));
            dimension.nativeView = false;
            mw = "mw$default";
        }

        public Object getLeafMapRegion(int layer, int x, int z, boolean create) {
            if (create) throw new AssertionError("registration created a leaf");
            return dimension.regions.leaf;
        }
    }

    private static void checkFirstDownload() throws Exception {
        SyncProcessor processor = new SyncProcessor();
        bind("cachedMapProcessor", processor);
        bind("getLeafMapRegionMethod", SyncProcessor.class.getMethod("getLeafMapRegion",
                int.class, int.class, int.class, boolean.class));
        var regions = processor.dimension.regions;
        Path root = processor.root.resolve("maps").resolve(processor.mw);
        for (int layer : new int[]{Integer.MAX_VALUE, -2}) {
            Path dir = layer == Integer.MAX_VALUE ? root : root.resolve("caves/-2");
            Path file = dir.resolve("-3_1.zip");
            regions.layer.detection = null;
            regions.parent.dirty = false;
            XaeroReflectionHelper.queueAfterWrite(layer, -3, 1, root.resolveSibling("other").resolve("-3_1.zip"));
            if (regions.layer.detection != null) throw new AssertionError("wrong map registered");
            if (XaeroReflectionHelper.queueAfterWrite(layer, -3, 1, file))
                throw new AssertionError("first download must not request a reload");
            var entry = regions.layer.detection;
            if (entry == null || !entry.dirty || !regions.parent.dirty || entry.x != -3 || entry.z != 1
                    || !file.equals(entry.source.toPath())) throw new AssertionError("missing map index");
            entry.dirty = false;
            XaeroReflectionHelper.queueAfterWrite(layer, -3, 1, file);
            if (regions.layer.detection != entry || !entry.dirty || processor.save.loads != 0)
                throw new AssertionError("duplicate registration or eager read");
        }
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
        checkFirstDownload();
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
