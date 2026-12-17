package com.circulation.excavation.selection;

import com.circulation.excavation.Settings;
import com.circulation.excavation.world.WorldAccess;
import net.minecraft.block.Block;
import net.minecraft.block.BlockBush;
import net.minecraft.block.BlockCocoa;
import net.minecraft.block.BlockCrops;
import net.minecraft.block.BlockNetherWart;
import net.minecraft.block.BlockSapling;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.property.IExtendedBlockState;
import org.jetbrains.annotations.Nullable;

import java.util.BitSet;
import java.util.Collections;
import java.util.Map;

final class MatchSnapshot {
    final int plant;
    private final WorldAccess access;
    private final Groups groups;
    private final BitSet originalGroups;
    private final Settings.Match match;
    private final boolean checkTile;
    private final Block block;
    private final int meta;
    private final IBlockState actual;
    private final Map<?, ?> unlisted;
    private final Class<?> type;
    private final NBTTagCompound data;
    private boolean vanillaNBT;

    MatchSnapshot(WorldAccess access, Groups groups, BlockPos pos, IBlockState state, Settings.Match match, boolean checkTile) {
        this.access = access;
        this.groups = groups;
        this.match = match;
        this.checkTile = checkTile;
        originalGroups = groups.groups(state);
        block = state.getBlock();
        plant = plantType(block);
        meta = match == Settings.Match.PARTIAL ? block.getMetaFromState(state) : 0;
        actual = match == Settings.Match.STRICT ? extended(state, pos) : null;
        unlisted = unlisted(actual);
        TileEntity tile = checkTile && block.hasTileEntity(state) ? access.world.getTileEntity(pos) : null;
        type = tile == null ? null : tile.getClass();
        data = tile == null ? null : ReusableNBTTagCompound.snapshot(tile);
    }

    static int plantType(Block block) {
        if (block instanceof BlockCrops || block instanceof BlockNetherWart) return 1;
        if (block instanceof BlockSapling) return 2;
        if (block instanceof BlockCocoa) return 3;
        return block instanceof BlockBush ? 4 : 0;
    }

    private static Map<?, ?> unlisted(@Nullable IBlockState state) {
        return state instanceof IExtendedBlockState extended
            ? extended.getUnlistedProperties() : Collections.emptyMap();
    }

    boolean candidate(IBlockState state) {
        return state.getBlock() == block || plant != 0 && plantType(state.getBlock()) == plant
            || originalGroups != null && groups.groups(state) != null;
    }

    boolean dynamic() {
        return type != null || match == Settings.Match.STRICT;
    }

    boolean recheck(BlockPos pos, IBlockState state) {
        return match != Settings.Match.STRICT && !(checkTile && state.getBlock().hasTileEntity(state))
            || matches(pos, state);
    }

    boolean recheckChanged(BlockPos pos, IBlockState state) {
        if (state.getBlock() != block || originalGroups != null || plant != 0) return matches(pos, state);
        return match != Settings.Match.STRICT || unlisted.equals(unlisted(extended(state, pos)));
    }

    boolean matches(BlockPos pos, IBlockState state) {
        if (originalGroups != null) {
            BitSet candidate = groups.groups(state);
            if (candidate != null && originalGroups.intersects(candidate)) return true;
        }
        if (plant != 0) {
            if (plantType(state.getBlock()) != plant) return false;
        } else {
            if (state.getBlock() != block) return false;
            if (match == Settings.Match.PARTIAL && block.getMetaFromState(state) != meta) return false;
            if (match == Settings.Match.STRICT) {
                IBlockState other = extended(state, pos);
                if (!actual.getProperties().equals(other.getProperties()) || !unlisted.equals(unlisted(other)))
                    return false;
            }
        }
        if (!checkTile) return true;
        TileEntity tile = state.getBlock().hasTileEntity(state) ? access.world.getTileEntity(pos) : null;
        if (tile == null) return type == null;
        if (type != tile.getClass()) return false;
        if (!vanillaNBT) {
            try {
                return ReusableNBTTagCompound.matches(tile, data);
            } catch (RuntimeException incompatible) {
                vanillaNBT = true;
            }
        }
        return data.equals(ReusableNBTTagCompound.snapshot(tile));
    }

    private IBlockState extended(IBlockState state, BlockPos pos) {
        return block.getExtendedState(state.getActualState(access.world, pos), access.world, pos);
    }
}
