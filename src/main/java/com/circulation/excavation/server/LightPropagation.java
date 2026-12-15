package com.circulation.excavation.server;

import com.circulation.excavation.world.WorldAccess;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.pathfinding.PathWorldListener;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.ServerWorldEventHandler;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.NibbleArray;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.Arrays;
import java.util.List;

final class LightPropagation {
    private static final int LAYER = 1 << 12;
    private static final MethodHandle LISTENERS = listeners();
    private static final int[] SIDES = {-1, 1, -64, 64, -LAYER, LAYER};
    @SuppressWarnings("MismatchedReadAndWriteOfArray")
    private static final byte[] UNLIT = new byte[2048];
    private final Chunk[] chunks = new Chunk[16];
    private final int[] initial = new int[256];
    private final int[] initialDark = new int[256];
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private byte[] darkness = new byte[0];
    private boolean checkSections;
    private int[] work = initial;
    private int[] dark = initialDark;
    private int head, tail, removed;
    private World world;
    private int baseX, baseZ, limit;
    private boolean local;
    private boolean immutable;

    @Nullable
    private static MethodHandle listeners() {
        try {
            return MethodHandles.lookup().unreflectGetter(ObfuscationReflectionHelper.findField(World.class, "field_73021_x"));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    static boolean needsSnapshot(World world) {
        if (LISTENERS == null) return true;
        try {
            List<?> listeners = (List<?>) LISTENERS.invokeExact(world);
            for (int i = 0; i < listeners.size(); i++) {
                Class<?> type = listeners.get(i).getClass();
                if (type != PathWorldListener.class && type != ServerWorldEventHandler.class) return true;
            }
            return false;
        } catch (Error error) {
            throw error;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean emptyLight(Chunk chunk, int y, boolean sky) {
        ExtendedBlockStorage[] storage = chunk.getBlockStorageArray();
        if (y < 0 || y >= storage.length || storage[y] == null) return !sky;
        ExtendedBlockStorage section = storage[y];
        if (section.getClass() != ExtendedBlockStorage.class) return false;
        NibbleArray light = sky ? section.getSkyLight() : section.getBlockLight();
        return light != null && light.getClass() == NibbleArray.class && Arrays.equals(light.getData(), UNLIT);
    }

    void begin(Chunk center, boolean standard, int count) {
        world = center.getWorld();
        local = false;
        checkSections = false;
        if (!standard) return;
        baseX = (center.x - 1) << 4;
        baseZ = (center.z - 1) << 4;
        int sections = center.getBlockStorageArray().length;
        limit = sections << 16;
        for (int z = 0; z < 3; z++) {
            for (int x = 0; x < 3; x++) {
                Chunk loaded = WorldAccess.loaded(world, center.x + x - 1, center.z + z - 1);
                if (loaded == null || !loaded.isLoaded()
                    || loaded.getBlockStorageArray().length != sections) return;
                chunks[(z << 2) | x] = loaded;
            }
        }
        immutable = needsSnapshot(world);
        local = true;
        if (count >= 384 && !immutable) {
            if (darkness.length < sections) darkness = new byte[sections];
            else Arrays.fill(darkness, 0, sections, (byte) 0);
            checkSections = true;
        }
    }

    boolean unlit(BlockPos pos, boolean sky) {
        if (!checkSections) return false;
        int y = pos.getY() >> 4;
        if (y < 0 || y >= limit >>> 16) return false;
        int tested = sky ? 4 : 1;
        if ((darkness[y] & tested) == 0) {
            darkness[y] = (byte) (darkness[y] | tested);
            if (emptyLight(chunks[5], y, sky) && emptyLight(chunks[5], y - 1, sky)
                && emptyLight(chunks[5], y + 1, sky) && emptyLight(chunks[4], y, sky)
                && emptyLight(chunks[6], y, sky) && emptyLight(chunks[1], y, sky)
                && emptyLight(chunks[9], y, sky)) darkness[y] = (byte) (darkness[y] | tested << 1);
        }
        return (darkness[y] & (tested << 1)) != 0;
    }

    void clear() {
        world = null;
        Arrays.fill(chunks, null);
        head = tail = removed = 0;
        local = false;
    }

    void release() {
        work = initial;
        dark = initialDark;
    }

    void check(EnumSkyBlock type, BlockPos pos) {
        if (!local) {
            world.checkLightFor(type, pos);
            return;
        }
        int key = (pos.getY() << 12) | ((pos.getZ() - baseZ) << 6) | (pos.getX() - baseX);
        boolean sky = type == EnumSkyBlock.SKY;
        refresh(key, sky, light(key, sky));
    }

    private Chunk chunk(int key) {
        return chunks[(key >>> 4 & 3) | (key >>> 8 & 12)];
    }

    private int light(int key, boolean sky) {
        if (key < 0) key += LAYER;
        if (key >= limit) return sky ? 15 : 0;
        Chunk chunk = chunk(key);
        ExtendedBlockStorage storage = chunk.getBlockStorageArray()[key >>> 16];
        int x = key & 15, z = key >>> 6 & 15, y = key >>> 12;
        if (storage == null) return sky && y >= chunk.getHeightValue(x, z) ? 15 : 0;
        return sky ? storage.getSkyLight(x, y & 15, z) : storage.getBlockLight(x, y & 15, z);
    }

    private BlockPos position(int key) {
        return probe.setPos(baseX + (key & 63), key >>> 12, baseZ + (key >>> 6 & 63));
    }

    private void refresh(int key, boolean sky, int old) {
        Chunk chunk = chunk(key);
        int x = key & 15, y = key >>> 12, z = key >>> 6 & 15;
        int next;
        if (sky && y >= chunk.getHeightValue(x, z)) {
            next = 15;
        } else {
            IBlockState state = chunk.getBlockState(x, y, z);
            boolean air = state.getBlock() == Blocks.AIR;
            int opacity = air ? 1 : Math.max(1, state.getLightOpacity(world, position(key)));
            next = sky || air ? 0 : Math.max(0, Math.min(15, state.getLightValue(world, position(key))));
            if (opacity < 15 && next < 14) {
                for (int offset : SIDES) {
                    next = Math.max(next, light(key + offset, sky) - opacity);
                    if (next >= 15 - opacity) break;
                }
            }
        }
        if (next < old) darken(key, sky, old);
        else if (next > old) brighten(key, sky, next);
    }

    private void set(int key, boolean sky, int next) {
        BlockPos pos = position(key);
        chunk(key).setLightFor(sky ? EnumSkyBlock.SKY : EnumSkyBlock.BLOCK, pos, next);
        world.notifyLightSet(immutable ? pos.toImmutable() : pos);
    }

    private void darken(int key, boolean sky, int old) {
        set(key, sky, 0);
        if (removed == dark.length) dark = Arrays.copyOf(dark, removed * 2);
        dark[removed++] = (key << 5) | (old << 1) | (sky ? 1 : 0);
    }

    private void brighten(int key, boolean sky, int next) {
        set(key, sky, next);
        if (next <= 1) return;
        if (tail == work.length) {
            if (head >= tail / 2) {
                tail -= head;
                System.arraycopy(work, head, work, 0, tail);
                head = 0;
            } else work = Arrays.copyOf(work, tail * 2);
        }
        work[tail++] = (key << 5) | (next << 1) | (sky ? 1 : 0);
    }

    private boolean boundary(int key) {
        int x = key & 63, z = key >>> 6 & 63;
        return x == 0 || x == 47 || z == 0 || z == 47;
    }

    private void removeDependents() {
        for (int i = 0; i < removed; i++) {
            int node = dark[i];
            int key = node >>> 5, old = (node >>> 1) & 15;
            if (old <= 1) continue;
            boolean sky = (node & 1) != 0;
            for (int offset : SIDES) {
                int target = key + offset;
                if (target < 0 || target >= limit) continue;
                int current = light(target, sky);
                if (current == 0 || current >= old) continue;
                if (boundary(target)) {
                    world.checkLightFor(sky ? EnumSkyBlock.SKY : EnumSkyBlock.BLOCK, position(target));
                    continue;
                }
                IBlockState state = chunk(target).getBlockState(target & 15, target >>> 12, target >>> 6 & 15);
                if (state.getBlock() != Blocks.AIR) {
                    if (current + Math.max(1, state.getLightOpacity(world, position(target))) > old) continue;
                    if (!sky && state.getLightValue(world, position(target)) >= current) continue;
                }
                darken(target, sky, current);
            }
        }
        for (int i = 0; i < removed; i++) {
            int node = dark[i], key = node >>> 5;
            boolean sky = (node & 1) != 0;
            if (light(key, sky) == 0) refresh(key, sky, 0);
        }
        removed = 0;
    }

    void propagate() {
        if (removed != 0) removeDependents();
        while (head < tail) {
            int node = work[head++];
            int key = node >>> 5, value = (node >>> 1) & 15;
            boolean sky = (node & 1) != 0;
            if (value != light(key, sky)) continue;
            for (int offset : SIDES) {
                int target = key + offset;
                if (target < 0 || target >= limit) continue;
                int current = light(target, sky);
                if (current >= value - 1) continue;
                if (boundary(target)) {
                    world.checkLightFor(sky ? EnumSkyBlock.SKY : EnumSkyBlock.BLOCK, position(target));
                    continue;
                }
                IBlockState state = chunk(target).getBlockState(target & 15, target >>> 12, target >>> 6 & 15);
                int opacity = state.getBlock() == Blocks.AIR ? 1 : Math.max(1, state.getLightOpacity(world, position(target)));
                int next = value - opacity;
                if (next > current) brighten(target, sky, next);
            }
        }
    }
}
