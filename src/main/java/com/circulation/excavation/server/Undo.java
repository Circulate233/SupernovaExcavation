package com.circulation.excavation.server;

import com.circulation.excavation.world.WorldAccess;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.ForgeEventFactory;

import java.util.Arrays;

final class Undo extends Task {
    private final History history;
    private final PlacementOrder order;
    private int restored;
    private int lastSlot = -1;
    private boolean experienceChanged;

    Undo(EntityPlayerMP player, History history) {
        super(player, new WorldAccess(player.world));
        this.history = history;
        order = new PlacementOrder(history);
    }

    @Override
    boolean advance(TickBudget.Slice slice, WorldBatch batch, long tick) {
        access.reset();
        experienceChanged = false;
        try {
            if (!order.prepare(slice)) return true;
            while (slice.available() && !done) {
                int index = order.poll();
                if (index < 0) {
                    done = true;
                    break;
                }
                if (place(index, batch)) restored++;
            }
        } finally {
            if (experienceChanged) Experience.sync(player);
        }
        return !done;
    }

    private boolean place(int index, WorldBatch batch) {
        BlockPos pos = history.position(index);
        Chunk chunk = access.chunk(pos);
        if (chunk == null || !access.neighborsLoaded(pos)) return false;
        IBlockState current = chunk.getBlockState(pos);
        if (current.getBlock() != Blocks.AIR) return false;
        ItemStack material = history.material(index);
        IBlockState desired = history.state(index);
        IBlockState upper = history.upperHalf(index);
        BlockPos above = upper == null ? null : pos.up();
        if (upper != null && (access.chunk(above) != chunk || !access.neighborsLoaded(above)
            || chunk.getBlockState(above).getBlock() != Blocks.AIR
            || !allowed(above, EnumFacing.UP, material) || !desired.getBlock().canPlaceBlockAt(access.world, pos)))
            return false;
        int cost = history.experience(index);
        boolean free = mode.isCreative();
        if (!allowed(pos, EnumFacing.UP, material) || !free && cost > 0 && Experience.available(player) < cost)
            return false;

        ItemStack payment = ItemStack.EMPTY;
        boolean split = false;
        if (!free) {
            lastSlot = find(material);
            if (lastSlot < 0) return false;
            ItemStack stack = player.inventory.mainInventory.get(lastSlot);
            if (stack.getCount() == 1) {
                payment = player.inventory.removeStackFromSlot(lastSlot);
                if (payment.isEmpty()) return false;
            } else if (!stack.hasTagCompound()) {
                stack.shrink(1);
                split = true;
            } else {
                payment = player.inventory.decrStackSize(lastSlot, 1);
                if (payment.isEmpty()) return false;
            }
            player.inventory.markDirty();
        }
        BlockSnapshot snapshot = null;
        BlockSnapshot upperSnapshot = null;
        Placement route = Placement.direct(pos, chunk, desired) ? Placement.CHUNK : Placement.WORLD;
        boolean committed = false;
        try {
            if (!free && !split && !Drops.same(payment, material)
                || !authorized(pos, chunk, current, EnumFacing.UP, material)) return false;
            snapshot = Placement.snapshot(access.world, pos, current);
            if (!route.write(access.world, pos, chunk, current, desired, batch)) return false;
            if (upper != null) {
                IBlockState air = Blocks.AIR.getDefaultState();
                if (!authorized(above, chunk, air, EnumFacing.UP, material)) return false;
                upperSnapshot = Placement.snapshot(access.world, above, air);
                if (!route.write(access.world, above, chunk, air, upper, batch)
                    || ForgeEventFactory.onPlayerMultiBlockPlace(player, Arrays.asList(snapshot, upperSnapshot),
                    EnumFacing.UP, EnumHand.MAIN_HAND).isCanceled()
                    || !authorized(above, chunk, upper, EnumFacing.UP, material)) return false;
            } else if (ForgeEventFactory.onPlayerBlockPlace(player, snapshot, EnumFacing.UP, EnumHand.MAIN_HAND).isCanceled()) {
                return false;
            }
            if (!authorized(pos, chunk, desired, EnumFacing.UP, material)
                || !free && cost > 0 && Experience.available(player) < cost) return false;
            if (!free && cost > 0) {
                Experience.take(player, cost);
                experienceChanged = true;
            }
            committed = true;
            route.notify(access.world, pos, chunk, current, desired, batch);
            if (upper != null) route.notify(access.world, above, chunk, Blocks.AIR.getDefaultState(), upper, batch);
            return true;
        } finally {
            if (!committed) {
                try {
                    if (upperSnapshot != null && access.chunk(above) == chunk)
                        route.restore(access.world, chunk, upperSnapshot, upper, batch);
                    if (snapshot != null && access.chunk(pos) == chunk)
                        route.restore(access.world, chunk, snapshot, desired, batch);
                } finally {
                    if (split) refund(material.copy());
                    else if (!payment.isEmpty()) refund(payment);
                }
            }
        }
    }

    private int find(ItemStack material) {
        InventoryPlayer inventory = player.inventory;
        if (lastSlot >= 0 && Drops.same(inventory.getStackInSlot(lastSlot), material)) return lastSlot;
        for (int i = 0; i < inventory.mainInventory.size(); i++) {
            if (Drops.same(inventory.mainInventory.get(i), material)) return i;
        }
        return -1;
    }

    private void refund(ItemStack item) {
        ItemStack slot = player.inventory.getStackInSlot(lastSlot);
        if (slot.isEmpty()) player.inventory.setInventorySlotContents(lastSlot, item);
        else if (Drops.same(slot, item) && slot.getCount() < slot.getMaxStackSize()) slot.grow(1);
        else {
            player.inventory.addItemStackToInventory(item);
            if (!item.isEmpty()) player.dropItem(item, false);
        }
        player.inventory.markDirty();
    }

    @Override
    void finish() {
        if (samePlayer()) status("undo.result", restored, history.size() + history.skipped - restored);
    }
}
