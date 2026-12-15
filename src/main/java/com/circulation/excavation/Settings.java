package com.circulation.excavation;

import com.circulation.excavation.selection.Shape;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigCategory;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Locale;

@Config(modid = Reference.MOD_ID, name = Reference.MOD_ID, category = "")
@Config.LangKey("nove_excavation.config")
public final class Settings {
    @Config.Comment("Shared rules for all players in worlds hosted here. Remote servers supply their own rules.")
    @Config.LangKey("nove_excavation.config.server")
    @Config.Name("Server")
    public static final Server server = new Server();
    @Config.Comment("Your preview, hint position, shape and personal exclusions.")
    @Config.LangKey("nove_excavation.config.client")
    @Config.Name("Client")
    public static final Client client = new Client();
    private static final int MAX_BLOCKS = 65536;
    private static final int MAX_DISTANCE = 4;
    private static final int MAX_TUNNEL = 256;
    private static final int MAX_EXHAUSTION = 40000;

    private Settings() {
    }

    @SubscribeEvent
    public static void configChanged(ConfigChangedEvent.OnConfigChangedEvent event) {
        if (!Reference.MOD_ID.equals(event.getModID())) return;
        ConfigManager.sync(Reference.MOD_ID, Config.Type.INSTANCE);
        applyLimits();
        SupernovaExcavation.proxy.reload();
    }

    public static void applyLimits() {
        client.previewLimit = MathHelper.clamp(client.previewLimit, 0, MAX_BLOCKS);
        server.applyLimits();
    }

    public static void migrateMatching() {
        try {
            Method getter = ConfigManager.class.getDeclaredMethod("getConfiguration", String.class, String.class);
            getter.setAccessible(true);
            MethodHandle handle = MethodHandles.lookup().unreflect(getter);
            Configuration config = (Configuration) handle.invokeExact(Reference.MOD_ID, Reference.MOD_ID);
            if (config == null || !config.hasCategory("client")) return;
            ConfigCategory category = config.getCategory("client");
            Property mode = category.get("MatchingMode");
            Property tiles = category.get("MatchTileEntities");
            if (mode == null && tiles == null) return;
            if (mode != null) client.matching = Match.parse(mode.getString());
            if (tiles != null) client.matchTiles = tiles.getBoolean(true);
            category.remove("MatchingMode");
            category.remove("MatchTileEntities");
            config.save();
        } catch (Error e) {
            throw e;
        } catch (Throwable e) {
            SupernovaExcavation.LOGGER.warn("Unable to migrate legacy matching settings", e);
        }
    }

    public enum Match {
        LOOSE, PARTIAL, STRICT;

        private static final Match[] ORDER = values();
        public final String translation = "nove_excavation.match." + name().toLowerCase(Locale.ROOT);

        public static Match parse(String value) {
            for (Match mode : ORDER) if (mode.name().equalsIgnoreCase(value)) return mode;
            return PARTIAL;
        }

        public Match next(int direction) {
            return ORDER[(ordinal() + direction + ORDER.length) % ORDER.length];
        }
    }

    public static class Client {
        @Config.Comment("Horizontal offset of the top-left hint in GUI pixels. Positive moves right, negative moves left.")
        @Config.LangKey("nove_excavation.config.client.hintOffsetX")
        @Config.Name("HintOffsetX")
        public int hintOffsetX = 0;

        @Config.Comment("Vertical offset of the top-left hint in GUI pixels. Positive moves down, negative moves up.")
        @Config.LangKey("nove_excavation.config.client.hintOffsetY")
        @Config.Name("HintOffsetY")
        public int hintOffsetY = 0;

        @Config.Comment("Depth offset of the top-left hint. Positive moves closer, negative moves farther away.")
        @Config.LangKey("nove_excavation.config.client.hintOffsetZ")
        @Config.Name("HintOffsetZ")
        public int hintOffsetZ = 0;

        @Config.Comment({
            "Stop the preview at this many blocks.",
            "A plus sign indicates the limit was reached.",
            "Set to 0 to hide outlines and counts."
        })
        @Config.LangKey("nove_excavation.config.client.previewLimit")
        @Config.Name("PreviewLimit")
        @Config.RangeInt(min = 0, max = MAX_BLOCKS)
        public int previewLimit = 256;

        @Config.Ignore
        public Match matching = Match.PARTIAL;

        @Config.Ignore
        public boolean matchTiles = true;

