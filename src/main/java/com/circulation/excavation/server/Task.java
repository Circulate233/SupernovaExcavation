package com.circulation.excavation.server;

import com.circulation.excavation.world.WorldAccess;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.GameType;
import net.minecraft.world.chunk.Chunk;

abstract class Task {
    final EntityPlayerMP player;
    final WorldAccess access;
    final GameType mode;
    boolean done;

    Task(EntityPlayerMP player, WorldAccess access) {
        this.player = player;
        this.access = access;
        this.mode = player.interactionManager.getGameType();
    }

    final boolean samePlayer() {
        return player.isEntityAlive() && player.world == access.world
            && mode == player.interactionManager.getGameType()
            && player.connection != null && player.connection.netManager.isChannelOpen();
    }

    final boolean allowed(BlockPos pos, EnumFacing face, ItemStack tool) {
        return Placement.accepts(access.world) && access.world.getWorldBorder().contains(pos)
            && access.world.isBlockModifiable(player, pos) && player.canPlayerEdit(pos, face, tool);
    }

    final boolean authorized(BlockPos pos, Chunk chunk, IBlockState state, EnumFacing face, ItemStack stack) {
        return samePlayer() && !done && allowed(pos, face, stack) && access.current(pos, chunk, state);
    }

    void status(String key, Object... args) {
        player.sendStatusMessage(new TextComponentTranslation("nove_excavation." + key, args), true);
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
