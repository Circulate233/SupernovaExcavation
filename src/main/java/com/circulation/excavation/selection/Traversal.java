package com.circulation.excavation.selection;

import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.interaction.BucketFill;
import com.circulation.excavation.Settings;
import com.circulation.excavation.world.Sections;
import com.circulation.excavation.world.WorldAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

public final class Traversal {
    private static final int[] CROSS = {0, 1, -1, 0, 0, 1, -1, 1, -1};
    private static final int[] UP = {0, 0, 0, 1, -1, 1, 1, -1, -1};
    public final WorldAccess access;
    public final BlockPos origin;
    public final Direction face;
    public final Shape shape;
    @Nullable
    public final IRightClickHandler handler;
    public final Sections visited = new Sections();
    public final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
    private final Player player;
    private final BlockState first;
    private final boolean fluidTargets;
    private final Rules rules;
    private final Groups excluded;
    private final Direction forward;
    private final MatchSnapshot match;
    private final Nearby nearby;
    private final BlastCursor blast;
    public BlockState state;
    public int count = 1;
    private BlockState lastStaticMatch;
    private final LevelChunk[] columns;
    private Long2ObjectOpenHashMap<BlockState> neighbors;
    private int cursor = 1;
    private int discovered;
    private int stopped;

    public Traversal(Player player, WorldAccess access, BlockPos origin, BlockState first, Direction face,
                     Shape shape, Rules rules, Groups excluded, Settings.Match mode, boolean tiles, @Nullable IRightClickHandler handler) {
        this.player = player;
        this.access = access;
        this.origin = origin.immutable();
        this.face = face;
        this.first = first;
        fluidTargets = handler != null && WorldAccess.fluid(first);
        this.shape = shape;
        this.rules = rules;
        this.excluded = excluded;
        this.handler = handler;
        this.forward = shape.diagonal() ? player.getDirection() : face.getOpposite();
        match = shape.usesMatching() && handler == null
            ? new MatchSnapshot(access, rules.merged, origin, first, mode, tiles) : null;
        boolean cube = shape == Shape.BLAST && !MatchSnapshot.grass(first);
        nearby = shape.usesMatching() && !cube ? new Nearby(player.blockPosition(), visited,
            MatchSnapshot.plantType(first.getBlock()) == 0 ? rules.config.distance : 0) : null;
        blast = cube ? new BlastCursor(access, this.origin, rules) : null;
        columns = nearby == null ? null : new LevelChunk[16];
        if (!cube) visited.visit(origin.getX(), origin.getY(), origin.getZ());
        position.set(origin);
        state = first;
        if (nearby != null) nearby.expand(origin);
        markPair();
    }

    public static void releaseTileCache() {
        ReusableCompound.release();
    }

    public static BlockPos partner(BlockPos pos, BlockState state) {
        return state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos.above();
    }

    public static boolean pairAllowed(WorldAccess access, BlockPos pos, BlockState state, Rules rules, Groups excluded) {
        if (!(state.getBlock() instanceof DoublePlantBlock)) return true;
        BlockState other = access.state(partner(pos, state));
        return other != null && !rules.blocked(other, excluded);
    }

    private void markPair() {
        if (state.getBlock() instanceof DoublePlantBlock) {
            BlockPos other = partner(position, state);
            visited.visit(other.getX(), other.getY(), other.getZ());
        }
    }

    public void beginSlice() {
        if (columns != null) Arrays.fill(columns, null);
        if (blast != null) blast.beginSlice();
        if (nearby != null && nearby.filter != null) nearby.filter.reset();
    }

