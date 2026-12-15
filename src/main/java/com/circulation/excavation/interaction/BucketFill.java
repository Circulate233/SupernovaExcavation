package com.circulation.excavation.interaction;

import org.jetbrains.annotations.NotNull;

import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.server.Drops;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.ItemStack;
import net.minecraft.stats.StatList;
import net.minecraft.stats.StatBase;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidActionResult;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.fluids.IFluidBlock;
import net.minecraftforge.fml.common.eventhandler.Event;
import org.jetbrains.annotations.Nullable;

public enum BucketFill implements IRightClickHandler {
    INSTANCE;

    @Nullable
    public static RayTraceResult trace(EntityPlayer player) {
        if (player.getHeldItemMainhand().getItem() != Items.BUCKET) return null;
        Vec3d eye = player.getPositionEyes(1F);
        double reach = player.getEntityAttribute(EntityPlayer.REACH_DISTANCE).getAttributeValue();
        RayTraceResult hit = player.world.rayTraceBlocks(eye, eye.add(player.getLook(1F).scale(reach)), true, false, false);
        if (hit == null || hit.typeOfHit != RayTraceResult.Type.BLOCK || hit.sideHit == null) return null;
        BlockPos pos = hit.getBlockPos();
        return source(player.world, pos, player.world.getBlockState(pos)) == null ? null : hit;
    }

    @Nullable
    private static Fluid fluid(Block block) {
        if (block == Blocks.WATER || block == Blocks.FLOWING_WATER) return FluidRegistry.WATER;
        if (block == Blocks.LAVA || block == Blocks.FLOWING_LAVA) return FluidRegistry.LAVA;
        return block instanceof IFluidBlock liquid ? liquid.getFluid() : null;
    }

    @Nullable
    private static Fluid source(World world, BlockPos pos, IBlockState state) {
        Block block = state.getBlock();
        if (block instanceof IFluidBlock liquid) {
            if (!liquid.canDrain(world, pos)) return null;
            FluidStack simulated = liquid.drain(world, pos, false);
            if (simulated == null || simulated.amount != Fluid.BUCKET_VOLUME) return null;
            return simulated.getFluid();
        }
        Fluid type = fluid(block);
        return type != null && state.getValue(BlockLiquid.LEVEL) == 0 ? type : null;
    }

    @Override
    @NotNull
    public String translationKey() {
        return "nove_excavation.action.fill";
    }

    @Override
    public boolean usesDurability() {
        return false;
    }

    @Override
    public boolean canStart(@NotNull EntityPlayer player, @NotNull BlockPos pos, @NotNull IBlockState state, @NotNull EnumFacing face) {
        return player.getHeldItemMainhand().getItem() == Items.BUCKET && source(player.world, pos, state) != null;
    }

    @Override
    public boolean matches(@NotNull EntityPlayer player, @NotNull IBlockState origin, @NotNull BlockPos pos, @NotNull IBlockState state, @NotNull EnumFacing face) {
        Fluid type = fluid(origin.getBlock());
        return type != null && type == source(player.world, pos, state);
    }

    @Override
    public boolean perform(@NotNull EntityPlayerMP player, @NotNull BlockPos pos, @NotNull IBlockState state, @NotNull EnumFacing face) {
        World world = player.world;
        ItemStack empty = player.getHeldItemMainhand();
        if (empty.getItem() != Items.BUCKET || !player.canPlayerEdit(pos.offset(face), face, empty)) return false;
        Vec3d center = new Vec3d(pos).add(0.5, 0.5, 0.5);
        RayTraceResult hit = new RayTraceResult(center.add(new Vec3d(face.getDirectionVec()).scale(0.5)), face, pos);
        FillBucketEvent event = new FillBucketEvent(player, empty, world, hit);
        if (MinecraftForge.EVENT_BUS.post(event) || event.getResult() == Event.Result.DENY) return false;
        if (player.getHeldItemMainhand() != empty || empty.getItem() != Items.BUCKET || !player.isEntityAlive()
            || player.world != world) return false;
        ItemStack filled;
        if (event.getResult() == Event.Result.ALLOW) {
            filled = event.getFilledBucket();
            if (filled == null || filled.isEmpty()) return false;
        } else {
            if (!world.isBlockLoaded(pos, false) || !state.equals(world.getBlockState(pos))
                || !world.isBlockModifiable(player, pos) || !player.canPlayerEdit(pos, face, empty)) return false;
            if (state.getBlock() instanceof IFluidBlock) {
                FluidActionResult result = FluidUtil.tryPickUpFluid(empty, player, world, pos, face);
                if (!result.isSuccess()) return false;
                filled = result.getResult();
            } else {
                Fluid type = source(world, pos, state);
                if (type == null || !world.setBlockState(pos, Blocks.AIR.getDefaultState(), 11)) return false;
                boolean lava = type == FluidRegistry.LAVA;
                player.playSound(lava ? SoundEvents.ITEM_BUCKET_FILL_LAVA : SoundEvents.ITEM_BUCKET_FILL, 1F, 1F);
                filled = player.isCreative() ? ItemStack.EMPTY : new ItemStack(lava ? Items.LAVA_BUCKET : Items.WATER_BUCKET);
            }
        }
        StatBase used = StatList.getObjectUseStats(Items.BUCKET);
        if (used != null) player.addStat(used);
        if (!player.isCreative()) {
            empty.shrink(1);
            if (empty.isEmpty()) player.setHeldItem(EnumHand.MAIN_HAND, filled);
            else Drops.giveContainer(player, filled);
        }
        return true;
    }
}
