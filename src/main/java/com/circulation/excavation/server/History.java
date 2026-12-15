package com.circulation.excavation.server;

import com.circulation.excavation.SupernovaExcavation;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameType;
import net.minecraft.world.World;

import java.util.Arrays;

final class History {
    private static final int PAGE_SHIFT = 6;
    private static final int PAGE_SIZE = 1 << PAGE_SHIFT;
    private static final int MASK = PAGE_SIZE - 1;
    final World world;
    final GameType mode;
    int skipped;
    int minY = Integer.MAX_VALUE;
    int maxY = Integer.MIN_VALUE;
    long expires;
    long confirmUntil = -1;
    private Page[] pages = new Page[1];
    private int size;
    private Int2ObjectOpenHashMap<IBlockState> upperHalves;
    private ItemStack last = ItemStack.EMPTY;
    private IBlockState lastPicked;

    History(EntityPlayerMP player) {
        world = player.world;
        mode = player.interactionManager.getGameType();
    }

    boolean valid(EntityPlayerMP player, long tick) {
        return world == player.world && player.isEntityAlive() && mode == player.interactionManager.getGameType()
            && tick < expires;
    }

    ItemStack pick(EntityPlayerMP player, BlockPos pos, IBlockState state) {
        if (player.isCreative() || state.getBlock().hasTileEntity(state)) return ItemStack.EMPTY;
        if (state == lastPicked) return last;
        try {
            RayTraceResult hit = new RayTraceResult(new Vec3d(pos).add(0.5, 0.5, 0.5), EnumFacing.UP, pos);
            ItemStack stack = state.getBlock().getPickBlock(state, hit, world, pos, player);
            if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
            lastPicked = Drops.standardLoot(state) && !stack.hasTagCompound() ? state : null;
            if (!last.isEmpty() && Drops.same(last, stack)) return last;
            if (lastPicked != null && stack.getCount() == 1) last = stack;
            else {
                last = stack.copy();
                last.setCount(1);
            }
            return last;
        } catch (RuntimeException e) {
            SupernovaExcavation.LOGGER.warn("Cannot obtain undo material at {}", pos, e);
            return ItemStack.EMPTY;
        }
    }

    int size() {
        return size;
    }

    BlockPos position(int index) {
        return BlockPos.fromLong(pages[index >>> PAGE_SHIFT].positions[index & MASK]);
    }

    IBlockState state(int index) {
        Page page = pages[index >>> PAGE_SHIFT];
        return page.states == null ? page.state : page.states[index & MASK];
    }

    ItemStack material(int index) {
        Page page = pages[index >>> PAGE_SHIFT];
        return page.materials == null ? page.material : page.materials[index & MASK];
    }

    int experience(int index) {
        int[] values = pages[index >>> PAGE_SHIFT].experience;
        return values == null ? 0 : values[index & MASK];
    }

    IBlockState upperHalf(int index) {
        return upperHalves == null ? null : upperHalves.get(index);
    }

    void record(BlockPos pos, IBlockState state, IBlockState upper, ItemStack material, int xp) {
        if (state.getBlock().hasTileEntity(state) || (!mode.isCreative() && material.isEmpty())) {
            skipped++;
            return;
        }
        minY = Math.min(minY, pos.getY());
        maxY = Math.max(maxY, pos.getY());
        if (upper != null) {
            if (upperHalves == null) upperHalves = new Int2ObjectOpenHashMap<>();
            upperHalves.put(size, upper);
        }
        int index = size >>> PAGE_SHIFT;
        int offset = size & MASK;
        if (offset == 0) {
            if (index == pages.length) pages = Arrays.copyOf(pages, index << 1);
            pages[index] = new Page(state, material);
        }
        pages[index].add(offset, pos, state, material, xp);
        size++;
    }

    private static final class Page {
        final long[] positions = new long[PAGE_SIZE];
        final IBlockState state;
        final ItemStack material;
        IBlockState[] states;
        ItemStack[] materials;
        int[] experience;

        Page(IBlockState state, ItemStack material) {
            this.state = state;
            this.material = material;
        }

        void add(int index, BlockPos pos, IBlockState block, ItemStack item, int xp) {
            positions[index] = pos.toLong();
            if (states == null && block != state) {
                states = new IBlockState[PAGE_SIZE];
                Arrays.fill(states, 0, index, state);
            }
            if (materials == null && item != material) {
                materials = new ItemStack[PAGE_SIZE];
                Arrays.fill(materials, 0, index, material);
            }
            if (states != null) states[index] = block;
            if (materials != null) materials[index] = item;
            if (xp != 0) {
                if (experience == null) experience = new int[PAGE_SIZE];
                experience[index] = xp;
            }
        }
    }
}