        @Config.Comment({
            "Remember the selected shape.",
            "While aiming at a valid block, hold a chain key, sneak and scroll to change it."
        })
        @Config.LangKey("nove_excavation.config.client.excavationShape")
        @Config.Name("ExcavationShape")
        public Shape shape = Shape.SHAPELESS;

        @Config.Comment({
            "Add exclusions for your chains only.",
            "Use a mod ID, minecraft:wool or minecraft:wool:0.",
            "Only metadata accepts *.",
            "Server exclusions still apply."
        })
        @Config.LangKey("nove_excavation.config.client.blockBlacklist")
        @Config.Name("BlockBlacklist")
        public String[] blockBlacklist = {};

        @Config.Comment({
            "Add personal exclusions to the server blacklist.",
            "Enter one case-sensitive name or pattern per line, such as oreCopper or ore*."
        })
        @Config.LangKey("nove_excavation.config.client.oreDictionaryBlacklist")
        @Config.Name("OreDictionaryBlacklist")
        public String[] oreBlacklist = {};
    }

    public static class Server {
        @Config.Comment({
            "Count the first block toward this limit.",
            "Set to 0 to disable chained mining and interaction."
        })
        @Config.LangKey("nove_excavation.config.server.maxBlocksPerChain")
        @Config.Name("MaxBlocksPerChain")
        @Config.RangeInt(min = 0, max = MAX_BLOCKS)
        public int maxBlocks = 256;

        @Config.Comment({
            "Search around each matching block. Shapeless mode favors connected blocks closest to the player.",
            "A radius of 1 checks a 3x3x3 cube, and 4 checks a 9x9x9 cube."
        })
        @Config.LangKey("nove_excavation.config.server.searchRadius")
        @Config.Name("SearchRadius")
        @Config.RangeInt(min = 1, max = MAX_DISTANCE)
        public int distance = 1;

        @Config.Comment({
            "Blast collects matching blocks in a cube, starting with those closest to the first block.",
            "Blocks do not need to be connected. Grass and tall grass use shapeless search.",
            "A radius of 10 covers 21x21x21 blocks. Set to 0 to disable this shape."
        })
        @Config.LangKey("nove_excavation.config.server.blastRadius")
        @Config.Name("BlastRadius")
        @Config.RangeInt(min = 0, max = Shape.MAX_BLAST_RADIUS)
        public int blastRadius = 10;

        @Config.Comment({
            "Maximum length of a 1x1 tunnel, including the starting block.",
            "Set to 0 to disable this shape."
        })
        @Config.LangKey("nove_excavation.config.server.smallTunnelLength")
        @Config.Name("SmallTunnelLength")
        @Config.RangeInt(min = 0, max = MAX_TUNNEL)
        public int smallTunnelLength = 9;

        @Config.Comment({
            "Maximum length of a 3x3 tunnel, including the starting layer.",
            "Set to 0 to disable this shape."
        })
        @Config.LangKey("nove_excavation.config.server.largeTunnelLength")
        @Config.Name("LargeTunnelLength")
        @Config.RangeInt(min = 0, max = MAX_TUNNEL)
        public int largeTunnelLength = 9;

        @Config.Comment({
            "All players and dimensions share this time per tick for mining, interaction and undo.",
            "A single callback or lighting update may run over budget."
        })
        @Config.LangKey("nove_excavation.config.server.tickBudgetMillis")
        @Config.Name("TickBudgetMillis")
        @Config.RangeInt(min = 1)
        public int tickBudgetMillis = 10;

        @Config.Comment({
            "Higher values make you hungry faster when chain mining.",
            "5 (default) matches vanilla mining per block. Set to 10 to double the cost.",
            "Saturation runs out before your hunger bar drops.",
            "Set to 0 to mine without hunger cost, even on an empty hunger bar."
        })
        @Config.LangKey("nove_excavation.config.server.exhaustionPerBlockThousandths")
        @Config.Name("ExhaustionPerBlockThousandths")
        @Config.RangeInt(min = 0, max = MAX_EXHAUSTION)
        public int exhaustionThousandths = 5;

        @Config.Comment("Stop the chain when the held tool has one durability point left.")
        @Config.LangKey("nove_excavation.config.server.preserveLastDurability")
        @Config.Name("PreserveLastDurability")
        public boolean preserveLastDurability = true;

