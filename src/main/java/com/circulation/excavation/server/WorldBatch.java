package com.circulation.excavation.server;

import com.circulation.excavation.selection.TargetBatch;
import com.circulation.excavation.SupernovaExcavation;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.redstone.NeighborUpdater;
import net.minecraftforge.event.ForgeEventFactory;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.function.BiConsumer;

final class WorldBatch {
    private static final Heightmap.Types[] MAPS = {Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
        Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE};
    private final Reference2ObjectLinkedOpenHashMap<LevelChunk, Changes> chunks = new Reference2ObjectLinkedOpenHashMap<>();
    private final ArrayDeque<TargetBatch> buffers = new ArrayDeque<>();
    private final ArrayDeque<Page> pages = new ArrayDeque<>();
    private int pending;
    private long nanosPerChange = 1600;
    private long settlementStart;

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
        return System.nanoTime() + pending * nanosPerChange;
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
        chunk.setUnsaved(true);
        for (Heightmap map : changes.heights) map.update(x, y, z, state);
        if (empty != section.hasOnlyAir()) changes.sections.put(y >> 4, pos.immutable());
        return true;
    }

    void flushLighting() {
        settlementStart = pending >= 128 ? System.nanoTime() : 0;
        for (Changes change : chunks.values()) {
            if (!change.loaded()) continue;
            LevelChunk chunk = change.chunk;
            var engine = chunk.getLevel().getChunkSource().getLightEngine();
            for (BlockPos pos : change.sections.values())
                engine.updateSectionStatus(pos, chunk.getSection(chunk.getSectionIndex(pos.getY())).hasOnlyAir());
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
            if (settlementStart != 0) {
                long elapsed = (System.nanoTime() - settlementStart) / pending;
                long sample = Math.max(100, Math.min(elapsed, Math.min(10000, nanosPerChange * 3)));
                nanosPerChange = (nanosPerChange * 3 + sample + (sample >> 4)) >> 2;
            }
            settlementStart = 0;
            pending = 0;
        }
    }

    private static boolean inert(BlockState state) {
        return state.is(Blocks.AIR) || Placement.isStatic(state);
    }

    private static boolean inert(BlockState neighbor, BlockState old, BlockState state) {
        return neighbor == old || neighbor == state || inert(neighbor);
    }

    private static boolean interior(LevelChunkSection section, int x, int y, int z, BlockState old, BlockState state) {
        return section.hasOnlyAir() || inert(section.getBlockState(x - 1, y, z), old, state)
            && inert(section.getBlockState(x + 1, y, z), old, state) && inert(section.getBlockState(x, y - 1, z), old, state)
            && inert(section.getBlockState(x, y + 1, z), old, state) && inert(section.getBlockState(x, y, z - 1), old, state)
            && inert(section.getBlockState(x, y, z + 1), old, state);
    }

    private static void publish(Level level, LevelChunk chunk, BlockPos pos, BlockState old, BlockState state) {
        int x = pos.getX() & 15, y = pos.getY() & 15, z = pos.getZ() & 15;
        if (x == 0 || y == 0 || z == 0 || x == 15 || y == 15 || z == 15
            || level.getClass() != ServerLevel.class || !inert(state) || !inert(old)
            || !interior(chunk.getSection(chunk.getSectionIndex(pos.getY())), x, y, z, old, state)) {
            level.markAndNotifyBlock(pos, chunk, old, state, Block.UPDATE_ALL, 512);
            return;
        }
        level.setBlocksDirty(pos, old, state);
        FullChunkStatus status = chunk.getFullStatus();
        if (status != null && status.isOrAfter(FullChunkStatus.BLOCK_TICKING))
            level.sendBlockUpdated(pos, old, state, Block.UPDATE_ALL);
        boolean canceled = ForgeEventFactory.onNeighborNotify(level, pos, state, EnumSet.allOf(Direction.class), false).isCanceled();
        if (!interior(chunk.getSection(chunk.getSectionIndex(pos.getY())), x, y, z, old, state)) {
            if (!canceled) {
                for (Direction direction : NeighborUpdater.UPDATE_ORDER)
                    level.neighborChanged(pos.relative(direction), old.getBlock(), pos);
            }
            state.updateNeighbourShapes(level, pos, Block.UPDATE_NEIGHBORS, 511);
        }
        level.onBlockStateChange(pos, old, state);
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
            return chunk.getLevel().getChunkSource().getChunkNow(chunk.getPos().x, chunk.getPos().z) == chunk;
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
