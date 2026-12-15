package com.circulation.excavation.interaction;

import org.jetbrains.annotations.NotNull;

import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.api.RegisterRightClickHandlersEvent;
import net.minecraft.block.Block;
import net.minecraft.block.BlockCocoa;
import net.minecraft.block.BlockCrops;
import net.minecraft.block.BlockDirt;
import net.minecraft.block.BlockNetherWart;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemHoe;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.NonNullList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.fml.common.Loader;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public enum Interactions implements IRightClickHandler {
    TILL, PATH, STRIP, HARVEST;

    private static final List<IRightClickHandler> HANDLERS = new ArrayList<>();
    private static boolean future;
    private final String key = "nove_excavation.action." + name().toLowerCase(Locale.ROOT);

    public static void register() {
        HANDLERS.clear();
        future = Loader.isModLoaded("farmers_future_delight");
        MinecraftForge.EVENT_BUS.post(new RegisterRightClickHandlersEvent(HANDLERS::add));
        HANDLERS.add(BucketFill.INSTANCE);
        HANDLERS.add(TILL);
        HANDLERS.add(PATH);
        if (future) HANDLERS.add(STRIP);
        HANDLERS.add(HARVEST);
    }

    @Nullable
    public static IRightClickHandler select(EntityPlayer player, BlockPos pos, IBlockState state, EnumFacing face) {
        for (IRightClickHandler handler : HANDLERS) {
            if (handler.canStart(player, pos, state, face)) return handler;
        }
        return null;
    }

    public static boolean mature(IBlockState state) {
        Block block = state.getBlock();
        return block instanceof BlockCrops crops && crops.isMaxAge(state)
            || block instanceof BlockNetherWart && state.getValue(BlockNetherWart.AGE) == 3
            || block instanceof BlockCocoa && state.getValue(BlockCocoa.AGE) == 2;
    }

    private static boolean harvest(EntityPlayerMP player, BlockPos pos, IBlockState state) {
        if (!mature(state)) return false;
        World world = player.world;
        Block block = state.getBlock();
        IBlockState young;
        if (block instanceof BlockCocoa) young = state.withProperty(BlockCocoa.AGE, 0);
        else if (block instanceof BlockNetherWart) young = state.withProperty(BlockNetherWart.AGE, 0);
        else young = ((BlockCrops) block).withAge(0);
        NonNullList<ItemStack> drops = NonNullList.create();
        ItemStack seed = block.getPickBlock(state, new RayTraceResult(new Vec3d(pos).add(0.5, 0.5, 0.5),
            EnumFacing.UP, pos), world, pos, player);
        if (block instanceof BlockCocoa) seed = new ItemStack(Items.DYE, 1, 3);
        block.getDrops(drops, world, pos, state, 0);
        float chance = ForgeEventFactory.fireBlockHarvesting(drops, world, pos, state, 0, 1F, false, player);
        if (!world.getBlockState(pos).equals(state) || !world.setBlockState(pos, young, 3)) return false;
        boolean replant = true;
        for (ItemStack drop : drops) {
            if (replant && ItemStack.areItemsEqual(drop, seed)) {
                drop.shrink(1);
                replant = false;
            }
            if (!drop.isEmpty() && world.rand.nextFloat() <= chance) Block.spawnAsEntity(world, pos, drop);
        }
        return true;
    }

    @Override
    @NotNull
    public String translationKey() {
        return key;
    }

    @Override
    public boolean usesDurability() {
        return this != HARVEST;
    }

    @Override
    public boolean canStart(@NotNull EntityPlayer player, @NotNull BlockPos pos, @NotNull IBlockState state, @NotNull EnumFacing face) {
        if (this == HARVEST) return mature(state);
        Item tool = player.getHeldItemMainhand().getItem();
        if (this == STRIP) return tool instanceof ItemAxe && future && FarmersFuture.supports(this, state);
        if (this == TILL && !(tool instanceof ItemHoe) || this == PATH && !(tool instanceof ItemSpade)) return false;
        if (face == EnumFacing.DOWN || !player.world.isBlockLoaded(pos.up(), false) || !player.world.isAirBlock(pos.up()))
            return false;
        Block block = state.getBlock();
        if (block == Blocks.GRASS) return true;
        if (this == TILL && (block == Blocks.GRASS_PATH ||
            block == Blocks.DIRT && state.getValue(BlockDirt.VARIANT) != BlockDirt.DirtType.PODZOL)) return true;
        return future && FarmersFuture.supports(this, state);
    }

    @Override
    public boolean matches(@NotNull EntityPlayer player, @NotNull IBlockState origin, @NotNull BlockPos pos, @NotNull IBlockState state, @NotNull EnumFacing face) {
        if (this != HARVEST) return canStart(player, pos, state, face);
        if (origin.getBlock() instanceof BlockCrops) return state.getBlock() instanceof BlockCrops;
        return state.getBlock() == origin.getBlock();
    }

    @Override
    public boolean preview(@NotNull EntityPlayer player, @NotNull BlockPos pos, @NotNull IBlockState state, @NotNull EnumFacing face) {
        return this != HARVEST || mature(state);
    }

    @Override
    public boolean perform(@NotNull EntityPlayerMP player, @NotNull BlockPos pos, @NotNull IBlockState state, @NotNull EnumFacing face) {
        if (this == STRIP) return false;
        if (this == HARVEST) return harvest(player, pos, state);
        ItemStack tool = player.getHeldItemMainhand();
        int damage = tool.getItemDamage();
        int count = tool.getCount();
        EnumActionResult result = tool.onItemUse(player, player.world, pos, EnumHand.MAIN_HAND, face, 0.5F, 0.5F, 0.5F);
        if (player.isCreative()) {
            tool.setItemDamage(damage);
            tool.setCount(count);
        }
        return result == EnumActionResult.SUCCESS && !player.world.getBlockState(pos).equals(state);
    }
}
