package com.circulation.excavation.interaction;

import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.api.RegisterRightClickHandlersEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public enum Interactions implements IRightClickHandler {
    TILL(ItemAbilities.HOE_TILL), PATH(ItemAbilities.SHOVEL_FLATTEN), STRIP(ItemAbilities.AXE_STRIP), HARVEST(null);

    private static final List<IRightClickHandler> HANDLERS = new ArrayList<>();
    private final String key = "nove_excavation.action." + name().toLowerCase(Locale.ROOT);
    private final ItemAbility action;

    Interactions(ItemAbility action) {
        this.action = action;
    }

    public static void register() {
        HANDLERS.clear();
        NeoForge.EVENT_BUS.post(new RegisterRightClickHandlersEvent(HANDLERS::add));
        HANDLERS.add(BucketFill.INSTANCE);
        HANDLERS.addAll(List.of(values()));
    }

    public static IRightClickHandler select(Player player, BlockPos pos, BlockState state, Direction face) {
        for (var handler : HANDLERS) if (handler.canStart(player, pos, state, face)) return handler;
        return null;
    }

    public static boolean mature(BlockState state) {
        return state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)
            || state.getBlock() instanceof CocoaBlock && state.getValue(CocoaBlock.AGE) == 2
            || state.getBlock() instanceof NetherWartBlock && state.getValue(NetherWartBlock.AGE) == 3;
    }

    public static BlockHitResult hit(BlockPos pos, Direction face) {
        return new BlockHitResult(Vec3.atCenterOf(pos).relative(face, 0.5), face, pos, false);
    }

    private static boolean harvest(ServerPlayer player, BlockPos pos, BlockState state) {
        if (!mature(state)) return false;
        var level = player.serverLevel();
        BlockState young = state.getBlock() instanceof CropBlock crop ? crop.getStateForAge(0)
            : state.getBlock() instanceof CocoaBlock ? state.setValue(CocoaBlock.AGE, 0)
            : state.setValue(NetherWartBlock.AGE, 0);
        ItemStack seed = state.getCloneItemStack(hit(pos, Direction.UP), level, pos, player);
        var drops = Block.getDrops(state, level, pos, null, player, ItemStack.EMPTY);
        if (level.getBlockState(pos) != state || !level.setBlock(pos, young, Block.UPDATE_ALL)) return false;
        boolean replant = true;
        for (var drop : drops) {
            if (replant && drop.is(seed.getItem())) {
                drop.shrink(1);
                replant = false;
            }
            if (!drop.isEmpty()) Block.popResource(level, pos, drop);
        }
        return true;
    }

    @Override
    public String translationKey() {
        return key;
    }

    @Override
    public boolean usesDurability() {
        return this != HARVEST;
    }

    @Override
    public boolean canStart(Player player, BlockPos pos, BlockState state, Direction face) {
        if (this == HARVEST) return mature(state);
        if (!player.getMainHandItem().canPerformAction(action)) return false;
        if (this != STRIP && (face == Direction.DOWN || !player.level().isEmptyBlock(pos.above()))) return false;
        UseOnContext context = new UseOnContext(player, InteractionHand.MAIN_HAND, hit(pos, face));
        return state.getToolModifiedState(context, action, true) != null;
    }

    @Override
    public boolean matches(Player player, BlockState origin, BlockPos pos, BlockState state, Direction face) {
        if (this != HARVEST) return canStart(player, pos, state, face);
        return origin.getBlock() instanceof CropBlock ? state.getBlock() instanceof CropBlock : state.is(origin.getBlock());
    }

    @Override
    public boolean preview(Player player, BlockPos pos, BlockState state, Direction face) {
        return this != HARVEST || mature(state);
    }

    @Override
    public boolean perform(ServerPlayer player, BlockPos pos, BlockState state, Direction face) {
        if (this == HARVEST) return harvest(player, pos, state);
        ItemStack stack = player.getMainHandItem();
        int count = stack.getCount(), damage = stack.getDamageValue();
        try {
            return stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit(pos, face))).consumesAction()
                && player.level().getBlockState(pos) != state;
        } finally {
            if (player.isCreative()) {
                stack.setCount(count);
                stack.setDamageValue(damage);
            }
        }
    }
}
