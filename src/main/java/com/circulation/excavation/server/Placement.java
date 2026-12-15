package com.circulation.excavation.server;

import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.world.WorldAccess;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.Constants;

enum Placement {
    CHUNK, WORLD;

    private static final int SUPPRESS_NEIGHBORS_AND_OBSERVERS = Constants.BlockFlags.NO_OBSERVERS;

    static boolean accepts(World world) {
        return !world.captureBlockSnapshots && !world.restoringBlockSnapshots
            && world.getWorldType() != WorldType.DEBUG_ALL_BLOCK_STATES;
    }

    static BlockSnapshot snapshot(World world, BlockPos pos, IBlockState current) {
        return current.getBlock() == Blocks.AIR ? new BlockSnapshot(world, pos, current, null)
            : new BlockSnapshot(world, pos, current);
    }

    private static boolean writeChunk(World world, BlockPos pos, Chunk chunk, IBlockState current, IBlockState desired,
                                      WorldBatch lighting) {
        long before = WorldBatch.lightProperties(current, world, pos);
        return lighting.write(chunk, pos, desired, before, null);
    }

    static boolean isStatic(IBlockState state) {
        return VanillaMaterials.BLOCKS.contains(state.getBlock());
    }

    static boolean direct(BlockPos pos, Chunk chunk, IBlockState state) {
        return isStatic(state) && !state.getBlock().hasTileEntity(state)
            && (pos.getY() >>> 4) < chunk.getBlockStorageArray().length;
    }

    static boolean removeStatic(World world, BlockPos pos, Chunk chunk, IBlockState state, EntityPlayer player,
                                WorldBatch lighting) {
        state.getBlock().onBlockHarvested(world, pos, state, player);
        if (!accepts(world) || !state.equals(chunk.getBlockState(pos))) return false;
        IBlockState air = Blocks.AIR.getDefaultState();
        return lighting.write(chunk, pos, air, WorldBatch.lightProperties(state, world, pos), state);
    }

    boolean write(World world, BlockPos pos, Chunk chunk, IBlockState current, IBlockState desired,
                  WorldBatch lighting) {
        if (!accepts(world)) return false;
        return this == CHUNK ? writeChunk(world, pos, chunk, current, desired, lighting)
            : world.setBlockState(pos, desired, SUPPRESS_NEIGHBORS_AND_OBSERVERS);
    }

    void notify(World world, BlockPos pos, Chunk chunk, IBlockState previous, IBlockState placed,
                WorldBatch lighting) {
        if (this == CHUNK) lighting.notify(chunk, pos, previous, placed);
        else world.markAndNotifyBlock(pos, chunk, previous, placed, Constants.BlockFlags.DEFAULT);
    }

    void restore(World world, Chunk chunk, BlockSnapshot snapshot, IBlockState written, WorldBatch lighting) {
        BlockPos pos = snapshot.getPos();
        if (WorldAccess.loaded(world, pos.getX() >> 4, pos.getZ() >> 4) != chunk) {
            SupernovaExcavation.LOGGER.error("Undo rollback lost access to the chunk at {}", pos);
            return;
        }
        if (!chunk.getBlockState(pos).equals(written)) return;
        boolean restoring = world.restoringBlockSnapshots;
        world.restoringBlockSnapshots = true;
        try {
            IBlockState restored = snapshot.getReplacedBlock();
            boolean reverted = this == CHUNK
                ? writeChunk(world, pos, chunk, written, restored, lighting)
                : world.setBlockState(pos, restored, SUPPRESS_NEIGHBORS_AND_OBSERVERS);
            if (!reverted || !chunk.getBlockState(pos).equals(restored)) {
                SupernovaExcavation.LOGGER.error("Undo rollback failed for {}", pos);
            }
        } finally {
            world.restoringBlockSnapshots = restoring;
        }
    }

    private static final class VanillaMaterials {
        private static final ReferenceOpenHashSet<Block> BLOCKS = new ReferenceOpenHashSet<>(new Block[]{
            Blocks.STONE, Blocks.COBBLESTONE, Blocks.STONEBRICK, Blocks.BRICK_BLOCK, Blocks.PLANKS, Blocks.OBSIDIAN,
            Blocks.CONCRETE, Blocks.HARDENED_CLAY, Blocks.STAINED_HARDENED_CLAY, Blocks.IRON_BLOCK, Blocks.QUARTZ_BLOCK,
            Blocks.PRISMARINE, Blocks.GLASS, Blocks.STAINED_GLASS, Blocks.GOLD_BLOCK, Blocks.GLOWSTONE, Blocks.SEA_LANTERN,
            Blocks.COAL_ORE, Blocks.DIAMOND_ORE, Blocks.EMERALD_ORE, Blocks.LAPIS_ORE, Blocks.IRON_ORE,
            Blocks.GOLD_ORE, Blocks.QUARTZ_ORE
        });

        static {
            BLOCKS.removeIf(block -> !block.getClass().getName().startsWith("net.minecraft.block."));
        }
    }

}
