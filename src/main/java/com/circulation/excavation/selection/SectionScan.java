package com.circulation.excavation.selection;

import org.jetbrains.annotations.NotNull;

import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.world.Sections;
import com.circulation.excavation.world.WorldAccess;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ObjectIntIdentityMap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.BlockStateContainer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.registries.GameData;

import java.util.ArrayList;
import java.util.Arrays;

final class SectionScan {
    private static final long[] PASS = new long[64];
    private final WorldAccess access;
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private final Long2ObjectOpenHashMap<long[]> masks = new Long2ObjectOpenHashMap<>();
    private final Palette palette;
    private final long[] keys = new long[8];
    private final long[][] recent = new long[8][];
    private long last = Long.MIN_VALUE;
    private long[] current = PASS;
    private boolean disabled;
    SectionScan(WorldAccess access, MatchSnapshot match) {
        this.access = access;
        palette = new Palette(match);
        disabled = access.world.getWorldType() == WorldType.DEBUG_ALL_BLOCK_STATES;
    }

    static void initialize() {
        Arrays.fill(Palette.SKIP, -1L);
    }

    void reset() {
        last = Long.MIN_VALUE;
        current = PASS;
        palette.used = 0;
        masks.clear();
        Arrays.fill(recent, null);
    }

    long rejected(int x, int y, int z) {
        if (disabled) return 0;
        long key = Sections.key(x, y, z);
        if (last != key) {
            last = key;
            int slot = (x >>> 4 & 1) | (y >>> 3 & 2) | (z >>> 2 & 4);
            current = recent[slot];
            if (current == null || keys[slot] != key) {
                current = lookup(key, x, y, z);
                keys[slot] = key;
                recent[slot] = current;
            }
        }
        return current[Sections.local(x, y, z) >>> 6];
    }

    private long[] lookup(long key, int x, int y, int z) {
        long[] cached = masks.get(key);
        if (cached != null) return cached;
        if (masks.size() >= 512) return PASS;
        try {
            long[] decoded = decodeSection(x, y, z);
            masks.put(key, decoded);
            return decoded;
        } catch (RuntimeException failure) {
            reset();
            disabled = true;
            SupernovaExcavation.LOGGER.warn("Section filtering unavailable, checking individual blocks", failure);
            return PASS;
        }
    }

    private long[] decodeSection(int x, int y, int z) {
        Chunk chunk = access.chunk(probe.setPos(x, y, z));
        if (chunk == null || y < 0) return PASS;
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        if (y >> 4 >= sections.length) return PASS;
        ExtendedBlockStorage section = sections[y >> 4];
        if (section == null || section.getYLocation() != (y & ~15)) return PASS;
        BlockStateContainer container = section.getData();
        if (container.getClass() != BlockStateContainer.class) return PASS;
        return palette.read(container);
    }

    private static final class Palette extends PacketBuffer {
        private static final ByteBuf EMPTY = Unpooled.EMPTY_BUFFER;
        private static final long[] SKIP = new long[64];
        private final MatchSnapshot match;
        private final ObjectIntIdentityMap<IBlockState> states = GameData.getBlockStateIDMap();
        private final ArrayList<long[]> spare = new ArrayList<>();
        private final int[] reject = new int[256];
        private int bits, size, entries, used;
        private long[] result;

        Palette(MatchSnapshot match) {
            super(EMPTY);
            this.match = match;
        }

        long[] read(BlockStateContainer container) {
            result = PASS;
            entries = -1;
            bits = 0;
            container.write(this);
            return result;
        }

        @Override
        @NotNull
        public PacketBuffer writeByte(int value) {
            bits = value;
            return this;
        }

        @Override
        @NotNull
        public PacketBuffer writeVarInt(int value) {
            if (entries < 0) {
                size = value;
                entries = 0;
            } else if (entries < reject.length) {
                IBlockState state = value < 0 ? null : states.getByValue(value);
                reject[entries++] = state != null && (state.getBlock() == Blocks.AIR
                    || match != null && !match.candidate(state)) ? 1 : 0;
            }
            return this;
        }

        @Override
        @NotNull
        public PacketBuffer writeLongArray(long @NotNull [] values) {
            if (bits < 4 || bits > 8 || values.length != bits << 6
                || size != entries || entries < 1 || entries > 1 << bits) return this;
            int blocked = 0;
            for (int i = 0; i < entries; i++) blocked += reject[i];
            if (blocked == 0) return this;
            if (blocked == entries) {
                result = SKIP;
                return this;
            }
            if (spare.size() == used) spare.add(new long[64]);
            result = spare.get(used++);
            if (bits == 4) decodeFourBit(values, result);
            else decode(values, result, bits);
            return this;
        }

        private void decodeFourBit(long[] values, long[] mask) {
            for (int word = 0; word < 64; word++) {
                long skipped = 0;
                for (int k = 0; k < 4; k++) {
                    long v = values[(word << 2) + k];
                    int low = (int) v & 15;
                    if (v == low * 0x1111111111111111L) {
                        skipped |= (65535L * reject[low]) << (k << 4);
                    } else {
                        for (int j = 0; j < 16; j++) {
                            skipped |= (long) reject[(int) v & 15] << ((k << 4) + j);
                            v >>>= 4;
                        }
                    }
                }
                mask[word] = skipped;
            }
        }

        private void decode(long[] values, long[] mask, int width) {
            int indexMask = (1 << width) - 1;
            for (int word = 0; word < 64; word++) {
                long skipped = 0;
                for (int bit = 0; bit < 64; bit++) {
                    int offset = (word * 64 + bit) * width;
                    int index = offset >>> 6;
                    long value = values[index] >>> offset;
                    if ((offset & 63) + width > 64) value |= values[index + 1] << -offset;
                    skipped |= (long) reject[(int) value & indexMask] << bit;
                }
                mask[word] = skipped;
            }
        }
    }
}