        @Config.Comment({
            "Group identical drops at the player's feet.",
            "When disabled, insert drops into the inventory and pause when full.",
            "Releasing the key drops the remainder."
        })
        @Config.LangKey("nove_excavation.config.server.spawnDropsAtPlayer")
        @Config.Name("SpawnDropsAtPlayer")
        public boolean spawnDrops = false;

        @Config.Comment({
            "Right-click a mature crop without a chain key to harvest and replant it.",
            "Single crops ignore chain blacklists."
        })
        @Config.LangKey("nove_excavation.config.server.singleCropHarvest")
        @Config.Name("SingleCropHarvest")
        public boolean singleCropHarvest = true;

        @Config.Comment({
            "Each line groups all matching ore dictionary names.",
            "Matching is case-sensitive and accepts * as a wildcard.",
            "For example, ore* links different ore types."
        })
        @Config.LangKey("nove_excavation.config.server.mergedOreGroups")
        @Config.Name("MergedOreGroups")
        public String[] mergedOres = {};

        @Config.Comment({
            "One comma-separated group per line.",
            "Use a mod ID, modid:block or modid:block:meta.",
            "Omit metadata or use * for all variants.",
            "Only groups of the starting block apply."
        })
        @Config.LangKey("nove_excavation.config.server.mergedBlockGroups")
        @Config.Name("MergedBlockGroups")
        public String[] mergedBlocks = {"minecraft:redstone_ore,minecraft:lit_redstone_ore"};

        @Config.Comment({
            "Exclude blocks from all chains, including creative mode.",
            "Use a mod ID, minecraft:wool or minecraft:wool:0.",
            "Only metadata accepts *."
        })
        @Config.LangKey("nove_excavation.config.server.blockBlacklist")
        @Config.Name("BlockBlacklist")
        public String[] blockBlacklist = {};

        @Config.Comment({
            "Exclude matching ore dictionary entries for every player.",
            "Enter one case-sensitive name or pattern per line, such as oreCopper or ore*."
        })
        @Config.LangKey("nove_excavation.config.server.oreDictionaryBlacklist")
        @Config.Name("OreDictionaryBlacklist")
        public String[] oreBlacklist = {};

        public void applyLimits() {
            maxBlocks = MathHelper.clamp(maxBlocks, 0, MAX_BLOCKS);
            distance = MathHelper.clamp(distance, 1, MAX_DISTANCE);
            blastRadius = MathHelper.clamp(blastRadius, 0, Shape.MAX_BLAST_RADIUS);
            smallTunnelLength = MathHelper.clamp(smallTunnelLength, 0, MAX_TUNNEL);
            largeTunnelLength = MathHelper.clamp(largeTunnelLength, 0, MAX_TUNNEL);
            tickBudgetMillis = Math.max(1, tickBudgetMillis);
            exhaustionThousandths = MathHelper.clamp(exhaustionThousandths, 0, MAX_EXHAUSTION);
        }

        public boolean sameRules(Server other) {
            return maxBlocks == other.maxBlocks && distance == other.distance
                && blastRadius == other.blastRadius
                && smallTunnelLength == other.smallTunnelLength && largeTunnelLength == other.largeTunnelLength
                && tickBudgetMillis == other.tickBudgetMillis && exhaustionThousandths == other.exhaustionThousandths
                && preserveLastDurability == other.preserveLastDurability && spawnDrops == other.spawnDrops
                && singleCropHarvest == other.singleCropHarvest
                && Arrays.equals(mergedOres, other.mergedOres) && Arrays.equals(mergedBlocks, other.mergedBlocks)
                && Arrays.equals(blockBlacklist, other.blockBlacklist) && Arrays.equals(oreBlacklist, other.oreBlacklist);
        }

        public Server copy() {
            Server result = new Server();
            result.maxBlocks = maxBlocks;
            result.distance = distance;
            result.blastRadius = blastRadius;
            result.smallTunnelLength = smallTunnelLength;
            result.largeTunnelLength = largeTunnelLength;
            result.tickBudgetMillis = tickBudgetMillis;
            result.exhaustionThousandths = exhaustionThousandths;
            result.preserveLastDurability = preserveLastDurability;
            result.spawnDrops = spawnDrops;
            result.singleCropHarvest = singleCropHarvest;
            result.mergedOres = mergedOres.clone();
            result.mergedBlocks = mergedBlocks.clone();
            result.blockBlacklist = blockBlacklist.clone();
            result.oreBlacklist = oreBlacklist.clone();
            return result;
        }
    }
}
