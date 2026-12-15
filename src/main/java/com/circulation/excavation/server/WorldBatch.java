package com.circulation.excavation.server;

import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.selection.TargetBatch;
import com.circulation.excavation.world.WorldAccess;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.objects.ObjectArrays;
import it.unimi.dsi.fastutil.objects.Reference2ObjectLinkedOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldServerMulti;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.event.ForgeEventFactory;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.EnumSet;

final class WorldBatch {
    private static final int WRITE_UNITS = 4;
    private static final int SHADOW_UNITS = 6;
    private static final long INITIAL_UNIT_NANOS = 120L;
    private static final int CACHED_POSITIONS = 4096;
    private static final int CACHED_CHUNKS = 4;
    private static final int CACHED_PAGES = 64;
    private final Reference2ObjectLinkedOpenHashMap<Chunk, Changes> lighting = new Reference2ObjectLinkedOpenHashMap<>();
    private final ArrayDeque<Changes> notifications = new ArrayDeque<>();
    private final ArrayDeque<Changes> freeChanges = new ArrayDeque<>();
    private final ArrayDeque<int[]> freePages = new ArrayDeque<>();
    private final BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
    private final LightPropagation propagation = new LightPropagation();

    private TargetBatch spareTargets;
    private Changes recentChanges;
    private boolean trimmed;
    private long pendingWork;
    private long nanosPerUnit = INITIAL_UNIT_NANOS;
    private long settlementStart;

    static long lightProperties(IBlockState state, World world, BlockPos pos) {
        return (long) state.getLightOpacity(world, pos) << 32 | Integer.toUnsignedLong(state.getLightValue(world, pos));
    }

    private static int opacity(long properties) {
        return (int) (properties >> 32);
    }

    static void notifyInterior(World world, Chunk chunk, BlockPos pos, Block source) {
        if (ForgeEventFactory.onNeighborNotify(world, pos, world.getBlockState(pos), EnumSet.allOf(EnumFacing.class), true).isCanceled())
            return;

        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        if (chunk.isLoaded() && WorldAccess.loaded(world, chunk.x, chunk.z) == chunk
            && inert(chunk.getBlockState(x - 1, y, z)) && inert(chunk.getBlockState(x + 1, y, z))
            && inert(chunk.getBlockState(x, y - 1, z)) && inert(chunk.getBlockState(x, y + 1, z))
            && inert(chunk.getBlockState(x, y, z - 1)) && inert(chunk.getBlockState(x, y, z + 1))) return;
        world.neighborChanged(pos.west(), source, pos);
        world.neighborChanged(pos.east(), source, pos);
        world.neighborChanged(pos.down(), source, pos);
        world.neighborChanged(pos.up(), source, pos);
        world.neighborChanged(pos.north(), source, pos);
        world.neighborChanged(pos.south(), source, pos);
        world.updateObservingBlocksAt(pos, source);
    }

    private static boolean inert(IBlockState state) {
        return state.getBlock() == Blocks.AIR || Placement.isStatic(state);
    }

    TargetBatch acquireTargets() {
        TargetBatch targets = spareTargets;
        spareTargets = null;
        return targets == null ? new TargetBatch() : targets;
    }

    void releaseTargets(TargetBatch targets) {
        targets.clear();
        spareTargets = targets;
    }

    long budgetTime() {
        return System.nanoTime() + pendingWork * nanosPerUnit;
    }

    private void settleLight(Chunk chunk, BlockPos pos, long before) {
        World world = chunk.getWorld();
        try {
            long after = lightProperties(chunk.getBlockState(pos), world, pos);
            if (before == after) return;
            int opacity = opacity(after);

            if (opacity(before) != opacity && world.provider.hasSkyLight()) {
                int fixed = chunk.canSeeSky(pos) ? 15 : opacity >= 15 ? 0 : -1;
                if (fixed < 0 ? !propagation.unlit(pos, true) : fixed != chunk.getLightFor(EnumSkyBlock.SKY, pos))
                    propagation.check(EnumSkyBlock.SKY, pos);
            }
            if ((int) after == 0 && (opacity >= 15 ? chunk.getLightFor(EnumSkyBlock.BLOCK, pos) == 0
                : (int) before == 0 && propagation.unlit(pos, false))) return;
            propagation.check(EnumSkyBlock.BLOCK, pos);
        } catch (RuntimeException failure) {
            SupernovaExcavation.LOGGER.error("Excavation lighting failed at {} in dimension {}", pos, world.provider.getDimension(), failure);
        }
    }

    private Changes checks(Chunk chunk) {
        Changes checks = recentChanges;
        if (checks == null || checks.chunk != chunk) {
            checks = lighting.get(chunk);
            if (checks == null) {
                trimmed = false;
                checks = freeChanges.pollLast();
                if (checks == null) checks = new Changes();
                checks.chunk = chunk;
                lighting.put(chunk, checks);
            }
            recentChanges = checks;
        }
        return checks;
    }

