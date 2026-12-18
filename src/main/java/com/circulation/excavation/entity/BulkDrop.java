package com.circulation.excavation.entity;

import com.circulation.excavation.SupernovaExcavation;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class BulkDrop extends ItemEntity {
    private static final int MAX_SAVED_COUNT = 99;
    public static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, SupernovaExcavation.ID);
    public static final DeferredHolder<EntityType<?>, EntityType<BulkDrop>> TYPE = TYPES.register("bulk_drop", () ->
        EntityType.Builder.<BulkDrop>of(BulkDrop::new, MobCategory.MISC).sized(0.25F, 0.25F)
            .clientTrackingRange(6).updateInterval(20).build(SupernovaExcavation.ID + ":bulk_drop"));

    private ItemStack reserve = ItemStack.EMPTY;

    public BulkDrop(EntityType<? extends ItemEntity> type, Level level) {
        super(type, level);
    }

    public static ItemEntity create(Level level, double x, double y, double z, ItemStack stack) {
        ItemEntity drop = stack.getCount() > limit(stack) ? new BulkDrop(level, x, y, z, stack)
            : new ItemEntity(level, x, y, z, stack, 0, 0, 0);
        drop.setDefaultPickUpDelay();
        return drop;
    }

    private BulkDrop(Level level, double x, double y, double z, ItemStack stack) {
        this(TYPE.get(), level);
        setPos(x, y, z);
        setItem(stack);
        lifespan = stack.getEntityLifespan(level);
    }

    private static int limit(ItemStack stack) {
        return Math.clamp(stack.getMaxStackSize(), 1, MAX_SAVED_COUNT);
    }

    public int total() {
        return getItem().getCount() + reserve.getCount();
    }

    @Override
    public void setItem(ItemStack stack) {
        if (!stack.isEmpty()) {
            int limit = limit(stack);
            if (stack.getCount() > limit) {
                reserve = stack.copyWithCount(stack.getCount() - limit);
                stack = stack.copyWithCount(limit);
            } else if (!reserve.isEmpty() && ItemStack.isSameItemSameComponents(stack, reserve)) {
                int moved = Math.min(limit - stack.getCount(), reserve.getCount());
                stack.grow(moved);
                reserve.shrink(moved);
            } else {
                reserve = ItemStack.EMPTY;
            }
        }
        super.setItem(stack);
    }

    @Override
    public void remove(RemovalReason reason) {
        if (reason == RemovalReason.DISCARDED && getItem().isEmpty() && !reserve.isEmpty()) {
            super.setItem(reserve.split(limit(reserve)));
            return;
        }
        super.remove(reason);
    }

    @Override
    public void playerTouch(Player player) {
        if (reserve.isEmpty() || level().isClientSide) {
            super.playerTouch(player);
            return;
        }
        ItemStack stack = getItem();
        ItemStack stored = reserve;
        reserve = ItemStack.EMPTY;
        stack.grow(stored.getCount());
        try {
            super.playerTouch(player);
        } finally {
            if (!isRemoved() && getItem() == stack && !stack.isEmpty()) {
                int limit = limit(stack);
                if (stack.getCount() > limit) {
                    int extra = stack.getCount() - limit;
                    if (ItemStack.isSameItemSameComponents(stack, stored)) stored.setCount(extra);
                    else stored = stack.copyWithCount(extra);
                    stack.setCount(limit);
                    reserve = stored;
                }
            }
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        ItemStack stack = getItem();
        int count = stack.getCount();
        if (count > MAX_SAVED_COUNT) stack.setCount(1);
        try {
            super.addAdditionalSaveData(tag);
            if (count > MAX_SAVED_COUNT || !reserve.isEmpty()) tag.putInt("Quantity", count + reserve.getCount());
        } finally {
            if (count > MAX_SAVED_COUNT) stack.setCount(count);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        reserve = ItemStack.EMPTY;
        super.readAdditionalSaveData(tag);
        if (!getItem().isEmpty() && tag.contains("Quantity", 3)) {
            reserve = ItemStack.EMPTY;
            setItem(getItem().copyWithCount(tag.getInt("Quantity")));
            if (getItem().isEmpty()) discard();
        }
    }
}
