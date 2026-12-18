package com.circulation.excavation.server;

import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.interaction.BucketFill;
import com.circulation.excavation.interaction.Interactions;
import com.circulation.excavation.selection.TargetBatch;
import com.circulation.excavation.selection.Tools;
import com.circulation.excavation.selection.Traversal;
import com.circulation.excavation.Settings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import org.jetbrains.annotations.Nullable;

final class Chain extends Task {
    final Traversal search;
    final History history;
    private final Settings.Server config;
    private final Drops drops;
    private final int slot;
    private final ItemStack tool;
    private final Tools.Cache checks;
    private TargetBatch targets;
    private WorldBatch owner;
    private double scanCost, executionCost;
    private long pendingScanCost;
    private ItemStack snapshot = ItemStack.EMPTY;
    private long retry;
    private long deliveryNanos;
    private long lastSlice = Long.MIN_VALUE;

    Chain(ServerPlayer player, Traversal search, Settings.Server config, @Nullable Tools.Cache checks) {
        super(player, search.access);
        this.checks = checks;
        this.search = search;
        this.config = config;
        history = search.handler == null ? new History(player) : null;
        drops = new Drops(player, config.spawnDrops);
        deliveryNanos = config.spawnDrops ? 250000L : 5000L;
        slot = player.getInventory().selected;
        tool = player.getMainHandItem();
    }

    private static double average(double previous, long elapsed, int count) {
        double current = (double) elapsed / count;
        return previous == 0 ? current : previous * 0.75 + current * 0.25;
    }

    static boolean single(ServerPlayer player, BlockPos pos, BlockState state, Direction face, boolean entities) {
        Drops drops = new Drops(player, entities);
        drops.begin();
        try {
            return Interactions.HARVEST.perform(player, pos, state, face);
        } finally {
            int xp = drops.end();
            if (xp > 0 && !player.isCreative()) Experience.give(player, xp);
            drops.flush();
            if (drops.blocked()) drops.release();
        }
    }

    @Override
    boolean valid() {
        return samePlayer() && slot == player.getInventory().selected && player.getMainHandItem() == tool
            && (mode.isCreative() || Tools.hasResources(player, tool, config));
    }

    @Override
    boolean ready(long tick) {
        return tick >= retry;
    }

    boolean start(WorldBatch batch, int experience, long tick) {
        boolean started;
        try {
            started = operate(batch, search.origin, search.state, true, experience);
        } finally {
            drops.flush();
        }
        if (!started) return false;
        if (drops.blocked()) pause(tick);
        else if (config.maxBlocks <= 1) done = true;
        return true;
    }

    private void pause(long tick) {
        retry = tick + 20;
        status("full");
    }

    @Override
    boolean advance(TickBudget.Slice slice, WorldBatch batch, long tick) {
        if (lastSlice == tick && slice.remaining() <= deliveryNanos) return false;
        lastSlice = tick;
        access.reset();
        drops.rememberFeet();
        if (drops.blocked()) {
            drops.retry(slice);
            if (drops.blocked()) {
                if (slice.available()) pause(tick);
                return false;
            }
        }
        long remaining = slice.remaining();
        if (remaining <= 0) return true;
        if (targets == null) {
            owner = batch;
            targets = batch.acquireTargets();
        }
        int queued = targets.size();
        if (!targets.exhausted() && queued < TargetBatch.CAPACITY && queued * executionCost < remaining) {
            double fraction = executionCost == 0 || scanCost == 0 ? 0.25
                : Math.min(0.8, Math.max(0.05, scanCost / (scanCost + executionCost)));
            long begin = System.nanoTime();
            long scanTime = (long) ((remaining - queued * executionCost) * fraction);
            search.beginSlice();
            targets.scan(search, TargetBatch.CAPACITY, begin + scanTime, begin + remaining);
            pendingScanCost += System.nanoTime() - begin;
            int found = targets.size() - queued;
            if (found > 0) {
                scanCost = average(scanCost, pendingScanCost, found);
                pendingScanCost = 0;
            }
        }
        long reserve = 0;
        long maximum = Math.max(0, slice.remaining() / 2);
        int ready = targets.size();
        long budgetStart = batch.budgetTime();
        try {
            while (!done && targets.size() > 0 && slice.remaining() > reserve) {
                if (!valid()) {
                    done = true;
                    break;
                }
                BlockState state = targets.state();
                operate(batch, targets.remove(), state, false, 0);
                if (drops.blocked()) break;
                reserve = Math.min(maximum, deliveryNanos * drops.deliveries());
            }
        } finally {
            int deliveries = drops.deliveries();
            if (deliveries != 0) {
                long before = System.nanoTime();
                drops.flush();
                long perDelivery = (System.nanoTime() - before) / deliveries;
                deliveryNanos = Math.min(1500000L, (deliveryNanos * 3 + perDelivery) / 4);
            }
        }
        int executed = ready - targets.size();
        if (executed > 0) executionCost = average(executionCost, batch.budgetTime() - budgetStart, executed);
        if (drops.blocked()) {
            done = false;
            pause(tick);
            return false;
        }
        if (targets.exhausted() && targets.size() == 0) done = true;
        return !done;
    }

