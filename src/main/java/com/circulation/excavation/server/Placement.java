package com.circulation.excavation.server;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.neoforge.common.util.BlockSnapshot;

enum Placement {
    CHUNK, WORLD;

    static boolean accepts(Level world) {
        return !world.captureBlockSnapshots && !world.restoringBlockSnapshots && !world.isDebug();
    }

    static BlockSnapshot snapshot(Level world, BlockPos pos) {
        return BlockSnapshot.create(world.dimension(), world, pos, Block.UPDATE_ALL);
    }

    static boolean isStatic(BlockState state) {
        Class<?> type = state.getBlock().getClass();
        return (type == Block.class || type == DropExperienceBlock.class)
            && !state.hasBlockEntity() && state.getFluidState().isEmpty() && !state.isAir();
    }

    static boolean direct(BlockPos pos, LevelChunk chunk, BlockState state) {
        return isStatic(state) && !chunk.isOutsideBuildHeight(pos);
    }

    static boolean removeStatic(Level world, BlockPos pos, LevelChunk chunk, BlockState state, ServerPlayer player,
                                WorldBatch batch, boolean first) {
        if (first) state.getBlock().playerWillDestroy(world, pos, state, player);
        else {
            if (state.is(BlockTags.GUARDED_BY_PIGLINS)) PiglinAi.angerNearbyPiglins(player.level(), player, false);
            world.gameEvent(GameEvent.BLOCK_DESTROY, pos, GameEvent.Context.of(player, state));
        }
        return accepts(world) && batch.write(chunk, pos, state, Blocks.AIR.defaultBlockState());
    }

    boolean write(Level world, BlockPos pos, LevelChunk chunk, BlockState current, BlockState desired, WorldBatch batch) {
        if (!accepts(world)) return false;
        return this == CHUNK ? batch.write(chunk, pos, current, desired)
            : world.setBlock(pos, desired, Block.UPDATE_KNOWN_SHAPE);
    }

    void notify(Level world, BlockPos pos, LevelChunk chunk, BlockState previous, BlockState placed) {
        if (this == WORLD) world.markAndNotifyBlock(pos, chunk, previous, placed, Block.UPDATE_ALL, 512);
    }

    void restore(Level world, LevelChunk chunk, BlockSnapshot snapshot, BlockState written, WorldBatch batch) {
        BlockPos pos = snapshot.getPos();
        if (chunk.getBlockState(pos) != written) return;
        boolean restoring = world.restoringBlockSnapshots;
        world.restoringBlockSnapshots = true;
        try {
            if (this == CHUNK) batch.write(chunk, pos, written, snapshot.getState());
            else snapshot.restore(Block.UPDATE_KNOWN_SHAPE);
        } finally {
            world.restoringBlockSnapshots = restoring;
        }
    }
}
