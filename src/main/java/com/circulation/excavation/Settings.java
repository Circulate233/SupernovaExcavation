package com.circulation.excavation;

import com.circulation.excavation.selection.Shape;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;
import java.util.Locale;

public final class Settings {
    private static final ModConfigSpec.Builder SERVER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.Builder CLIENT = new ModConfigSpec.Builder();
    private static final ModConfigSpec.IntValue MAX = number("maxBlocksPerChain", 256, 0, 65536);
    private static final ModConfigSpec.IntValue RADIUS = number("searchRadius", 1, 1, 4);
    private static final ModConfigSpec.IntValue BLAST = number("blastRadius", 10, 0, Shape.MAX_BLAST_RADIUS);
    private static final ModConfigSpec.IntValue SMALL = number("smallTunnelLength", 9, 0, 256);
    private static final ModConfigSpec.IntValue LARGE = number("largeTunnelLength", 9, 0, 256);
    private static final ModConfigSpec.IntValue BUDGET = number("tickBudgetMillis", 10, 1, Integer.MAX_VALUE);
    private static final ModConfigSpec.IntValue EXHAUSTION = number("exhaustionPerBlockThousandths", 5, 0, 40000);
    private static final ModConfigSpec.BooleanValue SPAWN = SERVER.translation(key("spawnDropsAtPlayer")).define("spawnDropsAtPlayer", false);
    private static final ModConfigSpec.BooleanValue SINGLE = SERVER.translation(key("singleCropHarvest")).define("singleCropHarvest", true);
    private static final ModConfigSpec.BooleanValue PRESERVE = SERVER.translation(key("preserveLastDurability")).define("preserveLastDurability", true);
    private static final ModConfigSpec.ConfigValue<List<? extends String>> MERGE = SERVER.translation(key("mergedBlockGroups"))
        .defineListAllowEmpty("mergedBlockGroups", List.of("minecraft:redstone_ore", "minecraft:deepslate_redstone_ore"),
            () -> "", value -> value instanceof String);
    private static final ModConfigSpec.ConfigValue<List<? extends String>> TAGS = list("mergedTagGroups");
    private static final ModConfigSpec.ConfigValue<List<? extends String>> BLOCKED = list("blockBlacklist");
    private static final ModConfigSpec.ConfigValue<List<? extends String>> EXCLUDED = list("tagBlacklist");
    public static final ModConfigSpec SERVER_SPEC = SERVER.build();
    public static final ModConfigSpec.EnumValue<Shape> SHAPE = CLIENT.defineEnum("excavationShape", Shape.SHAPELESS);
    public static final ModConfigSpec.IntValue PREVIEW = CLIENT.defineInRange("previewLimit", 256, 0, 65536);
    public static final ModConfigSpec.IntValue X = CLIENT.defineInRange("hintOffsetX", 0, -16384, 16384);
    public static final ModConfigSpec.IntValue Y = CLIENT.defineInRange("hintOffsetY", 0, -16384, 16384);
    public static final ModConfigSpec.IntValue Z = CLIENT.defineInRange("hintOffsetZ", 0, -16384, 16384);
    public static final ModConfigSpec.ConfigValue<List<? extends String>> BLOCKS = CLIENT.defineListAllowEmpty(List.of("blockBlacklist"), List::of, () -> "", v -> v instanceof String s && s.length() <= 512);
    public static final ModConfigSpec.ConfigValue<List<? extends String>> TAG_BLACKLIST = CLIENT.defineListAllowEmpty(List.of("tagBlacklist"), List::of, () -> "", v -> v instanceof String s && s.length() <= 512);
    public static final ModConfigSpec CLIENT_SPEC = CLIENT.build();

    private Settings() {}

    private static String key(String name) {
        return "nove_excavation.config.server." + name;
    }

    private static ModConfigSpec.IntValue number(String name, int value, int min, int max) {
        return SERVER.translation(key(name)).defineInRange(name, value, min, max);
    }

    private static ModConfigSpec.ConfigValue<List<? extends String>> list(String name) {
        return SERVER.translation(key(name)).defineListAllowEmpty(List.of(name), List::of, () -> "", value -> value instanceof String);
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
