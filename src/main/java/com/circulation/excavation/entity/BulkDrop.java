package com.circulation.excavation.entity;

import org.jetbrains.annotations.NotNull;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.stats.StatList;
import net.minecraft.stats.StatBase;
import net.minecraft.world.World;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.fml.common.FMLCommonHandler;

public final class BulkDrop extends EntityItem {
    private static final DataParameter<Integer> TOTAL = EntityDataManager.createKey(BulkDrop.class, DataSerializers.VARINT);

    @SuppressWarnings("unused")
    public BulkDrop(World world) {
        super(world);
    }

    public BulkDrop(World world, double x, double y, double z, ItemStack stack) {
        super(world, x, y, z, stack);
        motionX = motionY = motionZ = 0;
        setDefaultPickupDelay();
    }

    private static int visibleLimit(ItemStack stack) {
        return Math.min(64, Math.max(1, stack.getMaxStackSize()));
    }

    @Override
    protected void entityInit() {
        super.entityInit();
        dataManager.register(TOTAL, 0);
    }

    @Override
    public void setItem(ItemStack stack) {
        int count = stack.getCount();
        dataManager.set(TOTAL, count);
        int cap = count == 0 ? 0 : visibleLimit(stack);
        if (count > cap) {
            stack = stack.copy();
            stack.setCount(cap);
        }
        super.setItem(stack);
    }

    public int total() {
        return dataManager.get(TOTAL);
    }

    @Override
    public void searchForOtherItemsNearby() {
    }

    @Override
    public void writeEntityToNBT(@NotNull NBTTagCompound tag) {
        super.writeEntityToNBT(tag);
        tag.setInteger("Quantity", total());
    }

    @Override
    public void readEntityFromNBT(@NotNull NBTTagCompound tag) {
        super.readEntityFromNBT(tag);
        if (!isDead && tag.hasKey("Quantity", 3)) {
            int amount = tag.getInteger("Quantity");
            if (amount <= 0) setDead();
            else dataManager.set(TOTAL, amount);
        }
    }

    @Override
    public void onCollideWithPlayer(@NotNull EntityPlayer player) {
        if (world.isRemote || cannotPickup() || isDead || getItem().isEmpty()) return;
        if (getOwner() != null && lifespan - age > 200 && !getOwner().equals(player.getName())) return;
        int remaining = total();
        if (remaining == getItem().getCount()) {
            super.onCollideWithPlayer(player);
            int left = isDead ? 0 : getItem().getCount();
            if (remaining != left) {
                dataManager.set(TOTAL, left);
                if (!isDead) super.setItem(getItem());
            }
            return;
        }
        ItemStack template = getItem().copy();
        Item item = template.getItem();
        int cap = visibleLimit(template);
        int accepted = 0;
        while (remaining > 0 && !isDead) {
            ItemStack visible = getItem();
            int offered = visible.getCount();
            int result = ForgeEventFactory.onItemPickup(this, player);
            int moved = offered - getItem().getCount();
            if (result < 0 && moved == 0) break;
            if (result == 0 && !getItem().isEmpty()) player.inventory.addItemStackToInventory(getItem());
            moved = Math.min(remaining, offered - getItem().getCount());
            if (moved <= 0) break;
            remaining -= moved;
            accepted += moved;
            ItemStack picked = remaining == 0 ? template : template.copy();
            picked.setCount(moved);
            FMLCommonHandler.instance().firePlayerItemPickupEvent(player, this, picked);
            if (remaining > 0) {
                if (result != 0 || getItem() != visible) {
                    template.setCount(remaining);
                    setItem(template);
                    break;
                }
                visible.setCount(Math.min(remaining, cap));
                dataManager.set(TOTAL, remaining);
                super.setItem(visible);
            }
            if (result != 0 || moved < offered || player.isCreative()) break;
        }
        if (accepted == 0) return;
        StatBase pickedUp = StatList.getObjectsPickedUpStats(item);
        if (pickedUp != null) player.addStat(pickedUp, accepted);
        if (remaining == 0) {
            dataManager.set(TOTAL, 0);
            player.onItemPickup(this, accepted);
            setDead();
        }
    }
}
