package com.circulation.excavation.server;

import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.selection.TargetBatch;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LightEngine;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.function.BiConsumer;

final class WorldBatch {
    private static final Heightmap.Types[] MAPS = {Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
        Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE};
    private final Reference2ObjectLinkedOpenHashMap<LevelChunk, Changes> chunks = new Reference2ObjectLinkedOpenHashMap<>();
    private final ArrayDeque<TargetBatch> buffers = new ArrayDeque<>();
    private final ArrayDeque<Page> pages = new ArrayDeque<>();

    private long pending;
    private long settlementStart;
    private long nanosPerBlock = 1500;

    TargetBatch acquireTargets() {
        return buffers.isEmpty() ? new TargetBatch() : buffers.pop();
    }

    void releaseTargets(TargetBatch targets) {
        targets.clear();
        buffers.push(targets);
    }

    void releaseBuffers() {
        buffers.clear();
        pages.clear();
    }

    boolean hasPending() {
        return !chunks.isEmpty();
    }

    long budgetTime() {
        return System.nanoTime() + pending * nanosPerBlock;
    }

    boolean write(LevelChunk chunk, BlockPos pos, BlockState expected, BlockState state) {
        int x = pos.getX() & 15, y = pos.getY(), z = pos.getZ() & 15;
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        if (section.getBlockState(x, y & 15, z) != expected || expected == state) return false;
        Changes changes = chunks.computeIfAbsent(chunk, Changes::new);
        int pageKey = (y >> 2) << 2 | (z >> 3) << 1 | (x >> 3);
        Page page = changes.pages.get(pageKey);
        if (page == null) {
            page = pages.isEmpty() ? new Page() : pages.pop();
            changes.pages.put(pageKey, page);
        }
        int index = (y & 3) << 6 | (z & 7) << 3 | (x & 7);
        if (page.original[index] == null) {
            pending++;
            page.original[index] = expected;
            page.positions[index] = pos.immutable();
            page.used[index >> 6] |= 1L << index;
        }
        boolean empty = section.hasOnlyAir();
        section.setBlockState(x, y & 15, z, state);
        chunk.markUnsaved();
        for (Heightmap map : changes.heights) map.update(x, y, z, state);
        if (empty != section.hasOnlyAir()) changes.sections.put(y >> 4, pos.immutable());
        return true;
    }

    void flushLighting() {
        if (pending == 0) return;
        settlementStart = System.nanoTime();
        for (Changes change : chunks.values()) {
            if (!change.loaded()) continue;
            LevelChunk chunk = change.chunk;
            var source = chunk.getLevel().getChunkSource();
            var engine = source.getLightEngine();
            for (BlockPos pos : change.sections.values()) {
                boolean empty = chunk.getSection(chunk.getSectionIndex(pos.getY())).hasOnlyAir();
                engine.updateSectionStatus(pos, empty);
                source.onSectionEmptinessChanged(chunk.getPos().x(), pos.getY() >> 4, chunk.getPos().z(), empty);
            }
            change.forEach((pos, old) -> {
                BlockState state = chunk.getBlockState(pos);
                if (state == old || !LightEngine.hasDifferentLightProperties(chunk, pos, old, state)) return;
                chunk.getSkyLightSources().update(chunk, pos.getX() & 15, pos.getY(), pos.getZ() & 15);
                engine.checkBlock(pos);
            });
        }
    }

    void flushNotifications() {
        try {
            for (Changes change : chunks.values()) {
                if (!change.loaded()) continue;
                LevelChunk chunk = change.chunk;
                Level level = chunk.getLevel();
                change.forEach((pos, old) -> {
                    BlockState state = chunk.getBlockState(pos);
                    if (state != old) publish(level, chunk, pos, old, state);
                });
            }
        } finally {
            for (Changes change : chunks.values()) for (Page page : change.pages.values()) {
                if (pages.size() >= 512) break;
                Arrays.fill(page.original, null);
                Arrays.fill(page.positions, null);
                Arrays.fill(page.used, 0);
                pages.push(page);
            }
            chunks.clear();
            if (pending >= 64 && settlementStart != 0) {
                long observed = (System.nanoTime() - settlementStart) / pending;
                long bounded = Math.clamp(observed, 100L, Math.min(50000L, nanosPerBlock * 3));
                nanosPerBlock = (nanosPerBlock * 3 + bounded + (bounded >> 3)) >> 2;
            }
            pending = 0;
            settlementStart = 0;
        }
    }

    private static boolean inert(BlockState state) {
        return state.is(Blocks.AIR) || Placement.isStatic(state);
    }

    private static void publish(Level level, LevelChunk chunk, BlockPos pos, BlockState old, BlockState state) {
        int x = pos.getX() & 15, y = pos.getY() & 15, z = pos.getZ() & 15;
        if (x == 0 || x == 15 || y == 0 || y == 15 || z == 0 || z == 15
            || level.getClass() != ServerLevel.class || !inert(old) || !inert(state) || state.hasAnalogOutputSignal()) {
            level.markAndNotifyBlock(pos, chunk, old, state, Block.UPDATE_ALL, 512);
            return;
        }
        level.setBlocksDirty(pos, old, state);
        FullChunkStatus status = chunk.getFullStatus();
        if (status != null && status.isOrAfter(FullChunkStatus.BLOCK_TICKING))
            level.sendBlockUpdated(pos, old, state, Block.UPDATE_ALL);
        level.updateNeighborsAt(pos, old.getBlock());
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(pos.getY()));
        if (!inert(section.getBlockState(x - 1, y, z)) || !inert(section.getBlockState(x + 1, y, z))
            || !inert(section.getBlockState(x, y - 1, z)) || !inert(section.getBlockState(x, y + 1, z))
            || !inert(section.getBlockState(x, y, z - 1)) || !inert(section.getBlockState(x, y, z + 1)))
            state.updateNeighbourShapes(level, pos, Block.UPDATE_CLIENTS, 511);
        level.updatePOIOnBlockStateChange(pos, old, state);
        state.onBlockStateChange(level, pos, old);
    }

    private static final class Changes {
        final LevelChunk chunk;
        final Heightmap[] heights = new Heightmap[MAPS.length];
        final Int2ObjectOpenHashMap<Page> pages = new Int2ObjectOpenHashMap<>();
        final Int2ObjectOpenHashMap<BlockPos> sections = new Int2ObjectOpenHashMap<>();

        Changes(LevelChunk chunk) {
            this.chunk = chunk;
            for (int i = 0; i < MAPS.length; i++) heights[i] = chunk.getOrCreateHeightmapUnprimed(MAPS[i]);
        }

        boolean loaded() {
            return chunk.getLevel().getChunkSource().getChunkNow(chunk.getPos().x(), chunk.getPos().z()) == chunk;
        }

        void forEach(BiConsumer<BlockPos, BlockState> work) {
            for (Page page : pages.values()) {
                for (int i = 0; i < 4; i++) {
                    for (long bits = page.used[i]; bits != 0; bits &= bits - 1) {
                        int index = i * 64 + Long.numberOfTrailingZeros(bits);
                        try {
                            work.accept(page.positions[index], page.original[index]);
                        } catch (RuntimeException error) {
                            SupernovaExcavation.LOGGER.error("World update failed at {}", page.positions[index], error);
                        }
                    }
                }
            }
        }
    }

    private static final class Page {
        final BlockState[] original = new BlockState[256];
        final BlockPos[] positions = new BlockPos[256];
        final long[] used = new long[4];
    }
}
