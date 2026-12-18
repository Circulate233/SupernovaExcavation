package com.circulation.excavation.selection;

import com.circulation.excavation.Settings;
import com.circulation.excavation.world.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.BitSet;
import java.util.Set;

final class MatchSnapshot {
    private static final Set<String> TRANSIENT = Set.of("axis", "facing", "rotation", "distance", "powered",
        "lit", "waterlogged", "north", "east", "south", "west", "up", "down", "snowy", "shape");
    final int plant;
    private final WorldAccess access;
    private final Groups groups;
    private final BitSet originalGroups;
    private final Settings.Match mode;
    private final BlockState first;
    private final boolean checkTile;
    private final Class<?> type;
    private final CompoundTag data;

    MatchSnapshot(WorldAccess access, Groups groups, BlockPos pos, BlockState state, Settings.Match mode, boolean tiles) {
        this.access = access;
        this.groups = groups;
        this.first = state;
        this.mode = mode;
        checkTile = tiles;
        originalGroups = groups.groups(state);
        plant = plantType(state.getBlock());
        BlockEntity tile = tiles && state.hasBlockEntity() ? access.world.getBlockEntity(pos) : null;
        type = tile == null ? null : tile.getClass();
        data = tile == null ? null : ReusableCompound.snapshot(tile);
    }

    static boolean grass(BlockState state) {
        return plantType(state.getBlock()) != 0;
    }

    static int plantType(Block block) {
        if (block == Blocks.GRASS || block == Blocks.TALL_GRASS) return 1;
        if (block == Blocks.FERN || block == Blocks.LARGE_FERN) return 2;
        return 0;
    }

    static boolean sameVariant(BlockState original, BlockState other) {
        if (original == other) return true;
        if (!other.is(original.getBlock())) return false;
        for (Property<?> property : original.getProperties()) {
            if (!TRANSIENT.contains(property.getName()) && !original.getValue(property).equals(other.getValue(property)))
                return false;
        }
        return true;
    }

    boolean candidate(BlockState state) {
        return state.is(first.getBlock()) || plant != 0 && plantType(state.getBlock()) == plant
            || originalGroups != null && groups.groups(state) != null;
    }

    boolean dynamic() {
        return type != null;
    }

    boolean recheck(BlockPos pos, BlockState state) {
        return !checkTile || !state.hasBlockEntity() || matches(pos, state);
    }

    boolean recheckChanged(BlockPos pos, BlockState state) {
        return state.is(first.getBlock()) || matches(pos, state);
    }

    boolean matches(BlockPos pos, BlockState state) {
        if (originalGroups != null) {
            BitSet other = groups.groups(state);
            if (other != null && originalGroups.intersects(other)) return true;
        }
        if (plant != 0) return plantType(state.getBlock()) == plant;
        if (!state.is(first.getBlock())) return false;
        if (mode == Settings.Match.STRICT && first != state) return false;
        if (mode == Settings.Match.PARTIAL && !sameVariant(first, state)) return false;
        if (!checkTile) return true;
        if (!state.hasBlockEntity()) return type == null;
        BlockEntity tile = access.world.getBlockEntity(pos);
        return tile != null && tile.getClass() == type && ReusableCompound.matches(tile, data);
    }
}
