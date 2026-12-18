package com.circulation.excavation.selection;

import net.minecraft.core.BlockPos;

import java.util.Arrays;

final class DistanceQueue {
    private static final int SIDE = 32;
    private static final int LIMIT = SIDE * SIDE;
    private static final short[] RANK = new short[SIDE * SIDE * SIDE];
    private static final int[] OFFSETS = orderedOffsets(SIDE - 1);

    static {
        for (int rank = 0; rank < OFFSETS.length; rank++) {
            int offset = OFFSETS[rank];
            int x = offset >>> 16 & 255, y = offset >>> 8 & 255, z = offset & 255;
            if (x * x + y * y + z * z >= LIMIT) break;
            RANK[x * LIMIT + y * SIDE + z] = (short) rank;
        }
    }

    private final BlockPos center;
    private long[] local = new long[1];
    private int size;
    private int first = Integer.MAX_VALUE;
    private Distant distant;

    DistanceQueue(BlockPos center) {
        this.center = center;
    }

    static int[] orderedOffsets(int radius) {
        int side = radius + 1;
        int[] offsets = new int[side * side * side];
        int[] starts = new int[3 * radius * radius + 2];
        for (int x = 0; x <= radius; x++)
            for (int y = 0; y <= radius; y++)
                for (int z = 0; z <= radius; z++) starts[x * x + y * y + z * z + 1]++;
        for (int i = 1; i < starts.length; i++) starts[i] += starts[i - 1];
        for (int x = 0; x <= radius; x++) {
            for (int y = 0; y <= radius; y++) {
                int xy = (x == 0 ? 0x55 : 0xff) & (y == 0 ? 0x33 : 0xff);
                for (int z = 0; z <= radius; z++) {
                    int octants = z == 0 ? xy & 0x0f : xy;
                    int rank = starts[x * x + y * y + z * z]++;
                    offsets[rank] = octants << 24 | x << 16 | y << 8 | z;
                }
            }
        }
        return offsets;
    }

    long offerLocal(BlockPos pos) {
        int dx = pos.getX() - center.getX(), dy = pos.getY() - center.getY(), dz = pos.getZ() - center.getZ();
        long squared = (long) dx * dx + (long) dy * dy + (long) dz * dz;
        if (squared >= LIMIT) return squared;
        int offset = Math.abs(dx) * LIMIT + Math.abs(dy) * SIDE + Math.abs(dz);
        int octant = (dx < 0 ? 1 : 0) | (dy < 0 ? 2 : 0) | (dz < 0 ? 4 : 0);
        int index = RANK[offset] * 8 + octant;
        int word = index >>> 6;
        if (word >= local.length) local = Arrays.copyOf(local, Math.max(word + 1, local.length << 1));
        first = Math.min(first, word);
        local[word] |= 1L << index;
        size++;
        return 0;
    }

    void offerDistant(BlockPos pos, long priority) {
        if (distant == null) distant = new Distant();
        distant.offer(pos, priority);
    }

    boolean poll(BlockPos.MutableBlockPos pos) {
        if (size == 0) return distant != null && distant.poll(pos);
        while (local[first] == 0) first++;
        long bits = local[first];
        int index = (first << 6) + Long.numberOfTrailingZeros(bits);
        local[first] = bits & (bits - 1);
        if (--size == 0) first = Integer.MAX_VALUE;
        int offset = OFFSETS[index >>> 3];
        int dx = offset >>> 16 & 255, dy = offset >>> 8 & 255, dz = offset & 255;
        pos.set(center.getX() + ((index & 1) == 0 ? dx : -dx),
            center.getY() + ((index & 2) == 0 ? dy : -dy),
            center.getZ() + ((index & 4) == 0 ? dz : -dz));
        return true;
    }

    private static final class Distant {
        private long[] distance = new long[32];
        private long[] coordinates = new long[32];
        private int size;

        void offer(BlockPos pos, long priority) {
            if (size == distance.length) {
                distance = Arrays.copyOf(distance, size * 2);
                coordinates = Arrays.copyOf(coordinates, size * 2);
            }
            int i = size++;
            while (i > 0) {
                int parent = (i - 1) >>> 1;
                if (distance[parent] <= priority) break;
                move(parent, i);
                i = parent;
            }
            distance[i] = priority;
            coordinates[i] = pos.asLong();
        }

        boolean poll(BlockPos.MutableBlockPos pos) {
            if (size == 0) return false;
            pos.set(BlockPos.of(coordinates[0]));
            if (--size == 0) return true;
            int i = 0;
            while (i < size / 2) {
                int child = i * 2 + 1;
                if (child + 1 < size && distance[child + 1] < distance[child]) child++;
                if (distance[size] <= distance[child]) break;
                move(child, i);
                i = child;
            }
            move(size, i);
            return true;
        }

        private void move(int from, int to) {
            distance[to] = distance[from];
            coordinates[to] = coordinates[from];
        }
    }
}
