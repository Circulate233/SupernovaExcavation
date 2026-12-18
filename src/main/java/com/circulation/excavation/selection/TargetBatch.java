package com.circulation.excavation.selection;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;

public final class TargetBatch {
    public static final int CAPACITY = 8192;
    private long[] positions = new long[64];
    private BlockState[] states = new BlockState[64];
    private int start, end;
    private boolean exhausted;

    public int size() {
        return end - start;
    }

    public boolean exhausted() {
        return exhausted;
    }

    public void scan(Traversal search, int limit, long deadline, long idleDeadline) {
        limit = Math.min(CAPACITY, limit);
        if (exhausted || size() >= limit) return;
        if (start == end) start = end = 0;
        else if (start != 0) {
            int length = size();
            System.arraycopy(positions, start, positions, 0, length);
            System.arraycopy(states, start, states, 0, length);
            Arrays.fill(states, length, end, null);
            start = 0;
            end = length;
        }
        int steps = 0;
        int interval = search.expensive() ? 3 : 31;
        while (end < limit) {
            Traversal.Step step = search.next();
            if (step == Traversal.Step.END) {
                exhausted = true;
                break;
            }
            if (step == Traversal.Step.TARGET) {
                if (end == positions.length) {
                    positions = Arrays.copyOf(positions, end << 1);
                    states = Arrays.copyOf(states, end << 1);
                }
                positions[end] = search.position.asLong();
                states[end++] = search.state;
            }
            if ((++steps & interval) == 0 && System.nanoTime() - (end == 0 ? idleDeadline : deadline) >= 0) break;
        }
        if (search.atLimit()) exhausted = true;
    }

    public BlockState state() {
        return states[start];
    }

    public BlockPos remove() {
        states[start] = null;
        return BlockPos.of(positions[start++]);
    }

    public void clear() {
        Arrays.fill(states, start, end, null);
        start = end = 0;
        exhausted = false;
    }
}
