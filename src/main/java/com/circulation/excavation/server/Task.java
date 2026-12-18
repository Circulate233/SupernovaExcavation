package com.circulation.excavation.server;

import com.circulation.excavation.world.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

abstract class Task {
    final ServerPlayer player;
    final WorldAccess access;
    final GameType mode;
    boolean done;

    Task(ServerPlayer player, WorldAccess access) {
        this.player = player;
        this.access = access;
        this.mode = player.gameMode.getGameModeForPlayer();
    }

    final boolean samePlayer() {
        return player.isAlive() && player.serverLevel() == access.world
            && mode == player.gameMode.getGameModeForPlayer()
            && !player.hasDisconnected();
    }

    final boolean allowed(BlockPos pos, Direction face, ItemStack tool) {
        return Placement.accepts(access.world) && access.world.getWorldBorder().isWithinBounds(pos)
            && access.world.mayInteract(player, pos) && player.mayUseItemAt(pos, face, tool);
    }

    final boolean authorized(BlockPos pos, LevelChunk chunk, BlockState state, Direction face, ItemStack stack) {
        return samePlayer() && !done && allowed(pos, face, stack) && access.current(pos, chunk, state);
    }

    void status(String key, Object... args) {
        player.displayClientMessage(Component.translatable("nove_excavation." + key, args), true);
    }

    boolean valid() {
        return samePlayer();
    }

    boolean ready(long tick) {
        return true;
    }

    abstract boolean advance(TickBudget.Slice slice, WorldBatch batch, long tick);

    abstract void finish();
}
