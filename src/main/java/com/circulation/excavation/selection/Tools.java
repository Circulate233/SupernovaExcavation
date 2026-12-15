package com.circulation.excavation.selection;

import com.circulation.excavation.Settings;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;

public final class Tools {
    private Tools() {
    }

    public static boolean available(EntityPlayer player, Settings.Server config) {
        if (player.isSpectator() || !player.isEntityAlive()) return false;
        return player.isCreative() || hasResources(player, player.getHeldItemMainhand(), config);
    }

    public static boolean hasResources(EntityPlayer player, ItemStack stack, Settings.Server config) {
        if (config.exhaustionThousandths > 0 && player.getFoodStats().getFoodLevel() <= 0) return false;
        return !config.preserveLastDurability || !stack.isItemStackDamageable()
            || stack.getMaxDamage() - stack.getItemDamage() > 1;
    }

    private static Mining classify(EntityPlayer player, IBlockState state) {
        ItemStack stack = player.getHeldItemMainhand();
        Block block = state.getBlock();
        String tool = block.getHarvestTool(state);
        int level = stack.isEmpty() || tool == null ? -1 : stack.getItem().getHarvestLevel(stack, tool, player, state);
        if (level >= 0) return level >= block.getHarvestLevel(state) ? Mining.TOOL : Mining.DENIED;
        if (stack.isEmpty() || !stack.isItemStackDamageable())
            return state.getMaterial().isToolNotRequired() ? Mining.HAND : Mining.DENIED;
        return tool == null ? Mining.TOOL : Mining.DENIED;
    }

    private static boolean harvestable(EntityPlayer player, BlockPos pos, IBlockState state) {
        return state.getBlockHardness(player.world, pos) >= 0 && state.getBlock().canHarvestBlock(player.world, pos, player);
    }

    public enum Mining {DENIED, HAND, TOOL}

    public static final class Cache {
        private IBlockState last;
        private Mining result;
        private boolean positional;
        private Reference2ObjectOpenHashMap<IBlockState, Mining> states;

        public Mining check(EntityPlayer player, BlockPos pos, IBlockState state) {
            if (player.isCreative()) return Mining.TOOL;
            if (last != state) {
                if (last != null && states == null) {
                    states = new Reference2ObjectOpenHashMap<>(4);
                    states.put(last, result);
                }
                last = state;
                Block block = state.getBlock();
                positional = block.hasTileEntity(state) || !block.getClass().getName().startsWith("net.minecraft.block.");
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
