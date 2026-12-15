package com.circulation.excavation.world;

import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.fluids.IFluidBlock;
import org.jetbrains.annotations.Nullable;

public final class WorldAccess {
    public final World world;
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private Chunk recent;

    public WorldAccess(World world) {
        this.world = world;
    }

    @Nullable
    public static Chunk loaded(World world, int x, int z) {
        IChunkProvider provider = world.getChunkProvider();
        return provider.getClass() == ChunkProviderServer.class
            ? ((ChunkProviderServer) provider).loadedChunks.get(ChunkPos.asLong(x, z))
            : provider.getLoadedChunk(x, z);
    }

    public static boolean fluid(IBlockState state) {
        return state.getMaterial().isLiquid() || state.getBlock() instanceof BlockLiquid
            || state.getBlock() instanceof IFluidBlock;
    }

    public void reset() {
        recent = null;
    }

    @Nullable
    public Chunk chunk(BlockPos pos) {
        if (!world.isValid(pos)) return null;
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        if (recent != null && recent.x == x && recent.z == z && recent.isLoaded()) return recent;
        Chunk chunk = loaded(world, x, z);
        if (chunk == null || chunk.isEmpty() || !chunk.isLoaded()) return null;
        return recent = chunk;
    }

    public boolean current(BlockPos pos, Chunk chunk, IBlockState state) {
        return chunk.isLoaded() && loaded(world, chunk.x, chunk.z) == chunk
            && chunk.getBlockState(pos).equals(state);
    }

    @Nullable
    public IBlockState state(BlockPos pos) {
        Chunk chunk = chunk(pos);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    public boolean neighborsLoaded(BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if ((x & 15) == 0 && chunk(probe.setPos(x - 1, y, z)) == null) return false;
        if ((x & 15) == 15 && chunk(probe.setPos(x + 1, y, z)) == null) return false;
        if ((z & 15) == 0 && chunk(probe.setPos(x, y, z - 1)) == null) return false;
        return (z & 15) != 15 || chunk(probe.setPos(x, y, z + 1)) != null;
    }

    public boolean air(BlockPos pos, IBlockState state) {
        return state.getBlock() == Blocks.AIR || state.getBlock().isAir(state, world, pos);
    }
}