    boolean write(Chunk chunk, BlockPos pos, IBlockState state, long before, IBlockState removed) {
        Changes checks = checks(chunk);
        int column = (pos.getZ() & 15) << 4 | (pos.getX() & 15);
        int[] heights = chunk.getHeightMap();
        int previous = heights[column];
        int next = SkyColumns.height(chunk, pos, state, previous, neighbor);
        boolean written = false;
        if (previous != next) heights[column] = next;
        try {
            written = chunk.setBlockState(pos, state) != null;
            return written;
        } finally {
            if (written) {
                checks.standard = true;
                pendingWork += WRITE_UNITS;
                if (previous != next && chunk.getWorld().provider.hasSkyLight())
                    pendingWork += previous > next ? previous - next : (long) SHADOW_UNITS * (next - previous);
                if (previous != next) checks.column(column, previous);
                int index = checks.add(pos, before);
                if (removed != null) checks.notify(index, removed, state);
            } else if (previous != next) heights[column] = previous;
        }
    }

    void notify(Chunk chunk, BlockPos pos, IBlockState before, IBlockState after) {
        Changes changes = checks(chunk);
        int index = changes.find(pos);
        if (index < 0) index = changes.add(pos, lightProperties(before, chunk.getWorld(), pos));
        changes.notify(index, before, after);
    }

    boolean hasPending() {
        return !lighting.isEmpty() || !notifications.isEmpty();
    }

    void flushNotifications() {
        try {
            publishNotifications();
        } finally {
            if (pendingWork >= 512 && settlementStart != 0) {
                long observed = (System.nanoTime() - settlementStart) / pendingWork;
                long bounded = Math.max(25L, Math.min(observed, Math.min(2000L, nanosPerUnit * 3)));
                nanosPerUnit = (nanosPerUnit * 3 + bounded + (bounded >> 3)) >> 2;
            }
            pendingWork = 0;
            settlementStart = 0;
        }
    }

    private void publishNotifications() {
        while (!notifications.isEmpty()) {
            Changes updates = notifications.removeFirst();
            Chunk chunk = updates.chunk;
            if (updates.loaded()) {
                World world = chunk.getWorld();
                for (int i = 0; i < updates.count; i++) {
                    BlockPos pos = updates.positions[i];
                    if (updates.after[i] == null) continue;
                    try {
                        IBlockState state = updates.after[i];
                        if (state.equals(chunk.getBlockState(pos)))
                            updates.publish(world, chunk, pos, updates.before[i], state);
                    } catch (RuntimeException failure) {
                        SupernovaExcavation.LOGGER.error("Excavation notification failed at {} in dimension {}", pos, world.provider.getDimension(), failure);
                    }
                }
            }
            updates.clear();
            freeChanges.addLast(updates);
        }
    }

    void flushLighting() {
        if (lighting.isEmpty()) return;
        settlementStart = System.nanoTime();
        for (Changes checks : lighting.values()) {
            if (checks.columns == null || !checks.columns.changed() || !checks.loaded()) continue;
            try {
                checks.columns.prepare(checks.chunk, neighbor);
            } catch (RuntimeException failure) {
                SupernovaExcavation.LOGGER.error("Excavation skylight preparation failed in chunk {}, {}", checks.chunk.x, checks.chunk.z, failure);
            }
        }
        while (!lighting.isEmpty()) {
            Chunk chunk = lighting.firstKey();
            Changes checks = lighting.removeFirst();
            if (checks == recentChanges) recentChanges = null;
            if (checks.loaded()) {
                try {
                    propagation.begin(chunk, checks.standard, checks.count);
                    if (checks.columns != null && checks.columns.changed())
                        checks.columns.finish(chunk, neighbor, propagation);
                    for (int i = 0; i < checks.count; i++)
                        settleLight(chunk, checks.positions[i], checks.properties[i]);
                    propagation.propagate();
                } catch (RuntimeException failure) {
                    SupernovaExcavation.LOGGER.error("Excavation light propagation failed in chunk {}, {}", chunk.x, chunk.z, failure);
                } finally {
                    propagation.clear();
                }
            }
            if (checks.size == 0) {
                checks.clear();
                freeChanges.addLast(checks);
            } else notifications.addLast(checks);
        }
    }

    void clear(World world) {
        recentChanges = null;
        lighting.keySet().removeIf(chunk -> chunk.getWorld() == world);
        notifications.removeIf(changes -> changes.chunk.getWorld() == world);
    }

    void clear() {
        spareTargets = null;
        pendingWork = 0;
        settlementStart = 0;
        nanosPerUnit = INITIAL_UNIT_NANOS;
        recentChanges = null;
        lighting.clear();
        notifications.clear();
        propagation.release();
        freeChanges.clear();
        freePages.clear();
    }

