package com.circulation.excavation.entity;

import com.circulation.excavation.SupernovaExcavation;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Set;

public final class BulkDrop extends ItemEntity {
    private static final StackWalker CALLER = StackWalker.getInstance(Set.of(
        StackWalker.Option.RETAIN_CLASS_REFERENCE, StackWalker.Option.DROP_METHOD_INFO));
    public static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, SupernovaExcavation.ID);
    public static final DeferredHolder<EntityType<?>, EntityType<BulkDrop>> TYPE = TYPES.register("bulk_drop", () ->
        EntityType.Builder.<BulkDrop>of(BulkDrop::new, MobCategory.MISC).sized(0.25F, 0.25F)
            .clientTrackingRange(6).updateInterval(20).build(ResourceKey.create(Registries.ENTITY_TYPE, SupernovaExcavation.id("bulk_drop"))));

    private boolean keepHopperRemainder;

    public BulkDrop(EntityType<? extends ItemEntity> type, Level level) {
        super(type, level);
    }

    public BulkDrop(Level level, double x, double y, double z, ItemStack stack) {
        this(TYPE.get(), level);
        setPos(x, y, z);
        setItem(stack);
        lifespan = stack.getEntityLifespan(level);
        setDefaultPickUpDelay();
    }

    private int hopperLimit(ItemStack stack) {
        if (stack.getCount() <= 1 || level().isClientSide()) return Integer.MAX_VALUE;
        return Math.min(Item.ABSOLUTE_MAX_STACK_SIZE, stack.getMaxStackSize());
    }

    @Override
    public ItemStack getItem() {
        ItemStack stack = super.getItem();
        int limit = hopperLimit(stack);
        return stack.getCount() > limit && CALLER.getCallerClass() == HopperBlockEntity.class
            ? stack.copyWithCount(limit) : stack;
    }

    @Override
    public void setItem(ItemStack stack) {
        ItemStack current = super.getItem();
        int limit = hopperLimit(current);
        if (current.getCount() > limit && CALLER.getCallerClass() == HopperBlockEntity.class) {
            int moved = limit - stack.getCount();
            if (moved > 0) super.setItem(current.copyWithCount(current.getCount() - moved));
            keepHopperRemainder = stack.isEmpty();
            return;
        }
        super.setItem(stack);
    }

    @Override
    public void remove(RemovalReason reason) {
        if (reason == RemovalReason.DISCARDED && keepHopperRemainder) {
            keepHopperRemainder = false;
            return;
        }
        super.remove(reason);
    }

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        ItemStack stack = getItem();
        int count = stack.getCount();
        if (count <= Item.ABSOLUTE_MAX_STACK_SIZE) {
            super.addAdditionalSaveData(output);
            return;
        }
        stack.setCount(1);
        try {
            super.addAdditionalSaveData(output);
            output.putInt("Quantity", count);
        } finally {
            stack.setCount(count);
        }
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        ItemStack stack = getItem();
        int count = input.getIntOr("Quantity", stack.getCount());
        if (!stack.isEmpty() && count > 0) stack.setCount(count);
    }
}
