package com.circulation.excavation.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public final class WorldAccess {
    public final Level world;
    private LevelChunk recent;

    public WorldAccess(Level world) {
        this.world = world;
    }

    public static boolean fluid(BlockState state) {
        return state.getBlock() instanceof LiquidBlock || !state.getFluidState().isEmpty() && state.getFluidState().createLegacyBlock().is(state.getBlock());
    }

    public void reset() {
        recent = null;
    }

    @Nullable
    public LevelChunk chunk(BlockPos pos) {
        if (!world.isInWorldBounds(pos)) return null;
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        if (recent != null && recent.getPos().x == x && recent.getPos().z == z) return recent;
        return recent = world.getChunkSource().getChunkNow(x, z);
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

    public boolean air(BlockPos pos, BlockState state) {
        return state.isAir();
    }
}
