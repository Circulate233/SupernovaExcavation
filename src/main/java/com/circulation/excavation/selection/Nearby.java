package com.circulation.excavation.selection;

import com.circulation.excavation.world.Sections;
import com.circulation.excavation.world.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

final class Nearby {
    final DistanceQueue candidates;
    private final Sections visited;
    private final Sections expanded = new Sections();
    private final LevelChunk[] columns = new LevelChunk[16];
    private final int radius;
    SectionScan filter;
    private int x, y, z, minX, minZ, maxX, maxY, maxZ, vertical;

    Nearby(BlockPos center, Sections visited, int radius) {
        candidates = new DistanceQueue(center);
        this.visited = visited;
        this.radius = radius;
    }

    void beginSlice() {
        Arrays.fill(columns, null);
        if (filter != null) filter.reset();
    }

    @Nullable
    BlockState state(WorldAccess access, BlockPos pos) {
        if (!access.world.isInWorldBounds(pos)) return null;
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        int slot = (x & 3) | (z & 3) << 2;
        LevelChunk chunk = columns[slot];
        if (chunk == null || chunk.getPos().x != x || chunk.getPos().z != z)
            columns[slot] = chunk = access.chunk(pos);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    boolean expanded(BlockPos pos) {
        return expanded.contains(pos.getX(), pos.getY(), pos.getZ());
    }

    void expand(BlockPos pos) {
        int cx = pos.getX(), cy = pos.getY(), cz = pos.getZ();
        expanded.visit(cx, cy, cz);
        if (radius == 0) {
            x = minX = cx - 2;
            z = minZ = cz - 2;
            maxX = cx + 2;
            maxZ = cz + 2;
            y = maxY = cy;
            vertical = 2;
            return;
        }
        x = minX = expanded.contains(cx - 1, cy, cz) ? cx + radius : cx - radius;
        maxX = expanded.contains(cx + 1, cy, cz) ? cx - radius : cx + radius;
        y = expanded.contains(cx, cy - 1, cz) ? cy + radius : cy - radius;
        maxY = expanded.contains(cx, cy + 1, cz) ? cy - radius : cy + radius;
        z = minZ = expanded.contains(cx, cy, cz - 1) ? cz + radius : cz - radius;
        maxZ = expanded.contains(cx, cy, cz + 1) ? cz - radius : cz + radius;
        if (filter != null && x <= maxX && y <= maxY && z <= maxZ) {
            for (int d = 2; d <= radius; d++) {
                int edge = radius + 1 - d;
                if (x == cx - radius && expanded.contains(cx - d, cy, cz)) x = minX = cx + edge;
                if (maxX == cx + radius && expanded.contains(cx + d, cy, cz)) maxX = cx - edge;
                if (y == cy - radius && expanded.contains(cx, cy - d, cz)) y = cy + edge;
                if (maxY == cy + radius && expanded.contains(cx, cy + d, cz)) maxY = cy - edge;
                if (z == cz - radius && expanded.contains(cx, cy, cz - d)) z = minZ = cz + edge;
                if (maxZ == cz + radius && expanded.contains(cx, cy, cz + d)) maxZ = cz - edge;
                if (x > maxX || y > maxY || z > maxZ) break;
            }
        }
        if (x > maxX || z > maxZ) y = maxY + 1;
    }

    boolean scanning() {
        return y <= maxY;
    }

    boolean discover(BlockPos.MutableBlockPos pos) {
        while (vertical != 0) {
            int py = --vertical == 0 ? y + 1 : y - 1;
            if (visited.visit(minX + 2, py, minZ + 2)) {
                pos.set(minX + 2, py, minZ + 2);
                return true;
            }
        }
        for (int i = 0; i < 32 && y <= maxY; i++) {
            long rejected = filter == null ? 0 : filter.rejected(x, y, z);
            int known = visited.visitRun(x, y, z, maxX - x + 1, rejected);
            if (known == 0) pos.set(x, y, z);
            x += known == 0 ? 1 : known;
            if (x > maxX) {
                x = minX;
                if (++z > maxZ) {
                    z = minZ;
                    y++;
                }
            }
            if (known == 0) return true;
        }
        return false;
    }
}
