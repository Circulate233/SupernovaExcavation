package com.circulation.excavation.selection;

import com.circulation.excavation.world.Sections;
import com.circulation.excavation.world.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Arrays;
import java.util.function.Predicate;

final class SectionScan {
    private final WorldAccess access;
    private final Predicate<BlockState> candidate;
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private long last = Long.MIN_VALUE;
    private final long[] keys = new long[8];
    private final LevelChunkSection[] sections = new LevelChunkSection[8];
    private LevelChunkSection current;

    SectionScan(WorldAccess access, MatchSnapshot match) {
        this.access = access;
        reset();
        candidate = state -> !state.isAir() && (match == null || match.candidate(state));
    }

    void reset() {
        last = Long.MIN_VALUE;
        Arrays.fill(keys, Long.MIN_VALUE);
    }

    long rejected(int x, int y, int z) {
        long key = Sections.key(x, y, z);
        if (last != key) {
            last = key;
            int slot = (x >>> 4 & 1) | (y >>> 3 & 2) | (z >>> 2 & 4);
            if (keys[slot] != key) {
                LevelChunk chunk = access.chunk(probe.set(x, y, z));
                LevelChunkSection section = chunk == null ? null : chunk.getSection(chunk.getSectionIndex(y));
                sections[slot] = section != null && !section.hasOnlyAir() && section.maybeHas(candidate) ? section : null;
                keys[slot] = key;
            }
            current = sections[slot];
        }
        if (current == null) return -1L;
        return candidate.test(current.getBlockState(x & 15, y & 15, z & 15)) ? 0 : 1L << Sections.local(x, y, z);
    }
}
