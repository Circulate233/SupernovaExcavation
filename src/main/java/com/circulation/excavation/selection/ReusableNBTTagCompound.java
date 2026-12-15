package com.circulation.excavation.selection;

import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagByte;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagFloat;
import net.minecraft.nbt.NBTTagInt;
import net.minecraft.nbt.NBTTagLong;
import net.minecraft.nbt.NBTTagShort;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.tileentity.TileEntity;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;

final class ReusableNBTTagCompound extends NBTTagCompound {
    private static final ThreadLocal<ArrayDeque<ReusableNBTTagCompound>> FREE =
        ThreadLocal.withInitial(() -> new ArrayDeque<>(4));
    private final NBTTagInt[] integers = new NBTTagInt[64];
    private NBTTagCompound expected;

    private ReusableNBTTagCompound() {
    }

    static void release() {
        FREE.remove();
    }

    static NBTTagCompound snapshot(TileEntity tile) {
        NBTTagCompound tag = tile.writeToNBT(new NBTTagCompound());
        stripPosition(tag);
        return tag;
    }

    private static void stripPosition(NBTTagCompound tag) {
        tag.removeTag("x");
        tag.removeTag("y");
        tag.removeTag("z");
    }

    static boolean matches(TileEntity tile, NBTTagCompound expected) {
        ArrayDeque<ReusableNBTTagCompound> pool = FREE.get();
        ReusableNBTTagCompound tag = pool.pollLast();
        if (tag == null) tag = new ReusableNBTTagCompound();
        tag.expected = expected;
        try {
            NBTTagCompound result = tile.writeToNBT(tag);
            if (result != tag) result = result.copy();
            stripPosition(result);
            return expected.equals(result);
        } finally {
            tag.expected = null;
            boolean retain = tag.getSize() <= 128 && pool.size() < 4;
            tag.getKeySet().clear();
            if (retain) pool.addLast(tag);
        }
    }

    @Override
    public void setInteger(@NotNull String key, int value) {
        int slot = value & 63;
        NBTTagInt cached = integers[slot];
        if (cached == null || cached.getInt() != value) integers[slot] = cached = new NBTTagInt(value);
        setTag(key, cached);
    }

    @Override
    public void setByte(@NotNull String key, byte value) {
        NBTBase old = expected.getTag(key);
        if (old instanceof NBTTagByte tag && tag.getByte() == value) setTag(key, old);
        else super.setByte(key, value);
    }

    @Override
    public void setShort(@NotNull String key, short value) {
        NBTBase old = expected.getTag(key);
        if (old instanceof NBTTagShort tag && tag.getShort() == value) setTag(key, old);
        else super.setShort(key, value);
    }

    @Override
    public void setLong(@NotNull String key, long value) {
        NBTBase old = expected.getTag(key);
        if (old instanceof NBTTagLong tag && tag.getLong() == value) setTag(key, old);
        else super.setLong(key, value);
    }

    @Override
    public void setString(@NotNull String key, @NotNull String value) {
        NBTBase old = expected.getTag(key);
        if (old instanceof NBTTagString tag && tag.getString().equals(value)) setTag(key, old);
        else super.setString(key, value);
    }

    @Override
    public void setFloat(@NotNull String key, float value) {
        NBTBase old = expected.getTag(key);
        if (old instanceof NBTTagFloat tag && !Float.isNaN(value) && Float.floatToRawIntBits(tag.getFloat()) == Float.floatToRawIntBits(value))
            setTag(key, old);
        else super.setFloat(key, value);
    }

    @Override
    public void setDouble(@NotNull String key, double value) {
        NBTBase old = expected.getTag(key);
        if (old instanceof NBTTagDouble tag && !Double.isNaN(value) && Double.doubleToRawLongBits(tag.getDouble()) == Double.doubleToRawLongBits(value))
            setTag(key, old);
        else super.setDouble(key, value);
    }
}
