package com.circulation.excavation.world;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.function.BiConsumer;

public final class Sections {
    private final Long2ObjectOpenHashMap<long[]> sections = new Long2ObjectOpenHashMap<>();
    private long last = Long.MIN_VALUE;
    private long[] bits;

    public static long key(int x, int y, int z) {
        return ((long) (x >> 4) & 0x3ffffffL) << 38
            | ((long) (y >> 4) & 4095L) << 26 | (z >> 4) & 0x3ffffffL;
    }

    public static int local(int x, int y, int z) {
        return ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
    }

    public boolean visit(int x, int y, int z) {
        return visitRun(x, y, z, 1) == 0;
    }

    public int visitRun(int x, int y, int z, int length) {
        return visitRun(x, y, z, length, 0);
    }

    public int visitRun(int x, int y, int z, int length, long rejected) {
        long key = key(x, y, z);
        if (key != last || bits == null) {
            bits = sections.get(key);
            if (bits == null) sections.put(key, bits = new long[64]);
            last = key;
        }
        int index = local(x, y, z);
        long mask = 1L << index;
        int word = index >>> 6;
        long seen = bits[word];
        if (((seen | rejected) & mask) == 0) {
            bits[word] = seen | mask;
            return 0;
        }
        int consecutive = Long.numberOfTrailingZeros(~(seen | rejected) >>> index);
        int skipped = Math.min(Math.min(length, 16 - (x & 15)), consecutive);
        if (rejected != 0) bits[word] = seen | ((1L << skipped) - 1) << index;
        return skipped;
    }

    public boolean contains(int x, int y, int z) {
        long key = key(x, y, z);
        long[] data = key == last ? bits : sections.get(key);
        int index = local(x, y, z);
        return data != null && (data[index >>> 6] & (1L << index)) != 0;
    }

    public Sections snapshot() {
        Sections copy = new Sections();
        for (Long2ObjectMap.Entry<long[]> entry : sections.long2ObjectEntrySet())
            copy.sections.put(entry.getLongKey(), entry.getValue().clone());
        return copy;
    }

    public boolean hasSection(int x, int y, int z) {
        return sections.containsKey(key(x, y, z));
    }

    public void forEach(BiConsumer<Long, long[]> action) {
        sections.forEach(action);
    }

    public boolean intersects(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        long count = (long) ((maxX >> 4) - (minX >> 4) + 1) * ((maxY >> 4) - (minY >> 4) + 1)
            * ((maxZ >> 4) - (minZ >> 4) + 1);
        if (count > 512) return true;
        for (int x = minX >> 4; x <= maxX >> 4; x++)
            for (int y = minY >> 4; y <= maxY >> 4; y++)
                for (int z = minZ >> 4; z <= maxZ >> 4; z++)
                    if (hasSection(x << 4, y << 4, z << 4)) return true;
        return false;
    }
}