    private BlockState scanState() {
        if (columns == null) return access.state(position);
        if (!access.world.isInWorldBounds(position)) return null;
        int x = position.getX() >> 4, z = position.getZ() >> 4;
        int index = (z & 3) << 2 | (x & 3);
        LevelChunk chunk = columns[index];
        if (chunk == null || chunk.getPos().x != x || chunk.getPos().z != z) {
            chunk = columns[index] = access.world.getChunkSource().getChunkNow(x, z);
        }
        return chunk == null ? null : chunk.getBlockState(position);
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

    public void captureNeighbors(BlockPos pos, BlockState source) {
        Block block = source.getBlock();
        if (match == null || match.plant != 0 || block instanceof DoublePlantBlock
            || source.hasBlockEntity() || source.getProperties().isEmpty()) return;
        if (blast != null && blast.passedNeighborhood(pos)) return;
        for (int y = pos.getY() - 1; y <= pos.getY() + 1; y++) {
            for (int z = pos.getZ() - 1; z <= pos.getZ() + 1; z++) {
                for (int x = pos.getX() - 1; x <= pos.getX() + 1; x++) {
                    if (x == pos.getX() && y == pos.getY() && z == pos.getZ()) continue;
                    position.set(x, y, z);
                    if (nearby != null ? nearby.expanded(position) : blast.passed(x, y, z)) continue;
                    BlockState other = access.state(position);
                    if (other == null || other.getBlock() != block || other.hasBlockEntity()) continue;
                    long key = position.asLong();
                    if (neighbors == null) neighbors = new Long2ObjectOpenHashMap<>();
                    if (neighbors.containsKey(key)) continue;
                    boolean accepted = !access.air(position, other) && !WorldAccess.fluid(other)
                        && !rules.blocked(other, excluded) && match.matches(position, other);
                    neighbors.put(key, accepted ? other : Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    public boolean stillMatches(BlockPos pos, BlockState scanned, BlockState current) {
        if (!scanned.equals(current)) {
            Block block = scanned.getBlock();
            if (handler != null || block != current.getBlock() || block instanceof DoublePlantBlock
                || scanned.hasBlockEntity() || current.hasBlockEntity()
                || access.air(pos, current) || WorldAccess.fluid(current) || rules.blocked(current, excluded)
                || !MatchSnapshot.sameVariant(scanned, current)) return false;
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
                BlockState candidate = scanState();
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
        state = blast == null ? scanState() : blast.state(position);
        if (state == null) {
            if (shape == Shape.LARGE_TUNNEL) stopped |= 1 << ((cursor - 1) % 9);
            return shape.diagonal() || shape == Shape.SMALL_TUNNEL || stopped == 511 ? Step.END : Step.SKIP;
        }
        if (blast != null && match != null && state.getBlock() != first.getBlock() && !match.candidate(state))
            return Step.SKIP;
        if (access.air(position, state)) return shape.diagonal() ? Step.END : Step.SKIP;
        if (blast != null && state.getBlock() instanceof DoublePlantBlock
            && visited.contains(position.getX(), position.getY(), position.getZ())) return Step.SKIP;
        BlockState captured = neighbors == null || neighbors.isEmpty() ? null : neighbors.remove(position.asLong());
        if (captured != null) {
            if (captured != state && !stillMatches(position, captured, state)) return Step.SKIP;
            state = captured;
        } else if (state != lastStaticMatch) {
            if (handler != BucketFill.INSTANCE && WorldAccess.fluid(state) != fluidTargets || rules.blocked(state, excluded)
                || !pairAllowed(access, position, state, rules, excluded)) return Step.SKIP;
            if (handler != null) {
                if (!handler.matches(player, first, position, state, face)) return Step.SKIP;
            } else if (match != null) {
                if (!match.matches(position, state)) return Step.SKIP;
                if (!match.dynamic() && !(state.getBlock() instanceof DoublePlantBlock)
                    && !state.hasBlockEntity()) lastStaticMatch = state;
            }
        }
        if (nearby != null) {
            if (state.getBlock() instanceof DoublePlantBlock && nearby.expanded(partner(position, state)))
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
        int x = origin.getX() + forward.getStepX() * layer;
        int y = origin.getY() + forward.getStepY() * layer;
        int z = origin.getZ() + forward.getStepZ() * layer;
        if (wide) {
            int a = CROSS[index % 9], b = UP[index % 9];
            if (forward.getAxis() == Direction.Axis.X) z += a;
            else x += a;
            if (forward.getAxis() == Direction.Axis.Y) z += b;
            else y += b;
        } else if (shape.diagonal()) y += shape == Shape.MINING ? -layer : layer;
        position.set(x, y, z);
        return true;
    }

    public enum Step {SKIP, TARGET, END}
}
