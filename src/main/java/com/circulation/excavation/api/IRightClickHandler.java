package com.circulation.excavation.api;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

public interface IRightClickHandler {
    @NotNull
    String translationKey();

    boolean canStart(@NotNull Player player, @NotNull BlockPos origin, @NotNull BlockState state,
                     @NotNull Direction face);

    boolean matches(@NotNull Player player, @NotNull BlockState origin, @NotNull BlockPos pos,
                    @NotNull BlockState state, @NotNull Direction face);

    default boolean preview(@NotNull Player player, @NotNull BlockPos pos, @NotNull BlockState state,
                            @NotNull Direction face) {
        return true;
    }

    boolean perform(@NotNull ServerPlayer player, @NotNull BlockPos pos, @NotNull BlockState state,
                    @NotNull Direction face);

    default boolean usesDurability() {
        return true;
    }
}