    private boolean operate(WorldBatch batch, BlockPos pos, BlockState state, boolean first, int experience) {
        LevelChunk chunk = access.chunk(pos);
        if (chunk == null || !access.neighborsLoaded(pos) || !allowed(pos, search.face, tool)) return false;
        BlockState current = chunk.getBlockState(pos);
        if (first ? !state.equals(current) : !search.stillMatches(pos, state, current)) return false;
        state = current;
        if (search.handler != null) return interact(pos, state, chunk, first);
        Tools.Mining mining = checks.check(player, pos, state);
        if (mining == Tools.Mining.DENIED) return false;
        boolean useTool = mining == Tools.Mining.TOOL && !tool.isEmpty();
        Block block = state.getBlock();
        if (block instanceof GameMasterBlock && !player.canUseGameMasterBlocks() || player.blockActionRestricted(access.world, pos, mode))
            return false;
        if (!first) {
            BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(access.world, pos, state, player);
            if (MinecraftForge.EVENT_BUS.post(event)) return false;
            experience = event.getExpToDrop();
        }
        BlockState pair = null;
        if (block instanceof DoublePlantBlock) {
            BlockPos other = Traversal.partner(pos, state);
            pair = access.state(other);
            if (pair == null || pair.getBlock() != block || !allowed(other, search.face, tool)
                || pair.getValue(DoublePlantBlock.HALF) == state.getValue(DoublePlantBlock.HALF)
                || MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(access.world, other, pair, player))
                || !pair.equals(access.state(other))) return false;
            if (state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER) {
                if (!access.current(pos, chunk, state)) return false;
                pair = state;
                state = chunk.getBlockState(other);
                pos = other;
            }
        }
        if (!valid() || done || !allowed(pos, search.face, tool) || !access.current(pos, chunk, state)) return false;
        ItemStack material = history.pick(player, pos, state);
        if (!Placement.isStatic(state)) {
            if (first ? !search.atLimit() : !targets.exhausted()) search.captureNeighbors(pos, state);
            if (!access.current(pos, chunk, state)) return false;
        }
        int extra;
        boolean success;
        FoodData stats = player.getFoodData();
        float before = stats.getExhaustionLevel();
        drops.begin();
        try {
            boolean startHook = useTool;
            if (startHook && tool.onBlockStartBreak(pos, player)) {
                success = !state.equals(chunk.getBlockState(pos));
                experience = 0;
            } else {
                success = (!startHook || access.current(pos, chunk, state)) && remove(batch, pos, chunk, state, useTool, first);
            }
        } finally {
            extra = drops.end();
        }
        if (!success) return false;
        if (!mode.isCreative()) {
            float delta = stats.getExhaustionLevel() - before;
            stats.setExhaustion(before + Math.max(0F, delta - 0.005F));
            if (config.exhaustionThousandths > 0) consume(stats);
        }
        int total = mode.isCreative() ? 0 : extra + (experience > 0
            && access.world.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS) ? experience : 0);
        if (total > 0) Experience.give(player, total);
        history.record(pos, state, pair, material, total);
        return true;
    }

    private void consume(FoodData stats) {
        if (player.getAbilities().invulnerable) return;
        float exhaustion = stats.getExhaustionLevel() + config.exhaustionThousandths / 1000F;
        while (exhaustion > 4F) {
            exhaustion -= 4F;
            if (stats.getSaturationLevel() > 0) stats.setSaturation(Math.max(0, stats.getSaturationLevel() - 1));
            else if (access.world.getDifficulty() != Difficulty.PEACEFUL)
                stats.setFoodLevel(Math.max(0, stats.getFoodLevel() - 1));
        }
        stats.setExhaustion(exhaustion);
    }

    private ItemStack harvestTool(BlockState state) {
        if (!Placement.isStatic(state) || !tool.getItem().getClass().getName().startsWith("net.minecraft.world.item.")) return tool.copy();
        if (!snapshot.isEmpty() && snapshot.is(tool.getItem()) && snapshot.getCount() == tool.getCount()) {
            if (tool.isDamageableItem()) snapshot.setDamageValue(tool.getDamageValue());
            if (ItemStack.isSameItemSameTags(snapshot, tool)) return snapshot;
        }
        return snapshot = tool.copy();
    }

    private boolean remove(WorldBatch batch, BlockPos pos, LevelChunk chunk, BlockState state, boolean useTool, boolean first) {
        Block block = state.getBlock();
        boolean creative = mode.isCreative();
        BlockEntity tile = state.hasBlockEntity() ? access.world.getBlockEntity(pos) : null;
        ItemStack harvestedWith = ItemStack.EMPTY;
        if (!creative && useTool && !tool.isEmpty()) {
            harvestedWith = harvestTool(state);
            tool.mineBlock(access.world, state, pos, player);
            if (tool.isEmpty()) {
                ForgeEventFactory.onPlayerDestroyItem(player, harvestedWith, InteractionHand.MAIN_HAND);
                done = true;
            }
        }
        if (!access.current(pos, chunk, state)) return false;
        if (Placement.direct(pos, chunk, state)) {
            if (!Placement.removeStatic(access.world, pos, chunk, state, player, batch, first)) return false;
        } else if (!state.onDestroyedByPlayer(access.world, pos, player, !creative, state.getFluidState())) return false;
        block.destroy(access.world, pos, state);
        if (chunk.getBlockState(pos) == state) return false;
        if (!creative) drops.harvest(pos, state, tile, harvestedWith);
        return true;
    }

    private boolean interact(BlockPos pos, BlockState state, LevelChunk chunk, boolean first) {
        IRightClickHandler handler = search.handler;
        if (handler == null) return false;
        Direction face = search.face;
        if (!handler.preview(player, pos, state, face)) return false;
        drops.begin();
        try {
            if (first && handler != BucketFill.INSTANCE)
                return handler.perform(player, pos, state, face);
            PlayerInteractEvent.RightClickBlock event = ForgeHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND,
                pos, Interactions.hit(pos, face));
            if (event.isCanceled()) return event.getCancellationResult() == InteractionResult.SUCCESS
                && !state.equals(access.state(pos));
            if (event.getUseBlock() == Event.Result.DENY || event.getUseItem() == Event.Result.DENY
                || !valid() || !authorized(pos, chunk, state, face, tool)) return false;
            return handler.perform(player, pos, state, face);
        } finally {
            int xp = drops.end();
            if (xp > 0 && !mode.isCreative()) Experience.give(player, xp);
        }
    }

    @Override
    void finish() {
        if (owner != null) {
            owner.releaseTargets(targets);
            owner = null;
        }
        drops.release();
    }
}
