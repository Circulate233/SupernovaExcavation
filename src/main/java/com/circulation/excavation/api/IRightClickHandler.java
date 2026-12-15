package com.circulation.excavation.api;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.NotNull;

public interface IRightClickHandler {
    @NotNull
    String translationKey();

    boolean canStart(@NotNull EntityPlayer player, @NotNull BlockPos origin, @NotNull IBlockState state,
                     @NotNull EnumFacing face);

    boolean matches(@NotNull EntityPlayer player, @NotNull IBlockState origin, @NotNull BlockPos pos,
                    @NotNull IBlockState state, @NotNull EnumFacing face);

    default boolean preview(@NotNull EntityPlayer player, @NotNull BlockPos pos, @NotNull IBlockState state,
                            @NotNull EnumFacing face) {
        return true;
    }

    boolean perform(@NotNull EntityPlayerMP player, @NotNull BlockPos pos, @NotNull IBlockState state,
                    @NotNull EnumFacing face);

    default boolean usesDurability() {
        return true;
    }
}
