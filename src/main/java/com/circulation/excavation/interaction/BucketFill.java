package com.circulation.excavation.interaction;

import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.server.Drops;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.eventbus.api.Event;

public enum BucketFill implements IRightClickHandler {
    INSTANCE;

    public static BlockHitResult trace(Player player) {
        if (!player.getMainHandItem().is(Items.BUCKET)) return null;
        var eye = player.getEyePosition();
        var end = eye.add(player.getLookAngle().scale(player.getBlockReach()));
        BlockHitResult hit = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        return source(player.level().getBlockState(hit.getBlockPos())) ? hit : null;
    }

    private static boolean source(BlockState state) {
        return state.getBlock() instanceof BucketPickup && state.getFluidState().isSource()
            && state.getFluidState().getType().getBucket() != Items.AIR;
    }

    @Override
    public String translationKey() {
        return "nove_excavation.action.fill";
    }

    @Override
    public boolean usesDurability() {
        return false;
    }

    @Override
    public boolean canStart(Player player, BlockPos pos, BlockState state, Direction face) {
        return player.getMainHandItem().is(Items.BUCKET) && source(state);
    }

    @Override
    public boolean matches(Player player, BlockState origin, BlockPos pos, BlockState state, Direction face) {
        return source(state) && origin.getFluidState().getType().isSame(state.getFluidState().getType());
    }

    @Override
    public boolean perform(ServerPlayer player, BlockPos pos, BlockState state, Direction face) {
        ItemStack empty = player.getMainHandItem();
        var world = player.serverLevel();
        if (!empty.is(Items.BUCKET) || !player.mayUseItemAt(pos.relative(face), face, empty)) return false;
        FillBucketEvent event = new FillBucketEvent(player, empty, world, Interactions.hit(pos, face));
        if (MinecraftForge.EVENT_BUS.post(event) || event.getResult() == Event.Result.DENY
            || player.getMainHandItem() != empty || !empty.is(Items.BUCKET) || player.level() != world || !player.isAlive()) return false;
        ItemStack filled;
        if (event.getResult() == Event.Result.ALLOW) filled = event.getFilledBucket();
        else {
            if (world.getBlockState(pos) != state || !world.mayInteract(player, pos) || !(state.getBlock() instanceof BucketPickup bucket)) return false;
            filled = bucket.pickupBlock(world, pos, state);
            if (filled.isEmpty()) return false;
            bucket.getPickupSound(state).ifPresent(sound -> player.playSound(sound, 1, 1));
            world.gameEvent(player, GameEvent.FLUID_PICKUP, pos);
        }
        if (filled == null || filled.isEmpty()) return false;
        player.awardStat(Stats.ITEM_USED.get(Items.BUCKET));
        if (!player.isCreative()) {
            empty.shrink(1);
            if (empty.isEmpty()) player.setItemInHand(InteractionHand.MAIN_HAND, filled);
            else Drops.giveContainer(player, filled);
        }
        return true;
    }
}
