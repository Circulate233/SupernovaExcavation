package com.circulation.excavation.server;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

final class PlacementOrder {
    private final History history;
    private final int[] next;
    private final int[] levels;
    private final Long2ObjectLinkedOpenHashMap<Columns> regions = new Long2ObjectLinkedOpenHashMap<>();
    private Columns writing;
    private int indexed;
    private int height;
    private int dynamic;
    private int lastDynamic;
    private int current;

    PlacementOrder(History history) {
        this.history = history;
        next = new int[history.size()];
        levels = new int[history.maxY - history.minY + 1];
    }

    boolean prepare(TickBudget.Slice slice) {
        while (indexed < next.length) {
            if ((indexed & 31) == 0 && !slice.available()) return false;
            int y = BlockPos.getY(history.packedPosition(indexed)) - history.minY;
            next[indexed] = levels[y];
            levels[y] = ++indexed;
        }
        int steps = 0;
        while (height < levels.length) {
            if ((steps++ & 31) == 0 && !slice.available()) return false;
            int node = levels[height];
            if (node == 0) {
                height++;
                continue;
            }
            int index = node - 1;
            levels[height] = next[index];
            if (Placement.isStatic(history.state(index))) {
                long pos = history.packedPosition(index);
                int x = BlockPos.getX(pos), z = BlockPos.getZ(pos);
                long key = ChunkPos.asLong(x >> 3, z >> 3);
                Columns columns = regions.get(key);
                if (columns == null) {
                    columns = new Columns();
                    regions.put(key, columns);
                }
                int cell = (z & 7) << 3 | (x & 7);
                next[index] = columns.top[cell];
                columns.top[cell] = node;
                columns.occupied |= 1L << cell;
            } else {
                next[index] = 0;
                if (lastDynamic == 0) dynamic = node;
                else next[lastDynamic - 1] = node;
                lastDynamic = node;
            }
        }
        return true;
    }

    int poll() {
        if (current == 0) {
            if (writing == null && !regions.isEmpty()) writing = regions.removeFirst();
            if (writing != null) {
                current = writing.top[Long.numberOfTrailingZeros(writing.occupied)];
                writing.occupied &= writing.occupied - 1;
                if (writing.occupied == 0) writing = null;
            } else {
                current = dynamic;
                dynamic = 0;
            }
        }
        if (current == 0) return -1;
        int index = current - 1;
        current = next[index];
        return index;
    }

    private static final class Columns {
        final int[] top = new int[64];
        long occupied;
    }
}
