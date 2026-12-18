package com.circulation.excavation.server;

import com.circulation.excavation.SupernovaExcavation;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;

final class History {
    private static final int PAGE_SHIFT = 6;
    private static final int PAGE_SIZE = 1 << PAGE_SHIFT;
    private static final int MASK = PAGE_SIZE - 1;
    final Level world;
    final GameType mode;
    int skipped;
    int minY = Integer.MAX_VALUE;
    int maxY = Integer.MIN_VALUE;
    long expires;
    long confirmUntil = -1;
    private Page[] pages = new Page[1];
    private int size;
    private Int2ObjectOpenHashMap<BlockState> upperHalves;
    private ItemStack last = ItemStack.EMPTY;
    private BlockState lastPicked;

    History(ServerPlayer player) {
        world = player.serverLevel();
        mode = player.gameMode.getGameModeForPlayer();
    }

    boolean valid(ServerPlayer player, long tick) {
        return world == player.serverLevel() && player.isAlive() && mode == player.gameMode.getGameModeForPlayer()
            && tick < expires;
    }

    ItemStack pick(ServerPlayer player, BlockPos pos, BlockState state) {
        if (player.isCreative() || state.hasBlockEntity()) return ItemStack.EMPTY;
        if (state == lastPicked) return last;
        try {
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
            ItemStack stack = state.getCloneItemStack(hit, world, pos, player);
            if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
            lastPicked = Placement.isStatic(state) && stack.getComponentsPatch().isEmpty() ? state : null;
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
        return BlockPos.of(packedPosition(index));
    }

    long packedPosition(int index) {
        return pages[index >>> PAGE_SHIFT].positions[index & MASK];
    }

    BlockState state(int index) {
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

    BlockState upperHalf(int index) {
        return upperHalves == null ? null : upperHalves.get(index);
    }

    void record(BlockPos pos, BlockState state, BlockState upper, ItemStack material, int xp) {
        if (state.hasBlockEntity() || (!mode.isCreative() && material.isEmpty())) {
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
        final BlockState state;
        final ItemStack material;
        BlockState[] states;
        ItemStack[] materials;
        int[] experience;

        Page(BlockState state, ItemStack material) {
            this.state = state;
            this.material = material;
        }

        void add(int index, BlockPos pos, BlockState block, ItemStack item, int xp) {
            positions[index] = pos.asLong();
            if (states == null && block != state) {
                states = new BlockState[PAGE_SIZE];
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
