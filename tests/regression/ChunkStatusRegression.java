import com.mapsyncer.mca.ChunkDataParser;
import com.mapsyncer.nbt.Tag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Chunk status regression: 26.4 stores the generation status under "status" instead of "Status". */
public final class ChunkStatusRegression {
    private static final int OVERWORLD_HEIGHT = 384;
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static Tag.Compound chunk(String statusKey, String status) {
        Map<String, Tag> children = new LinkedHashMap<>();
        children.put(statusKey, new Tag.StringTag(statusKey, status));
        children.put("yPos", new Tag.Int("yPos", -4));
        children.put("sections", new Tag.ListTag("sections", Tag.TAG_COMPOUND, new ArrayList<>()));
        return new Tag.Compound("", children);
    }

    public static void main(String[] args) {
        check(ChunkDataParser.parseChunk(0, 0, chunk("Status", "minecraft:full"), OVERWORLD_HEIGHT) != null,
                "1.18 to 26.3 chunk with Status=minecraft:full must be parsed");
        check(ChunkDataParser.parseChunk(0, 0, chunk("status", "minecraft:full"), OVERWORLD_HEIGHT) != null,
                "26.4 chunk with status=minecraft:full must be parsed");
        check(ChunkDataParser.parseChunk(0, 0, chunk("status", "minecraft:noise"), OVERWORLD_HEIGHT) == null,
                "26.4 chunk with status=minecraft:noise has no terrain yet and must be skipped");
        System.out.println("ChunkStatusRegression: " + checks + " assertions passed");
    }
}
