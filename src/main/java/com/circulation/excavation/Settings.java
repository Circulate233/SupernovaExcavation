package com.circulation.excavation;

import com.circulation.excavation.selection.Shape;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;
import java.util.Locale;

public final class Settings {
    private static final ForgeConfigSpec.Builder SERVER = new ForgeConfigSpec.Builder();
    private static final ForgeConfigSpec.Builder CLIENT = new ForgeConfigSpec.Builder();
    private static final ForgeConfigSpec.IntValue MAX = number("maxBlocksPerChain", 256, 0, 65536);
    private static final ForgeConfigSpec.IntValue RADIUS = number("searchRadius", 1, 1, 4);
    private static final ForgeConfigSpec.IntValue BLAST = number("blastRadius", 10, 0, Shape.MAX_BLAST_RADIUS);
    private static final ForgeConfigSpec.IntValue SMALL = number("smallTunnelLength", 9, 0, 256);
    private static final ForgeConfigSpec.IntValue LARGE = number("largeTunnelLength", 9, 0, 256);
    private static final ForgeConfigSpec.IntValue BUDGET = number("tickBudgetMillis", 10, 1, Integer.MAX_VALUE);
    private static final ForgeConfigSpec.IntValue EXHAUSTION = number("exhaustionPerBlockThousandths", 5, 0, 40000);
    private static final ForgeConfigSpec.BooleanValue SPAWN = SERVER.translation(key("spawnDropsAtPlayer")).define("spawnDropsAtPlayer", false);
    private static final ForgeConfigSpec.BooleanValue SINGLE = SERVER.translation(key("singleCropHarvest")).define("singleCropHarvest", true);
    private static final ForgeConfigSpec.BooleanValue PRESERVE = SERVER.translation(key("preserveLastDurability")).define("preserveLastDurability", true);
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> MERGE = list("mergedBlockGroups");
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> TAGS = list("mergedTagGroups");
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLOCKED = list("blockBlacklist");
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> EXCLUDED = list("tagBlacklist");
    public static final ForgeConfigSpec SERVER_SPEC = SERVER.build();
    public static final ForgeConfigSpec.EnumValue<Shape> SHAPE = CLIENT.defineEnum("excavationShape", Shape.SHAPELESS);
    public static final ForgeConfigSpec.IntValue PREVIEW = CLIENT.defineInRange("previewLimit", 256, 0, 65536);
    public static final ForgeConfigSpec.IntValue X = CLIENT.defineInRange("hintOffsetX", 0, -16384, 16384);
    public static final ForgeConfigSpec.IntValue Y = CLIENT.defineInRange("hintOffsetY", 0, -16384, 16384);
    public static final ForgeConfigSpec.IntValue Z = CLIENT.defineInRange("hintOffsetZ", 0, -16384, 16384);
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> BLOCKS = CLIENT.defineListAllowEmpty(List.of("blockBlacklist"), List::of, v -> v instanceof String);
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> TAG_BLACKLIST = CLIENT.defineListAllowEmpty(List.of("tagBlacklist"), List::of, v -> v instanceof String);
    public static final ForgeConfigSpec CLIENT_SPEC = CLIENT.build();

    private Settings() {}

    private static String key(String name) {
        return "nove_excavation.config.server." + name;
    }

    private static ForgeConfigSpec.IntValue number(String name, int value, int min, int max) {
        return SERVER.translation(key(name)).defineInRange(name, value, min, max);
    }

    private static ForgeConfigSpec.ConfigValue<List<? extends String>> list(String name) {
        return SERVER.translation(key(name)).defineListAllowEmpty(List.of(name), List::of, value -> value instanceof String);
    }

    public enum Match {
        LOOSE, PARTIAL, STRICT;
        public final String translation = "nove_excavation.match." + name().toLowerCase(Locale.ROOT);
    }

    public static final class Server {
        public final int exhaustionThousandths = EXHAUSTION.get();
        public final boolean singleCropHarvest = SINGLE.get();
        public final boolean spawnDrops = SPAWN.get();
        public final int maxBlocks = MAX.get();
        public final int distance = RADIUS.get();
        public final int blastRadius = BLAST.get();
        public final int smallTunnelLength = SMALL.get();
        public final int largeTunnelLength = LARGE.get();
        public final int tickBudgetMillis = BUDGET.get();
        public final boolean preserveLastDurability = PRESERVE.get();
        public final String[] mergedBlocks = MERGE.get().toArray(String[]::new);
        public final String[] mergedTags = TAGS.get().toArray(String[]::new);
        public final String[] blockBlacklist = BLOCKED.get().toArray(String[]::new);
        public final String[] tagBlacklist = EXCLUDED.get().toArray(String[]::new);
    }
}
