package com.circulation.excavation.entity;

import com.circulation.excavation.SupernovaExcavation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class BulkDrop extends ItemEntity {
    public static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, SupernovaExcavation.ID);
    public static final RegistryObject<EntityType<BulkDrop>> TYPE = TYPES.register("bulk_drop", () ->
        EntityType.Builder.<BulkDrop>of(BulkDrop::new, MobCategory.MISC).sized(0.25F, 0.25F)
            .clientTrackingRange(6).updateInterval(20).build(SupernovaExcavation.ID + ":bulk_drop"));
    private static final StackWalker CALLER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private ItemStack oversized;
    private boolean ticking;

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

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    @Override
    public void tick() {
        ticking = true;
        try {
            super.tick();
        } finally {
            ticking = false;
        }
    }

    @Override
    protected void checkInsideBlocks() {
        boolean previous = ticking;
        ticking = false;
        try {
            super.checkInsideBlocks();
        } finally {
            ticking = previous;
        }
    }

    @Override
    public ItemStack getItem() {
        if (oversized == null) return super.getItem();
        if (!ticking && oversized.getCount() > super.getItem().getCount() && CALLER.getCallerClass() == HopperBlockEntity.class)
            return super.getItem();
        return oversized;
    }

    @Override
    public void setItem(ItemStack stack) {
        if (oversized != null && CALLER.getCallerClass() == HopperBlockEntity.class
            && oversized.getCount() > super.getItem().getCount()) {
            oversized.shrink(super.getItem().getCount() - stack.getCount());
            stack = oversized;
        }
        int limit = Math.min(64, stack.getMaxStackSize());
        oversized = stack.getCount() > limit ? stack : null;
        super.setItem(oversized == null ? stack : stack.copyWithCount(limit));
    }

    @Override
    public void remove(RemovalReason reason) {
        if (reason == RemovalReason.DISCARDED && oversized != null
            && oversized.getCount() > super.getItem().getCount()
            && CALLER.walk(frames -> frames.skip(2).findFirst()
                .map(frame -> frame.getDeclaringClass() == HopperBlockEntity.class).orElse(false))) {
            oversized.shrink(super.getItem().getCount());
            setItem(oversized);
            return;
        }
        super.remove(reason);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        int count = getItem().getCount();
        if (count > Byte.MAX_VALUE) {
            tag.getCompound("Item").putByte("Count", (byte) 1);
            tag.putInt("Quantity", count);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (!isRemoved() && tag.contains("Quantity", 3)) {
            int count = tag.getInt("Quantity");
            if (count <= 0) discard();
            else setItem(getItem().copyWithCount(count));
        }
    }
}
