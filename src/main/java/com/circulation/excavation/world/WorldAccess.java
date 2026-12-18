package com.circulation.excavation.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

public final class WorldAccess {
    public final Level world;
    private final LevelChunk[] recent = new LevelChunk[4];

    public WorldAccess(Level world) {
        this.world = world;
    }

    public static boolean fluid(BlockState state) {
        return state.getBlock() instanceof LiquidBlock || !state.getFluidState().isEmpty() && state.getFluidState().createLegacyBlock().is(state.getBlock());
    }

    public void reset() {
        Arrays.fill(recent, null);
    }

    @Nullable
    public LevelChunk chunk(BlockPos pos) {
        if (!world.isInWorldBounds(pos)) return null;
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        int slot = (x & 1) | ((z & 1) << 1);
        LevelChunk cached = recent[slot];
        if (cached != null && cached.getPos().x() == x && cached.getPos().z() == z) return cached;
        return recent[slot] = world.getChunkSource().getChunkNow(x, z);
    }

    @Nullable
    public BlockState state(BlockPos pos) {
        LevelChunk chunk = chunk(pos);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    public boolean current(BlockPos pos, LevelChunk expected, BlockState state) {
        return world.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == expected
            && expected.getBlockState(pos) == state;
    }

    public boolean neighborsLoaded(BlockPos pos) {
        int x = pos.getX(), z = pos.getZ();
        int dx = (x & 15) == 0 ? -1 : (x & 15) == 15 ? 1 : 0;
        int dz = (z & 15) == 0 ? -1 : (z & 15) == 15 ? 1 : 0;
        var source = world.getChunkSource();
        return (dx == 0 || source.getChunkNow((x + dx) >> 4, z >> 4) != null)
            && (dz == 0 || source.getChunkNow(x >> 4, (z + dz) >> 4) != null);
    }
}
