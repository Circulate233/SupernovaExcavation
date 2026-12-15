package com.circulation.excavation.server;

import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.List;
import java.util.function.LongSupplier;

final class TickBudget {
    private final LongSupplier nanoTime;
    private final IntArrayList eligible = new IntArrayList();
    private int nextStart;

    TickBudget(LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
    }

    <T> void run(long tickStart, long budgetNanos, List<T> runnable, Work<T> work) {
        int count = runnable.size();
        long deadline = tickStart + budgetNanos;
        if (count <= 1) {
            nextStart = 0;
            if (count == 0) return;
            T task = runnable.get(0);
            Slice slice = new Slice(nanoTime, deadline);
            while (slice.available()) {
                if (!work.run(task, slice)) return;
            }
            return;
        }
        int index = nextStart % count;
        nextStart = (index + 1) % count;
        eligible.clear();
        for (int i = 0; i < count; i++) {
            eligible.add(index);
            if (++index == count) index = 0;
        }
        while (count > 0) {
            long now = nanoTime.getAsLong();
            long remaining = deadline - now;
            if (remaining <= 0) return;
            long share = Math.max(1L, remaining / count);
            int again = 0;
            for (int i = 0; i < count; i++) {
                long allowance = Math.min(share, deadline - now);
                if (allowance <= 0) return;
                index = eligible.getInt(i);
                if (work.run(runnable.get(index), new Slice(nanoTime, now + allowance))) eligible.set(again++, index);
                now = nanoTime.getAsLong();
            }
            count = again;
        }
    }

    @FunctionalInterface
    interface Work<T> {
        boolean run(T task, Slice slice);
    }

    static final class Slice {
        private final LongSupplier nanoTime;
        private final long deadlineNanos;

        Slice(LongSupplier nanoTime, long deadlineNanos) {
            this.nanoTime = nanoTime;
            this.deadlineNanos = deadlineNanos;
        }

        boolean available() {
            return remaining() > 0;
        }

        long remaining() {
            return deadlineNanos - nanoTime.getAsLong();
        }
    }
}
