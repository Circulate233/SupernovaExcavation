package com.circulation.excavation.server;

import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.world.WorldAccess;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

final class SkyColumns {
    private final int[] original = new int[256];
    private final int[] columns = new int[256];
    private int count;

    static int height(Chunk chunk, BlockPos pos, IBlockState next, int previous, BlockPos.MutableBlockPos probe) {
        int y = pos.getY();
        if (y < previous - 1) return previous;
        World world = chunk.getWorld();
        boolean solid = next.getLightOpacity(world, pos) > 0;
        if (solid ? y < previous : y != previous - 1) return previous;
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        int section = y >> 4;
        if (section < 0 || section >= sections.length || sections[section] == null
            || sections[section].getYLocation() != (section << 4) || !world.isAreaLoaded(pos, 16, false))
            return previous;
        if (solid) return y + 1;
        int x = pos.getX(), z = pos.getZ();
        while (y > 0) {
            int sy = (y - 1) >> 4;
            ExtendedBlockStorage storage = sections[sy];
            if (storage == null || storage.isEmpty()) {
                y = sy << 4;
                continue;
            }
            IBlockState state = storage.get(x & 15, (y - 1) & 15, z & 15);
            if (state.getBlock() != Blocks.AIR && state.getLightOpacity(world, probe.setPos(x, y - 1, z)) > 0)
                break;
            y--;
        }
        return y;
    }

    private static void edge(Chunk origin, BlockPos.MutableBlockPos probe, int x, int z, int low, int high,
                             boolean brighter, LightPropagation propagation) {
        Chunk chunk = origin.x == (x >> 4) && origin.z == (z >> 4)
            ? origin : WorldAccess.loaded(origin.getWorld(), x >> 4, z >> 4);
        if (chunk == null || !chunk.isLoaded()) return;
        int end = Math.min(high, chunk.getHeightValue(x & 15, z & 15));
        for (int y = low; y < end; y++) {
            int light = chunk.getLightFor(EnumSkyBlock.SKY, probe.setPos(x, y, z));
            if (brighter ? light < 14 : light > 0) check(chunk, probe, propagation);
        }
    }

    private static void check(Chunk chunk, BlockPos pos, LightPropagation propagation) {
        World world = chunk.getWorld();
        IBlockState state = chunk.getBlockState(pos);
        if (state.getBlock() != Blocks.AIR && state.getLightOpacity(world, pos) >= 15
            && chunk.getLightFor(EnumSkyBlock.SKY, pos) == 0) return;
        propagation.check(EnumSkyBlock.SKY, pos);
    }

    boolean changed() {
        return count > 0;
    }

    void add(int column, int height) {
        if (original[column] != 0) return;
        original[column] = height + 1;
        columns[count++] = column;
    }

    void clear() {
        while (count > 0) original[columns[--count]] = 0;
    }

    void prepare(Chunk chunk, BlockPos.MutableBlockPos probe) {
        World world = chunk.getWorld();
        int[] heights = chunk.getHeightMap();
        chunk.setHeightMap(heights);
        if (!world.provider.hasSkyLight()) return;
        boolean immutable = LightPropagation.needsSnapshot(world);
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        for (int n = 0; n < count; n++) {
            int index = columns[n];
            int old = original[index] - 1, now = heights[index];
            if (old == now) continue;
            int x = index & 15, z = index >> 4;
            int wx = (chunk.x << 4) + x, wz = (chunk.z << 4) + z;
            int low = Math.min(old, now), high = Math.max(old, now);
            int value = now < old ? 15 : 0;
            try {
                for (int y = low; y < high; y++) {
                    ExtendedBlockStorage storage = sections[y >> 4];
                    if (storage == null) {
                        y |= 15;
                        continue;
                    }
                    if (storage.getSkyLight(x, y & 15, z) == value) continue;
                    storage.setSkyLight(x, y & 15, z, value);
                    probe.setPos(wx, y, wz);
                    world.notifyLightSet(immutable ? probe.toImmutable() : probe);
                }
                world.markBlockRangeForRenderUpdate(wx, low, wz, wx, high - 1, wz);
            } catch (RuntimeException e) {
                SupernovaExcavation.LOGGER.error("Cannot update skylight column at {}, {}", wx, wz, e);
            }
        }
    }

    void finish(Chunk chunk, BlockPos.MutableBlockPos probe, LightPropagation propagation) {
        World world = chunk.getWorld();
        if (!world.provider.hasSkyLight()) return;
        for (int n = 0; n < count; n++) {
            int index = columns[n];
            int old = original[index] - 1, now = chunk.getHeightMap()[index];
            if (old == now) continue;
            int x = (chunk.x << 4) + (index & 15), z = (chunk.z << 4) + (index >> 4);
            int low = Math.min(old, now), high = Math.max(old, now);
            try {
                if (low > 0) check(chunk, probe.setPos(x, low - 1, z), propagation);
                if (now > old) {
                    for (int y = low; y < high; y++) check(chunk, probe.setPos(x, y, z), propagation);
                }
                edge(chunk, probe, x + 1, z, low, high, now < old, propagation);
                edge(chunk, probe, x - 1, z, low, high, now < old, propagation);
                edge(chunk, probe, x, z + 1, low, high, now < old, propagation);
                edge(chunk, probe, x, z - 1, low, high, now < old, propagation);
            } catch (RuntimeException e) {
                SupernovaExcavation.LOGGER.error("Cannot propagate skylight at {}, {}", x, z, e);
            }
        }
    }
}
