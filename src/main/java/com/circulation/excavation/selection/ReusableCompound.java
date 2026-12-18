package com.circulation.excavation.selection;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayDeque;

final class ReusableCompound extends CompoundTag {
    private static final MethodHandle WRITE = writer();
    private static final ThreadLocal<ArrayDeque<ReusableCompound>> FREE = ThreadLocal.withInitial(ArrayDeque::new);
    private CompoundTag expected;

    private static MethodHandle writer() {
        try {
            var lookup = MethodHandles.privateLookupIn(BlockEntity.class, MethodHandles.lookup());
            var signature = MethodType.methodType(void.class, CompoundTag.class);
            try {
                return lookup.findVirtual(BlockEntity.class, "saveAdditional", signature);
            } catch (NoSuchMethodException ignored) {
                return lookup.findVirtual(BlockEntity.class, "m_183515_", signature);
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    static void release() {
        FREE.remove();
    }

    static CompoundTag snapshot(BlockEntity tile) {
        CompoundTag tag = tile.saveWithoutMetadata();
        strip(tag);
        return tag;
    }

    private static void strip(CompoundTag tag) {
        tag.remove("x");
        tag.remove("y");
        tag.remove("z");
    }

    static boolean matches(BlockEntity tile, CompoundTag expected) {
        if (WRITE == null) return expected.equals(snapshot(tile));
        var pool = FREE.get();
        ReusableCompound root = pool.pollLast();
        if (root == null) root = new ReusableCompound();
        root.expected = expected;
        try {
            WRITE.invokeExact(tile, (CompoundTag) root);
            strip(root);
            return expected.equals(root);
        } catch (Error error) {
            throw error;
        } catch (Throwable incompatible) {
            return expected.equals(snapshot(tile));
        } finally {
            root.expected = null;
            boolean retain = root.size() <= 128 && pool.size() < 4;
            root.getAllKeys().clear();
            if (retain) pool.addLast(root);
        }
    }

    @Override
    public void putInt(String key, int value) {
        if (expected.get(key) instanceof IntTag tag && tag.getAsInt() == value) put(key, tag);
        else super.putInt(key, value);
    }

    @Override
    public void putLong(String key, long value) {
        if (expected.get(key) instanceof LongTag tag && tag.getAsLong() == value) put(key, tag);
        else super.putLong(key, value);
    }

    @Override
    public void putFloat(String key, float value) {
        if (expected.get(key) instanceof FloatTag tag && Float.compare(tag.getAsFloat(), value) == 0) put(key, tag);
        else super.putFloat(key, value);
    }

    @Override
    public void putDouble(String key, double value) {
        if (expected.get(key) instanceof DoubleTag tag && Double.compare(tag.getAsDouble(), value) == 0) put(key, tag);
        else super.putDouble(key, value);
    }

    @Override
    public void putString(String key, String value) {
        if (expected.get(key) instanceof StringTag tag && tag.getAsString().equals(value)) put(key, tag);
        else super.putString(key, value);
    }
}
