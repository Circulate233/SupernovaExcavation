package com.circulation.excavation.selection;

import com.circulation.excavation.world.Sections;
import com.circulation.excavation.world.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.function.Predicate;

final class SectionScan {
    private final WorldAccess access;
    private final Predicate<BlockState> candidate;
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private final Window[] windows = new Window[64];

    SectionScan(WorldAccess access, MatchSnapshot match) {
        this.access = access;
        candidate = state -> !state.isAir() && (match == null || match.candidate(state));
    }

    void reset() {
        for (Window window : windows) {
            if (window != null) {
                window.key = Long.MIN_VALUE;
                window.section = null;
            }
        }
    }

    long rejected(int x, int y, int z) {
        int slot = (x >> 4 & 3) | (z >> 4 & 3) << 2 | (y >> 4 & 3) << 4;
        Window window = windows[slot];
        if (window == null) windows[slot] = window = new Window();
        long key = Sections.key(x, y, z);
        if (window.key != key) {
            LevelChunk chunk = access.chunk(probe.set(x, y, z));
            if (chunk == null) return -1L;
            if (chunk.getClass() != LevelChunk.class || access.world.isDebug()) return 0;
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
            window.key = key;
            window.ready = 0;
            window.section = section.hasOnlyAir() || !section.maybeHas(candidate) ? null : section;
        }
        if (window.section == null) return -1L;
        int word = Sections.local(x, y, z) >>> 6;
        if ((window.ready & (1L << word)) == 0) {
            long mask = 0;
            for (int i = 0; i < 64; i++) {
                BlockState state = window.section.getBlockState(i & 15, y & 15, (z & 12) + (i >> 4));
                if (!candidate.test(state)) mask |= 1L << i;
            }
            window.masks[word] = mask;
            window.ready |= 1L << word;
        }
        return window.masks[word];
    }

    private static final class Window {
        long key = Long.MIN_VALUE;
        long ready;
        LevelChunkSection section;
        final long[] masks = new long[64];
    }
}
