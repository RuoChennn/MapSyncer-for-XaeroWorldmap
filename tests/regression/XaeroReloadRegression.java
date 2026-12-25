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
        if (XaeroReflectionHelper.needsDeferredReload(null)) throw new AssertionError("missing leaf");
        int queued = 0;
        for (int i = 0; i < 11078; i++) {
            Leaf leaf = new Leaf();
            byte state = (byte) (i % 2 == 0 ? 0 : 4);
            leaf.loadState = state;
            if (XaeroReflectionHelper.needsDeferredReload(leaf)) queued++;
            if (!leaf.shouldCache || !leaf.terrain || leaf.loadState != state)
                throw new AssertionError("dormant leaf not marked for native reload");
        }
        if (queued != 0) throw new AssertionError("queued " + queued + " dormant leaves");
        for (byte state : new byte[]{1, 2, 3}) {
            Leaf leaf = new Leaf();
            leaf.loadState = state;
            if (XaeroReflectionHelper.needsDeferredReload(leaf) != (state == 2)
                    || leaf.loadState != state || leaf.shouldCache || leaf.terrain)
                throw new AssertionError("active leaf state " + state);
        }
        System.out.println("XaeroReloadRegression passed");
    }
}
