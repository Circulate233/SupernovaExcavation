package com.circulation.excavation.server;

import com.circulation.excavation.entity.BulkDrop;
import it.unimi.dsi.fastutil.Hash;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenCustomHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class Drops {
    private static final ThreadLocal<Drops> ACTIVE = new ThreadLocal<>();
    private static final Hash.Strategy<ItemStack> STACKS = new Hash.Strategy<>() {
        @Override
        public int hashCode(ItemStack item) {
            if (item == null) return 0;
            int key = 31 * System.identityHashCode(item.getItem()) + item.getDamageValue();
            CompoundTag tag = item.getTag();
            return tag == null ? key : key * 31 + tag.hashCode();
        }

        @Override
        public boolean equals(ItemStack left, ItemStack right) {
            return left == right || left != null && right != null && same(left, right);
        }
    };
    private final ServerPlayer player;
    private final Level world;
    private final boolean entities;
    private final ObjectArrayList<ItemStack> remainder = new ObjectArrayList<>();
    private ObjectOpenCustomHashSet<ItemStack> index;
    private ItemStack pending = ItemStack.EMPTY;
    private int capacity;
    private Drops previous;
    private int xp;
    private double x, y, z;

    Drops(ServerPlayer player, boolean entities) {
        this.player = player;
        this.world = player.serverLevel();
        this.entities = entities;
        rememberFeet();
    }

    public static void giveContainer(ServerPlayer player, ItemStack stack) {
        Drops active = ACTIVE.get();
        if (active != null && active.player == player) active.collect(stack, false);
        else if (!player.getInventory().add(stack)) player.drop(stack, false);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void capture(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide) return;
        Drops active = ACTIVE.get();
        if (active == null || active.world != event.getLevel()) return;
        if (event.getEntity() instanceof ItemEntity drop) {
            if (drop instanceof BulkDrop) return;
            event.setCanceled(true);
            active.collect(drop.getItem(), true);
        } else if (event.getEntity() instanceof ExperienceOrb orb) {
            event.setCanceled(true);
            active.xp += orb.getValue();
        }
    }

    static boolean standardLoot(BlockState state) {
        return Placement.isStatic(state);
    }

    static boolean same(ItemStack a, ItemStack b) {
        return ItemStack.isSameItemSameTags(a, b);
    }

    void rememberFeet() {
        if (player.serverLevel() == world) {
            x = player.getX();
            y = player.getY();
            z = player.getZ();
        }
    }

    void begin() {
        previous = ACTIVE.get();
        ACTIVE.set(this);
        xp = 0;
    }

    int end() {
        ACTIVE.set(previous);
        previous = null;
        return xp;
    }

    void harvest(BlockPos pos, BlockState state, BlockEntity tile, ItemStack tool) {
        if (tile != null || !standardLoot(state)) {
            state.getBlock().playerDestroy(world, player, pos, state, tile, tool);
            return;
        }
        player.awardStat(Stats.BLOCK_MINED.get(state.getBlock()));
        player.causeFoodExhaustion(0.005F);
        var level = player.serverLevel();
        if (level.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS))
            for (ItemStack stack : Block.getDrops(state, level, pos, null, player, tool))
                collect(stack, false);
        state.spawnAfterBreak(level, pos, tool, false);
    }

    private void retain(ItemStack stack, boolean borrowed) {
        if (stack.isDamaged()) {
            remainder.add(borrowed ? stack.copy() : stack);
            return;
        }
        if (remainder.size() < 8) {
            for (int i = remainder.size() - 1; i >= 0; i--) {
                ItemStack existing = remainder.get(i);
                if (same(stack, existing) && existing.getCount() <= Integer.MAX_VALUE - stack.getCount()) {
                    existing.grow(stack.getCount());
                    return;
                }
            }
        } else {
            if (index == null) index = new ObjectOpenCustomHashSet<>(STACKS);
            if (index.isEmpty()) index.addAll(remainder);
            ItemStack existing = index.get(stack);
            if (existing != null) {
                if (existing.getCount() <= Integer.MAX_VALUE - stack.getCount()) {
                    existing.grow(stack.getCount());
                    return;
                }
                index.remove(existing);
            }
        }
        if (borrowed) stack = stack.copy();
        if (remainder.size() >= 8) index.add(stack);
        remainder.add(stack);
    }

    private void collect(ItemStack stack, boolean borrowed) {
        if (stack.isEmpty() || player.isCreative()) return;
        if (entities || !remainder.isEmpty()) {
            retain(stack, borrowed);
            return;
        }
        if (!pending.isEmpty() && (!same(stack, pending) || stack.getCount() > capacity - pending.getCount()))
            flushStack();
        if (!remainder.isEmpty()) {
            retain(stack, borrowed);
            return;
        }
        if (pending.isEmpty()) {
            int slot = player.getInventory().getSlotWithRemainingSpace(stack);
            int max = Math.min(stack.getMaxStackSize(), player.getInventory().getMaxStackSize());
            capacity = slot >= 0 ? max - player.getInventory().getItem(slot).getCount()
                : player.getInventory().getFreeSlot() >= 0 ? max : 0;
            pending = borrowed ? stack.copy() : stack;
        } else pending.grow(stack.getCount());
        if (pending.getCount() >= capacity) flushStack();
    }

    private void flushStack() {
        if (pending.isEmpty()) return;
        ItemStack stack = pending;
        pending = ItemStack.EMPTY;
        insert(stack);
        if (!stack.isEmpty()) retain(stack, false);
    }

    private void insert(ItemStack stack) {
        if (!player.isAlive() || world != player.serverLevel()) return;
        int max = Math.max(1, Math.min(stack.getMaxStackSize(), player.getInventory().getMaxStackSize()));
        while (stack.getCount() > max) {
            ItemStack part = stack.split(max);
            insertStack(part);
            if (!part.isEmpty()) {
                stack.grow(part.getCount());
                return;
            }
        }
        insertStack(stack);
    }

    private void insertStack(ItemStack stack) {
        var entity = new ItemEntity(world, player.getX(), player.getY(), player.getZ(), stack);
        entity.setNoPickUpDelay();
        int before = stack.getCount();
        ItemStack picked = stack.copy();
        int result = ForgeEventFactory.onItemPickup(entity, player);
        if (result == 0 && !stack.isEmpty()) insertInventory(stack);
        int moved = before - stack.getCount();
        if (moved > 0) {
            picked.setCount(moved);
            ForgeEventFactory.firePlayerItemPickupEvent(player, entity, picked);
            player.awardStat(Stats.ITEM_PICKED_UP.get(picked.getItem()), moved);
            player.onItemPickup(entity);
        }
    }

    private void insertInventory(ItemStack stack) {
        if (!player.getMainHandItem().isEmpty()) {
            player.getInventory().add(stack);
            return;
        }
        while (!stack.isEmpty()) {
            int slot = player.getInventory().getSlotWithRemainingSpace(stack);
            if (slot < 0) {
                for (int i = 0; i < player.getInventory().items.size(); i++) {
                    if (i != player.getInventory().selected && player.getInventory().items.get(i).isEmpty()) {
                        slot = i;
                        break;
                    }
                }
            }
            if (slot < 0) {
                player.getInventory().add(stack);
                return;
            }
            if (!player.getInventory().add(slot, stack)) return;
        }
    }

    boolean blocked() {
        return !entities && !remainder.isEmpty();
    }

    int deliveries() {
        return entities ? remainder.size() : pending.isEmpty() ? 0 : 1;
    }

    void flush() {
        flushStack();
        if (entities) release();
    }

    void retry(TickBudget.Slice slice) {
        if (index != null) index.clear();
        while (!remainder.isEmpty() && slice.available()) {
            ItemStack stack = remainder.get(remainder.size() - 1);
            insert(stack);
            if (!stack.isEmpty()) return;
            remainder.remove(remainder.size() - 1);
        }
    }

    void release() {
        rememberFeet();
        if (!pending.isEmpty()) {
            retain(pending, false);
            pending = ItemStack.EMPTY;
        }
        for (int i = 0; i < remainder.size(); i++) {
            ItemStack stack = remainder.get(i);
            if (stack.getCount() > Math.min(64, stack.getMaxStackSize())) {
                world.addFreshEntity(new BulkDrop(world, x, y, z, stack));
            } else {
                ItemEntity drop = new ItemEntity(world, x, y, z, stack, 0, 0, 0);
                drop.setDefaultPickUpDelay();
                world.addFreshEntity(drop);
            }
        }
        remainder.clear();
        if (index != null) index.clear();
    }
}
