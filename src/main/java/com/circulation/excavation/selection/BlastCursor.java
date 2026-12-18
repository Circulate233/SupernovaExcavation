package com.circulation.excavation.selection;

import com.circulation.excavation.world.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

final class BlastCursor {
    private final WorldAccess access;
    private final int chunkX, chunkZ, width;
    private final LevelChunk[] columns;
    private final boolean[] checked;
    private final int centerX, centerY, centerZ;
    private final int[] offsets;
    private int cursor = 1;
    private int dx, dy, dz, octants;

    BlastCursor(WorldAccess access, BlockPos origin, Rules rules) {
        this.access = access;
        centerX = origin.getX();
        centerY = origin.getY();
        centerZ = origin.getZ();
        offsets = rules.blastOffsets();
        int radius = rules.config.blastRadius;
        chunkX = (centerX - radius) >> 4;
        chunkZ = (centerZ - radius) >> 4;
        width = ((centerX + radius) >> 4) - chunkX + 1;
        int depth = ((centerZ + radius) >> 4) - chunkZ + 1;
        columns = new LevelChunk[width * depth];
        checked = new boolean[columns.length];
    }

    void beginSlice() {
        Arrays.fill(columns, null);
        Arrays.fill(checked, false);
    }

    @Nullable
    BlockState state(BlockPos pos) {
        if (!access.world.isInWorldBounds(pos)) return null;
        int index = ((pos.getZ() >> 4) - chunkZ) * width + (pos.getX() >> 4) - chunkX;
        if (!checked[index]) {
            columns[index] = access.chunk(pos);
            checked[index] = true;
        }
        LevelChunk chunk = columns[index];
        return chunk != null ? chunk.getBlockState(pos) : null;
    }

    boolean next(BlockPos.MutableBlockPos position) {
        if (octants == 0) {
            if (cursor == offsets.length) return false;
            int packed = offsets[cursor++];
            octants = packed >>> 24;
            dx = packed >>> 16 & 255;
            dy = packed >>> 8 & 255;
            dz = packed & 255;
        }
        int sign = Integer.numberOfTrailingZeros(octants);
        octants &= octants - 1;
        position.set(centerX + ((sign & 1) == 0 ? dx : -dx),
            centerY + ((sign & 2) == 0 ? dy : -dy),
            centerZ + ((sign & 4) == 0 ? dz : -dz));
        return true;
    }

    boolean passed(int x, int y, int z) {
        int a = x - centerX, b = y - centerY, c = z - centerZ;
        return a * a + b * b + c * c < dx * dx + dy * dy + dz * dz;
    }

    boolean passedNeighborhood(BlockPos pos) {
        int x = Math.abs(pos.getX() - centerX) + 1;
        int y = Math.abs(pos.getY() - centerY) + 1;
        int z = Math.abs(pos.getZ() - centerZ) + 1;
        return x * x + y * y + z * z < dx * dx + dy * dy + dz * dz;
    }
}
