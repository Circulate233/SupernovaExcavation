package com.circulation.excavation.server;

import com.circulation.excavation.world.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

import java.util.Arrays;

final class Undo extends Task {
    private final History history;
    private final PlacementOrder order;
    private int restored;
    private int lastSlot = -1;
    private boolean experienceChanged;

    Undo(ServerPlayer player, History history) {
        super(player, new WorldAccess(player.level()));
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
        LevelChunk chunk = access.chunk(pos);
        if (chunk == null || !access.neighborsLoaded(pos)) return false;
        BlockState current = chunk.getBlockState(pos);
        if (current.getBlock() != Blocks.AIR || !history.state(index).canSurvive(access.world, pos)
            || !access.world.isUnobstructed(history.state(index), pos, CollisionContext.empty())) return false;
        ItemStack material = history.material(index);
        BlockState desired = history.state(index);
        BlockState upper = history.upperHalf(index);
        BlockPos above = upper == null ? null : pos.above();
        if (upper != null && (access.chunk(above) != chunk || !access.neighborsLoaded(above)
            || chunk.getBlockState(above).getBlock() != Blocks.AIR
            || !allowed(above, Direction.UP, material) || !desired.canSurvive(access.world, pos)))
            return false;
        int cost = history.experience(index);
        boolean free = mode.isCreative();
        if (!allowed(pos, Direction.UP, material) || !free && cost > 0 && Experience.available(player) < cost)
            return false;

        ItemStack payment = ItemStack.EMPTY;
        boolean split = false;
        if (!free) {
            lastSlot = find(material);
            if (lastSlot < 0) return false;
            ItemStack stack = player.getInventory().getItem(lastSlot);
            if (stack.getCount() == 1) {
                payment = player.getInventory().removeItemNoUpdate(lastSlot);
                if (payment.isEmpty()) return false;
            } else if (stack.getComponentsPatch().isEmpty()) {
                stack.shrink(1);
                split = true;
            } else {
                payment = player.getInventory().removeItem(lastSlot, 1);
                if (payment.isEmpty()) return false;
            }
            player.getInventory().setChanged();
        }
        BlockSnapshot snapshot = null;
        BlockSnapshot upperSnapshot = null;
        Placement route = Placement.direct(pos, chunk, desired) ? Placement.CHUNK : Placement.WORLD;
        boolean committed = false;
        try {
            if (!free && !split && !Drops.same(payment, material)
                || !authorized(pos, chunk, current, Direction.UP, material)) return false;
            snapshot = Placement.snapshot(access.world, pos);
            if (!route.write(access.world, pos, chunk, current, desired, batch)) return false;
            if (upper != null) {
                BlockState air = Blocks.AIR.defaultBlockState();
                if (!authorized(above, chunk, air, Direction.UP, material)) return false;
                upperSnapshot = Placement.snapshot(access.world, above);
                if (!route.write(access.world, above, chunk, air, upper, batch)
                    || EventHooks.onMultiBlockPlace(player, Arrays.asList(snapshot, upperSnapshot),
                    Direction.UP)
                    || !authorized(above, chunk, upper, Direction.UP, material)) return false;
            } else if (EventHooks.onBlockPlace(player, snapshot, Direction.UP)) {
                return false;
            }
            if (!authorized(pos, chunk, desired, Direction.UP, material)
                || !free && cost > 0 && Experience.available(player) < cost) return false;
            if (!free && cost > 0) {
                Experience.take(player, cost);
                experienceChanged = true;
            }
            committed = true;
            route.notify(access.world, pos, chunk, current, desired);
            if (upper != null) route.notify(access.world, above, chunk, Blocks.AIR.defaultBlockState(), upper);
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
        Inventory inventory = player.getInventory();
        if (lastSlot >= 0 && Drops.same(inventory.getItem(lastSlot), material)) return lastSlot;
        for (int i = 0; i < inventory.getNonEquipmentItems().size(); i++) {
            if (Drops.same(inventory.getItem(i), material)) return i;
        }
        return -1;
    }

    private void refund(ItemStack item) {
        ItemStack slot = player.getInventory().getItem(lastSlot);
        if (slot.isEmpty()) player.getInventory().setItem(lastSlot, item);
        else if (Drops.same(slot, item) && slot.getCount() < slot.getMaxStackSize()) slot.grow(1);
        else {
            player.getInventory().add(item);
            if (!item.isEmpty()) player.drop(item, false);
        }
        player.getInventory().setChanged();
    }

    @Override
    void finish() {
        if (samePlayer()) status("undo.result", restored, history.size() + history.skipped - restored);
    }
}
