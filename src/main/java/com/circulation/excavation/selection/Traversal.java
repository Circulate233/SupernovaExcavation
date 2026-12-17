package com.circulation.excavation.selection;

import com.circulation.excavation.Settings;
import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.world.Sections;
import com.circulation.excavation.world.WorldAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.BlockDoublePlant;
import net.minecraft.block.BlockTallGrass;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

public final class Traversal {
    private static final int[] CROSS = {0, 1, -1, 0, 0, 1, -1, 1, -1};
    private static final int[] UP = {0, 0, 0, 1, -1, 1, 1, -1, -1};
    public final WorldAccess access;
    public final BlockPos origin;
    public final EnumFacing face;
    public final Shape shape;
    @Nullable
    public final IRightClickHandler handler;
    public final Sections visited = new Sections();
    public final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
    private final EntityPlayer player;
    private final IBlockState first;
    private final boolean fluidTargets;
    private final Rules rules;
    private final Groups excluded;
    private final EnumFacing forward;
    private final MatchSnapshot match;
    private final Nearby nearby;
    private final BlastCursor blast;
    public IBlockState state;
    public int count = 1;
    private IBlockState lastStaticMatch;
    private Long2ObjectOpenHashMap<IBlockState> neighbors;
    private int cursor = 1;
    private int discovered;
    private int stopped;

    public Traversal(EntityPlayer player, WorldAccess access, BlockPos origin, IBlockState first, EnumFacing face,
                     Shape shape, Rules rules, Groups excluded, Settings.Match mode, boolean tiles, @Nullable IRightClickHandler handler) {
        this.player = player;
        this.access = access;
        this.origin = origin.toImmutable();
        this.face = face;
        this.first = first;
        fluidTargets = handler != null && WorldAccess.fluid(first);
        this.shape = shape;
        this.rules = rules;
        this.excluded = excluded;
        this.handler = handler;
        this.forward = shape.diagonal() && face.getAxis().isVertical() ? EnumFacing.NORTH : face.getOpposite();
        match = shape.usesMatching() && handler == null
            ? new MatchSnapshot(access, rules.merged, origin, first, mode, tiles) : null;
        boolean cube = shape == Shape.BLAST && !grass(access, origin, first);
        nearby = shape.usesMatching() && !cube ? new Nearby(new BlockPos(player), visited,
            MatchSnapshot.plantType(first.getBlock()) == 0 ? rules.config.distance : 0) : null;
        blast = cube ? new BlastCursor(access, this.origin, rules) : null;
        if (!cube) visited.visit(origin.getX(), origin.getY(), origin.getZ());
        position.setPos(origin);
        state = first;
        if (nearby != null) nearby.expand(origin);
        markPair();
    }

    public static void initialize() {
        SectionScan.initialize();
    }

    private static boolean grass(WorldAccess access, BlockPos pos, IBlockState state) {
        if (state.getBlock() instanceof BlockTallGrass) return true;
        if (!(state.getBlock() instanceof BlockDoublePlant)) return false;
        BlockDoublePlant.EnumPlantType type = state.getActualState(access.world, pos).getValue(BlockDoublePlant.VARIANT);
        return type == BlockDoublePlant.EnumPlantType.GRASS || type == BlockDoublePlant.EnumPlantType.FERN;
    }

    public static BlockPos partner(BlockPos pos, IBlockState state) {
        return state.getValue(BlockDoublePlant.HALF) == BlockDoublePlant.EnumBlockHalf.UPPER ? pos.down() : pos.up();
    }

    public static boolean pairAllowed(WorldAccess access, BlockPos pos, IBlockState state, Rules rules, Groups excluded) {
        if (!(state.getBlock() instanceof BlockDoublePlant)) return true;
        IBlockState other = access.state(partner(pos, state));
        return other != null && !rules.blocked(other, excluded);
    }

    public static void releaseTileCache() {
        ReusableNBTTagCompound.release();
    }

    private void markPair() {
        if (state.getBlock() instanceof BlockDoublePlant) {
            BlockPos other = partner(position, state);
            visited.visit(other.getX(), other.getY(), other.getZ());
        }
    }

    public void beginSlice() {
        if (blast != null) blast.beginSlice();
        if (nearby != null && nearby.filter != null) nearby.filter.reset();
    }

    public int blastRadius() {
        return blast == null ? 0 : rules.config.blastRadius;
    }

    boolean expensive() {
        return handler != null || match != null && match.dynamic();
    }

    public boolean atLimit() {
        return count >= rules.config.maxBlocks;
    }

    public void captureNeighbors(BlockPos pos, IBlockState source) {
        Block block = source.getBlock();
        if (match == null || match.plant != 0 || block instanceof BlockDoublePlant
            || block.hasTileEntity(source) || source.getPropertyKeys().isEmpty()) return;
        if (blast != null && blast.passedNeighborhood(pos)) return;
        for (int y = pos.getY() - 1; y <= pos.getY() + 1; y++) {
            for (int z = pos.getZ() - 1; z <= pos.getZ() + 1; z++) {
                for (int x = pos.getX() - 1; x <= pos.getX() + 1; x++) {
                    if (x == pos.getX() && y == pos.getY() && z == pos.getZ()) continue;
                    position.setPos(x, y, z);
                    if (nearby != null ? nearby.expanded(position) : blast.passed(x, y, z)) continue;
                    IBlockState other = access.state(position);
                    if (other == null || other.getBlock() != block || block.hasTileEntity(other)) continue;
                    long key = position.toLong();
                    if (neighbors == null) neighbors = new Long2ObjectOpenHashMap<>();
                    if (neighbors.containsKey(key)) continue;
                    boolean accepted = !access.air(position, other) && !WorldAccess.fluid(other)
                        && !rules.blocked(other, excluded) && match.matches(position, other);
                    neighbors.put(key, accepted ? other : Blocks.AIR.getDefaultState());
                }
            }
        }
    }

