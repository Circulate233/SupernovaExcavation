package com.circulation.excavation.server;

import com.circulation.excavation.Settings;
import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.interaction.Interactions;
import com.circulation.excavation.selection.TargetBatch;
import com.circulation.excavation.selection.Tools;
import com.circulation.excavation.selection.Traversal;
import net.minecraft.block.Block;
import net.minecraft.block.BlockCommandBlock;
import net.minecraft.block.BlockDoublePlant;
import net.minecraft.block.BlockOre;
import net.minecraft.block.BlockRedstoneOre;
import net.minecraft.block.BlockStone;
import net.minecraft.block.BlockStructure;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemPickaxe;
import net.minecraft.item.ItemShears;
import net.minecraft.item.ItemSpade;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.FoodStats;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fml.common.eventhandler.Event;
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

    Chain(EntityPlayerMP player, Traversal search, Settings.Server config, @Nullable Tools.Cache checks) {
        super(player, search.access);
        this.checks = checks;
        this.search = search;
        this.config = config;
        history = search.handler == null ? new History(player) : null;
        drops = new Drops(player, config.spawnDrops);
        deliveryNanos = config.spawnDrops ? 250000L : 5000L;
        slot = player.inventory.currentItem;
        tool = player.getHeldItemMainhand();
    }

    private static double average(double previous, long elapsed, int count) {
        double current = (double) elapsed / count;
        return previous == 0 ? current : previous * 0.75 + current * 0.25;
    }

    static boolean single(EntityPlayerMP player, BlockPos pos, IBlockState state, EnumFacing face, boolean entities) {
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
        return samePlayer() && slot == player.inventory.currentItem && player.getHeldItemMainhand() == tool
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
                IBlockState state = targets.state();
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

    private boolean operate(WorldBatch batch, BlockPos pos, IBlockState state, boolean first, int experience) {
        Chunk chunk = access.chunk(pos);
        if (chunk == null || !access.neighborsLoaded(pos) || !allowed(pos, search.face, tool)) return false;
        IBlockState current = chunk.getBlockState(pos);
        if (first ? !state.equals(current) : !search.stillMatches(pos, state, current)) return false;
        state = current;
        if (search.handler != null) return interact(pos, state, chunk);
        Tools.Mining mining = checks.check(player, pos, state);
        if (mining == Tools.Mining.DENIED) return false;
        boolean useTool = mining == Tools.Mining.TOOL && !tool.isEmpty();
        Block block = state.getBlock();
        if ((block instanceof BlockCommandBlock || block instanceof BlockStructure) && !player.canUseCommandBlock())
            return false;
        if (!first) {
            BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(access.world, pos, state, player);
            if (MinecraftForge.EVENT_BUS.post(event)) return false;
            experience = event.getExpToDrop();
        }
        IBlockState pair = null;
        if (block instanceof BlockDoublePlant) {
            BlockPos other = Traversal.partner(pos, state);
            pair = access.state(other);
            if (pair == null || pair.getBlock() != block || !allowed(other, search.face, tool)
                || pair.getValue(BlockDoublePlant.HALF) == state.getValue(BlockDoublePlant.HALF)
                || MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(access.world, other, pair, player))
                || !pair.equals(access.state(other))) return false;
            if (state.getValue(BlockDoublePlant.HALF) == BlockDoublePlant.EnumBlockHalf.UPPER) {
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
        FoodStats stats = player.getFoodStats();
        float before = stats.foodExhaustionLevel;
        drops.begin();
        try {
            boolean startHook = useTool && (first || tool.getItem() instanceof ItemShears);
            if (startHook && tool.getItem().onBlockStartBreak(tool, pos, player)) {
                success = !state.equals(chunk.getBlockState(pos));
                experience = 0;
            } else {
                success = (!startHook || access.current(pos, chunk, state)) && remove(batch, pos, chunk, state, useTool);
            }
        } finally {
            extra = drops.end();
        }
        if (!success) return false;
        if (!mode.isCreative()) {
            float delta = stats.foodExhaustionLevel - before;
            stats.foodExhaustionLevel = before + Math.max(0F, delta - 0.005F);
            if (config.exhaustionThousandths > 0) consume(stats);
        }
        if (first) access.world.playEvent(player, 2001, pos, Block.getStateId(state));
        int total = mode.isCreative() ? 0 : extra + (experience > 0
            && access.world.getGameRules().getBoolean("doTileDrops") ? experience : 0);
        if (total > 0) Experience.give(player, total);
        history.record(pos, state, pair, material, total);
        return true;
    }

    private void consume(FoodStats stats) {
        float amount = config.exhaustionThousandths / 1000F;
        if (stats.foodExhaustionLevel > 4F) drain(stats);
        if (amount + stats.foodExhaustionLevel > 40F) {
            player.addExhaustion(amount - 20F);
            drain(stats);
            amount = 20F;
        }
        player.addExhaustion(amount);
        drain(stats);
    }

    private void drain(FoodStats stats) {
        while (stats.foodExhaustionLevel > 4F) {
            stats.foodExhaustionLevel -= 4F;
            if (stats.foodSaturationLevel > 0F)
                stats.foodSaturationLevel = Math.max(0F, stats.foodSaturationLevel - 1F);
            else if (access.world.getDifficulty() != EnumDifficulty.PEACEFUL)
                stats.setFoodLevel(Math.max(0, stats.getFoodLevel() - 1));
        }
    }

    private ItemStack harvestTool(Block block) {
        Class<?> type = block.getClass();
        if (type != Block.class && type != BlockStone.class && type != BlockOre.class
            && type != BlockRedstoneOre.class) return tool.copy();
        Class<?> item = tool.getItem().getClass();
        if (item != ItemPickaxe.class && item != ItemAxe.class && item != ItemSpade.class) return tool.copy();
        if (snapshot.isEmpty() || snapshot.getItem() != tool.getItem() || snapshot.getCount() != tool.getCount()
            || !ItemStack.areItemStackTagsEqual(snapshot, tool)) return snapshot = tool.copy();
        if (snapshot.getItemDamage() != tool.getItemDamage()) snapshot.setItemDamage(tool.getItemDamage());
        snapshot.setAnimationsToGo(tool.getAnimationsToGo());
        return snapshot;
    }

    private boolean remove(WorldBatch batch, BlockPos pos, Chunk chunk, IBlockState state, boolean useTool) {
        Block block = state.getBlock();
        boolean creative = mode.isCreative();
        TileEntity tile = block.hasTileEntity(state) ? access.world.getTileEntity(pos) : null;
        ItemStack harvestedWith = ItemStack.EMPTY;
        if (!creative && useTool && !tool.isEmpty()) {
            harvestedWith = harvestTool(block);
            tool.onBlockDestroyed(access.world, state, pos, player);
            if (tool.isEmpty()) {
                ForgeEventFactory.onPlayerDestroyItem(player, harvestedWith, EnumHand.MAIN_HAND);
                done = true;
            }
        }
        if (!access.current(pos, chunk, state)) return false;
        if (Placement.direct(pos, chunk, state)) {
            if (!Placement.removeStatic(access.world, pos, chunk, state, player, batch)) return false;
        } else if (!block.removedByPlayer(state, access.world, pos, player, !creative)) return false;
        block.onPlayerDestroy(access.world, pos, state);
        if (!creative) drops.harvest(pos, state, tile, harvestedWith);
        return !state.equals(chunk.getBlockState(pos));
    }

    private boolean interact(BlockPos pos, IBlockState state, Chunk chunk) {
        IRightClickHandler handler = search.handler;
        if (handler == null) return false;
        EnumFacing face = search.face;
        if (!handler.preview(player, pos, state, face)) return false;
        drops.begin();
        try {
            PlayerInteractEvent.RightClickBlock event = ForgeHooks.onRightClickBlock(player, EnumHand.MAIN_HAND,
                pos, face, new Vec3d(pos).add(0.5, 0.5, 0.5));
            if (event.isCanceled()) return event.getCancellationResult() == EnumActionResult.SUCCESS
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
