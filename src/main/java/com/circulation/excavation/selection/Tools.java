package com.circulation.excavation.selection;

import com.circulation.excavation.Settings;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class Tools {
    private Tools() {
    }

    public static boolean available(Player player, Settings.Server config) {
        if (player.isSpectator() || !player.isAlive()) return false;
        return player.isCreative() || hasResources(player, player.getMainHandItem(), config);
    }

    public static boolean hasResources(Player player, ItemStack stack, Settings.Server config) {
        if (config.exhaustionThousandths > 0 && player.getFoodData().getFoodLevel() <= 0) return false;
        return !config.preserveLastDurability || !stack.isDamageableItem()
            || stack.getMaxDamage() - stack.getDamageValue() > 1;
    }

    private static Mining classify(Player player, BlockState state) {
        ItemStack stack = player.getMainHandItem();
        if (stack.isCorrectToolForDrops(state) || stack.getDestroySpeed(state) > 1F)
            return Mining.TOOL;
        if (state.requiresCorrectToolForDrops()) return Mining.DENIED;
        if (stack.isEmpty() || !stack.isDamageableItem()) return Mining.HAND;
        return state.is(BlockTags.MINEABLE_WITH_AXE) || state.is(BlockTags.MINEABLE_WITH_HOE)
            || state.is(BlockTags.MINEABLE_WITH_PICKAXE) || state.is(BlockTags.MINEABLE_WITH_SHOVEL)
            ? Mining.DENIED : Mining.TOOL;
    }

    private static boolean harvestable(Player player, BlockPos pos, BlockState state) {
        return state.getDestroySpeed(player.level(), pos) >= 0 && state.canHarvestBlock(player.level(), pos, player);
    }

    public static boolean canMine(Player player, BlockPos pos, BlockState state) {
        return player.isCreative() || classify(player, state) != Mining.DENIED && harvestable(player, pos, state);
    }

    public enum Mining {DENIED, HAND, TOOL}

    public static final class Cache {
        private BlockState last;
        private Mining result;
        private boolean positional;
        private Reference2ObjectOpenHashMap<BlockState, Mining> states;

        public Mining check(Player player, BlockPos pos, BlockState state) {
            if (player.isCreative()) return Mining.TOOL;
            if (last != state) {
                if (last != null && states == null) {
                    states = new Reference2ObjectOpenHashMap<>(4);
                    states.put(last, result);
                }
                last = state;
                Block block = state.getBlock();
                positional = state.hasBlockEntity() || !block.getClass().getName().startsWith("net.minecraft.world.level.block.");
                result = states == null ? null : states.get(state);
                if (result == null) {
                    result = classify(player, state);
                    if (result != Mining.DENIED && !positional && !harvestable(player, pos, state))
                        result = Mining.DENIED;
                    if (states != null) states.put(state, result);
                }
            }
            if (positional && result != Mining.DENIED && !harvestable(player, pos, state)) return Mining.DENIED;
            return result;
        }
    }
}