    public boolean stillMatches(BlockPos pos, IBlockState scanned, IBlockState current) {
        if (!scanned.equals(current)) {
            Block block = scanned.getBlock();
            if (handler != null || block != current.getBlock() || block instanceof BlockDoublePlant
                || block.hasTileEntity(scanned) || block.hasTileEntity(current)
                || access.air(pos, current) || WorldAccess.fluid(current) || rules.blocked(current, excluded)
                || block.damageDropped(scanned) != block.damageDropped(current)) return false;
            return match == null || match.recheckChanged(pos, current);
        }
        if (!pairAllowed(access, pos, current, rules, excluded)) return false;
        if (handler != null) return handler.matches(player, first, pos, current, face);
        return match == null || match.recheck(pos, current);
    }

    public Step next() {
        if (count >= rules.config.maxBlocks) return Step.END;
        if (nearby != null) {
            for (int i = 0; i < 8 && nearby.scanning(); i++) {
                if (!nearby.discover(position)) break;
                if ((++discovered & 2047) == 0 && nearby.filter == null && rules.config.distance >= 2
                    && discovered > count * (discovered < 8192 ? 64 : discovered < 16384 ? 10 : 5)
                    && rules.config.maxBlocks - count >= 512)
                    nearby.filter = new SectionScan(access, match);
                long distance = nearby.candidates.offerLocal(position);
                if (distance == 0) continue;
                IBlockState candidate = access.state(position);
                if (candidate != null && candidate.getBlock() != Blocks.AIR
                    && (match == null || match.candidate(candidate)))
                    nearby.candidates.offerDistant(position, distance);
            }
            if (nearby.scanning()) return Step.SKIP;
            if (!nearby.candidates.poll(position)) return Step.END;
        } else if (blast != null) {
            if (!blast.next(position)) return Step.END;
        } else {
            if (!fixed()) return Step.END;
            if (shape == Shape.LARGE_TUNNEL && (stopped & (1 << ((cursor - 1) % 9))) != 0) return Step.SKIP;
            if (!visited.visit(position.getX(), position.getY(), position.getZ())) return Step.SKIP;
        }
        state = blast == null ? access.state(position) : blast.state(position);
        if (state == null) {
            if (shape == Shape.LARGE_TUNNEL) stopped |= 1 << ((cursor - 1) % 9);
            return shape.diagonal() || shape == Shape.SMALL_TUNNEL || stopped == 511 ? Step.END : Step.SKIP;
        }
        if (blast != null && match != null && state.getBlock() != first.getBlock() && !match.candidate(state))
            return Step.SKIP;
        if (access.air(position, state)) return shape.diagonal() ? Step.END : Step.SKIP;
        if (blast != null && state.getBlock() instanceof BlockDoublePlant
            && visited.contains(position.getX(), position.getY(), position.getZ())) return Step.SKIP;
        IBlockState captured = neighbors == null || neighbors.isEmpty() ? null : neighbors.remove(position.toLong());
        if (captured != null) {
            if (captured != state && !stillMatches(position, captured, state)) return Step.SKIP;
            state = captured;
        } else if (state != lastStaticMatch) {
            if (WorldAccess.fluid(state) != fluidTargets || rules.blocked(state, excluded)
                || !pairAllowed(access, position, state, rules, excluded)) return Step.SKIP;
            if (handler != null) {
                if (!handler.matches(player, first, position, state, face)) return Step.SKIP;
            } else if (match != null) {
                if (!match.matches(position, state)) return Step.SKIP;
                if (!match.dynamic() && !(state.getBlock() instanceof BlockDoublePlant)
                    && !state.getBlock().hasTileEntity(state)) lastStaticMatch = state;
            }
        }
        if (nearby != null) {
            if (state.getBlock() instanceof BlockDoublePlant && nearby.expanded(partner(position, state)))
                return Step.SKIP;
            nearby.expand(position);
        }
        markPair();
        count++;
        return Step.TARGET;
    }

    private boolean fixed() {
        int index = cursor++;
        boolean wide = shape == Shape.LARGE_TUNNEL || shape == Shape.SQUARE;
        int layer = wide ? index / 9 : index;
        if (shape == Shape.SQUARE && layer > 0
            || shape == Shape.SMALL_TUNNEL && layer >= rules.config.smallTunnelLength
            || shape == Shape.LARGE_TUNNEL && layer >= rules.config.largeTunnelLength) return false;
        int x = origin.getX() + forward.getXOffset() * layer;
        int y = origin.getY() + forward.getYOffset() * layer;
        int z = origin.getZ() + forward.getZOffset() * layer;
        if (wide) {
            int a = CROSS[index % 9], b = UP[index % 9];
            if (forward.getAxis() == EnumFacing.Axis.X) z += a;
            else x += a;
            if (forward.getAxis() == EnumFacing.Axis.Y) z += b;
            else y += b;
        } else if (shape.diagonal()) y += shape == Shape.MINING ? -layer : layer;
        position.setPos(x, y, z);
        return true;
    }

    public enum Step {SKIP, TARGET, END}
}
