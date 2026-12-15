package com.circulation.excavation.server;

import com.circulation.excavation.entity.BulkDrop;
import it.unimi.dsi.fastutil.Hash;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenCustomHashSet;
import net.minecraft.block.Block;
import net.minecraft.block.BlockOre;
import net.minecraft.block.BlockRedstoneOre;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.NonNullList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

public final class Drops {
    private static final ThreadLocal<Drops> ACTIVE = new ThreadLocal<>();
    private static final Hash.Strategy<ItemStack> STACKS = new Hash.Strategy<>() {
        @Override
        public int hashCode(ItemStack item) {
            if (item == null) return 0;
            int key = 31 * System.identityHashCode(item.getItem()) + item.getItemDamage();
            NBTTagCompound tag = item.getTagCompound();
            return tag == null ? key : key * 31 + tag.hashCode();
        }

        @Override
        public boolean equals(ItemStack left, ItemStack right) {
            return left == right || left != null && right != null && same(left, right);
        }
    };
    private final EntityPlayerMP player;
    private final World world;
    private final boolean entities;
    private final NonNullList<ItemStack> captured = NonNullList.create();
    private final ObjectArrayList<ItemStack> remainder = new ObjectArrayList<>();
    private ObjectOpenCustomHashSet<ItemStack> index;
    private ItemStack pending = ItemStack.EMPTY;
    private int capacity;
    private Drops previous;
    private int xp;
    private double x, y, z;

    Drops(EntityPlayerMP player, boolean entities) {
        this.player = player;
        this.world = player.world;
        this.entities = entities;
        rememberFeet();
    }

    public static void giveContainer(EntityPlayerMP player, ItemStack stack) {
        Drops active = ACTIVE.get();
        if (active != null && active.player == player) active.collect(stack, false);
        else if (!player.inventory.addItemStackToInventory(stack)) player.dropItem(stack, false);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void capture(EntityJoinWorldEvent event) {
        if (event.getWorld().isRemote) return;
        Drops active = ACTIVE.get();
        if (active == null || active.world != event.getWorld()) return;
        if (event.getEntity() instanceof EntityItem drop) {
            if (drop instanceof BulkDrop) return;
            event.setCanceled(true);
            active.collect(drop.getItem(), true);
        } else if (event.getEntity() instanceof EntityXPOrb orb) {
            event.setCanceled(true);
            active.xp += orb.getXpValue();
        }
    }

    static boolean standardLoot(IBlockState state) {
        Class<?> type = state.getBlock().getClass();
        return type == BlockOre.class || type == BlockRedstoneOre.class || Placement.isStatic(state);
    }

    static boolean same(ItemStack a, ItemStack b) {
        return a.getItem() == b.getItem() && a.getItemDamage() == b.getItemDamage()
            && ItemStack.areItemStackTagsEqual(a, b);
    }

    void rememberFeet() {
        if (player.world == world) {
            x = player.posX;
            y = player.posY;
            z = player.posZ;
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

    void harvest(BlockPos pos, IBlockState state, TileEntity tile, ItemStack tool) {
        Block block = state.getBlock();
        if (tile != null || Block.captureDrops.get() || !standardLoot(state)) {
            block.harvestBlock(world, player, pos, state, tile, tool);
            return;
        }
        NonNullList<ItemStack> outer = Block.capturedDrops.get();
        Block.capturedDrops.set(captured);
        Block.captureDrops.set(true);
        try {
            block.harvestBlock(world, player, pos, state, null, tool);
        } finally {
            Block.captureDrops.set(false);
            Block.capturedDrops.set(outer);
            try {
                for (int i = 0; i < captured.size(); i++) collect(captured.get(i), false);
            } finally {
                captured.clear();
            }
        }
    }

    private void retain(ItemStack stack, boolean borrowed) {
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
            int slot = player.inventory.storeItemStack(stack);
            int max = Math.min(stack.getMaxStackSize(), player.inventory.getInventoryStackLimit());
            capacity = slot >= 0 ? max - player.inventory.getStackInSlot(slot).getCount()
                : player.inventory.getFirstEmptyStack() >= 0 ? max : 0;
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
        if (!player.isEntityAlive() || world != player.world) return;
        int max = Math.max(1, Math.min(stack.getMaxStackSize(), player.inventory.getInventoryStackLimit()));
        while (stack.getCount() > max) {
            ItemStack part = stack.splitStack(max);
            insertStack(part);
            if (!part.isEmpty()) {
                stack.grow(part.getCount());
                return;
            }
        }
        insertStack(stack);
    }

    private void insertStack(ItemStack stack) {
        if (!player.getHeldItemMainhand().isEmpty()) {
            player.inventory.addItemStackToInventory(stack);
            return;
        }
        while (!stack.isEmpty()) {
            int slot = player.inventory.storeItemStack(stack);
            if (slot < 0) {
                for (int i = 0; i < player.inventory.mainInventory.size(); i++) {
                    if (i != player.inventory.currentItem && player.inventory.mainInventory.get(i).isEmpty()) {
                        slot = i;
                        break;
                    }
                }
            }
            if (slot < 0) {
                player.inventory.addItemStackToInventory(stack);
                return;
            }
            if (!player.inventory.add(slot, stack)) return;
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
            world.spawnEntity(new BulkDrop(world, x, y, z, remainder.get(i)));
        }
        remainder.clear();
        if (index != null) index.clear();
    }
}