    void releaseBuffers() {
        if (trimmed) return;
        trimmed = true;
        propagation.release();
        while (freeChanges.size() > CACHED_CHUNKS) freeChanges.removeFirst();
        freeChanges.removeIf(changes -> changes.positions.length > CACHED_POSITIONS);
        while (freePages.size() > CACHED_PAGES) freePages.removeFirst();
    }

    private final class Changes {
        Chunk chunk;
        int count;
        BlockPos[] positions = new BlockPos[16];
        long[] properties = new long[positions.length];
        SkyColumns columns;
        boolean standard;
        int[][] pages;
        int size;
        int firstPage = Integer.MAX_VALUE;
        int lastPage = -1;
        int checkedY = Integer.MIN_VALUE;
        boolean interior;
        IBlockState[] before = new IBlockState[positions.length];
        IBlockState[] after = new IBlockState[positions.length];

        boolean loaded() {
            return chunk.isLoaded() && WorldAccess.loaded(chunk.getWorld(), chunk.x, chunk.z) == chunk;
        }

        void column(int column, int previous) {
            if (columns == null) columns = new SkyColumns();
            columns.add(column, previous);
        }

        int find(BlockPos pos) {
            if (count == 0) return -1;
            if (positions[count - 1].equals(pos)) return count - 1;
            if (count == 1) return -1;
            return page(pos)[slot(pos)] - 1;
        }

        int add(BlockPos pos, long light) {
            if (count != 0) {
                if (count == 1) {
                    if (positions[0].equals(pos)) return 0;
                    if (pages == null) pages = new int[256][];
                    page(positions[0])[slot(positions[0])] = 1;
                }
                int[] indices = page(pos);
                int slot = slot(pos);
                int existing = indices[slot] - 1;
                if (existing >= 0) return existing;
                indices[slot] = count + 1;
            }
            if (count == positions.length) {
                positions = ObjectArrays.grow(positions, count + 1);
                properties = LongArrays.grow(properties, count + 1);
                before = ObjectArrays.grow(before, count + 1);
                after = ObjectArrays.grow(after, count + 1);
            }
            positions[count] = pos.toImmutable();
            properties[count] = light;
            return count++;
        }

        void notify(int index, IBlockState previous, IBlockState state) {
            if (before[index] == null) {
                before[index] = previous;
                size++;
            }
            if (before[index] == state) {
                before[index] = null;
                after[index] = null;
                size--;
            } else after[index] = state;
        }

        private int slot(BlockPos pos) {
            return ((pos.getY() & 3) << 6) | ((pos.getZ() & 7) << 3) | (pos.getX() & 7);
        }

        private int[] page(BlockPos pos) {
            int x = pos.getX() & 15;
            int z = pos.getZ() & 15;
            int page = (pos.getY() & 0xFFC) | ((z >> 3) << 1) | (x >> 3);
            if (page >= pages.length) pages = Arrays.copyOf(pages, Math.max(page + 1, pages.length << 1));
            int[] indices = pages[page];
            if (indices == null) {
                indices = freePages.pollLast();
                if (indices == null) indices = new int[256];
                pages[page] = indices;
                firstPage = Math.min(firstPage, page);
                lastPage = Math.max(lastPage, page);
            }
            return indices;
        }

        private boolean interiorLayer(World world, BlockPos pos) {
            int y = pos.getY();
            if (y != checkedY) {
                interior = !world.isOutsideBuildHeight(neighbor.setPos(pos.getX(), y - 1, pos.getZ()))
                    && !world.isOutsideBuildHeight(neighbor.setPos(pos.getX(), y + 1, pos.getZ()));
                checkedY = y;
            }
            return interior;
        }

        private void publish(World world, Chunk chunk, BlockPos pos, IBlockState previous, IBlockState state) {
            int x = pos.getX() & 15;
            int z = pos.getZ() & 15;
            if ((world.getClass() != WorldServer.class && world.getClass() != WorldServerMulti.class)
                || x == 0 || x == 15 || z == 0 || z == 15 || !interiorLayer(world, pos)
                || state.hasComparatorInputOverride()) {
                world.markAndNotifyBlock(pos, chunk, previous, state, Constants.BlockFlags.DEFAULT);
                return;
            }
            if (chunk.isPopulated()) world.notifyBlockUpdate(pos, previous, state, Constants.BlockFlags.DEFAULT);
            notifyInterior(world, chunk, pos, previous.getBlock());
        }

        void clear() {
            for (int i = firstPage; i <= lastPage; i++) {
                int[] indices = pages[i];
                if (indices == null) continue;
                Arrays.fill(indices, 0);
                freePages.addLast(indices);
                pages[i] = null;
            }
            firstPage = Integer.MAX_VALUE;
            lastPage = -1;
            checkedY = Integer.MIN_VALUE;
            chunk = null;
            standard = false;
            if (columns != null) columns.clear();
            size = 0;
            Arrays.fill(positions, 0, count, null);
            Arrays.fill(before, 0, count, null);
            Arrays.fill(after, 0, count, null);
            count = 0;
        }
    }
}
