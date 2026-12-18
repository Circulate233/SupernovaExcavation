package com.circulation.excavation.server;

import com.circulation.excavation.api.IRightClickHandler;
import com.circulation.excavation.interaction.BucketFill;
import com.circulation.excavation.interaction.Interactions;
import com.circulation.excavation.network.Messages;
import com.circulation.excavation.selection.Groups;
import com.circulation.excavation.selection.Rules;
import com.circulation.excavation.selection.Shape;
import com.circulation.excavation.selection.Tools;
import com.circulation.excavation.selection.Traversal;
import com.circulation.excavation.Settings;
import com.circulation.excavation.SupernovaExcavation;
import com.circulation.excavation.world.WorldAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class ServerEvents {
    public static final ServerEvents INSTANCE = new ServerEvents();
    private final Map<UUID, Session> sessions = new LinkedHashMap<>();
    private final ArrayList<Session> runnable = new ArrayList<>();
    private final WorldBatch batch = new WorldBatch();
    private final TickBudget budget = new TickBudget(batch::budgetTime);
    private Rules rules;
    private boolean operating;
    private volatile boolean invalidated;
    private long tick;
    private long startCost;

    private ServerEvents() {
    }

    @SubscribeEvent
    public void start(ServerStartedEvent event) {
        tick = 0;
        startCost = 0;
        invalidated = false;
        rules = new Rules(new Settings.Server());
    }

    public void invalidate() {
        invalidated = true;
    }

    @SubscribeEvent
    public void tags(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) invalidate();
    }

    private void reload() {
        invalidated = false;
        for (Session s : sessions.values()) {
            stop(s, true);
            s.clicked = null;
            s.excluded.clear();
        }
        rules = new Rules(new Settings.Server());
    }

    @SubscribeEvent
    public void shutdown(ServerStoppedEvent event) {
        for (Session session : sessions.values()) stop(session, false);
        sessions.clear();
        runnable.clear();
        settle();
        batch.releaseBuffers();
        Traversal.releaseTileCache();
        rules = null;
    }

    @SubscribeEvent
    public void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        sessions.put(player.getUUID(), new Session());
    }

    @SubscribeEvent
    public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity().level().isClientSide) return;
        Session s = sessions.remove(event.getEntity().getUUID());
        if (s != null) stop(s, false);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer) reset(event.getEntity().getUUID());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void changedMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getCurrentGameMode() != event.getNewGameMode())
            reset(player.getUUID());
    }

    @SubscribeEvent
    public void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!event.getEntity().level().isClientSide) reset(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) return;
        for (Session s : sessions.values()) {
            if (s.task != null && s.task.access.world == event.getLevel()) stop(s, false);
            if (s.history != null && s.history.world == event.getLevel()) s.history = null;
        }
        if (batch.hasPending()) settle();
    }

    private void reset(UUID id) {
        Session s = sessions.get(id);
        if (s == null) return;
        s.clicked = null;
        stop(s, false);
    }

    public void preferences(ServerPlayer player, String[] blocks, String[] tags) {
        Session s = sessions.get(player.getUUID());
        if (s == null) return;
        stop(s, true);
        s.excluded = blocks.length == 0 && tags.length == 0 ? Groups.EMPTY : new Groups(blocks, tags);
    }

    public void input(ServerPlayer player, boolean left, boolean right, Shape shape, Settings.Match mode,
                      boolean tiles, boolean reload) {
        Session s = sessions.get(player.getUUID());
        if (s == null) return;
        if (!shape.enabled(rules.config)) shape = Shape.SHAPELESS;
        if (reload || s.task instanceof Chain chain && (s.shape != shape || s.match != mode || s.tiles != tiles
            || (chain.search.handler == null ? !left : !right))) stop(s, true);
        s.left = left;
        s.right = right;
        s.shape = shape;
        s.match = mode;
        s.tiles = tiles;
    }

    public void undo(ServerPlayer player) {
        Session s = sessions.get(player.getUUID());
        if (s == null || s.task != null) return;
        if (s.history == null || !s.history.valid(player, tick)) {
            s.history = null;
            player.displayClientMessage(Component.translatable("nove_excavation.undo.empty"), true);
        } else if (s.history.confirmUntil <= tick) {
            s.history.confirmUntil = tick + 60;
            player.displayClientMessage(Component.translatable("nove_excavation.undo.confirm"), true);
        } else {
            s.task = new Undo(player, s.history);
            s.history = null;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void click(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getLevel().isClientSide || operating || !(event.getEntity() instanceof ServerPlayer player)
            || player instanceof FakePlayer)
            return;
        Session s = sessions.get(player.getUUID());
        if (s == null) return;
        s.clicked = null;
        if (s.task != null || event.getFace() == null || event.getUseItem() == Event.Result.DENY
            || event.getUseBlock() == Event.Result.DENY) return;
        BlockPos pos = event.getPos().immutable();
        s.clicked = pos;
        s.face = event.getFace();
        if (!s.left || !player.isCreative() || !player.canReach(pos, 1.5)) return;
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty() || held.getItem().canAttackBlock(player.level().getBlockState(pos), player.level(), pos, player)) return;
        WorldAccess access = new WorldAccess(player.serverLevel());
        BlockState state = access.state(pos);
        if (state == null || !eligible(player, access, pos, state, s)) return;
        event.setCanceled(true);
        try {
            MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(player.serverLevel(), pos, state, player));
        } finally {
            s.clicked = null;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void block(BlockEvent.BreakEvent event) {
        if (operating || event.getLevel().isClientSide()) return;
        if (!(event.getPlayer() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
        Session s = sessions.get(player.getUUID());
        if (player.level() != event.getLevel() || s == null || s.task != null || !s.left || s.face == null || !event.getPos().equals(s.clicked)) return;
        s.clicked = null;
        WorldAccess access = new WorldAccess(player.serverLevel());
        if (!eligible(player, access, event.getPos(), event.getState(), s)) return;
        Tools.Cache checks = new Tools.Cache();
        if (checks.check(player, event.getPos(), event.getState()) == Tools.Mining.DENIED) return;
        int xp = event.getExpToDrop();
        event.setCanceled(true);
        startChain(s, player, access, event.getPos(), event.getState(), s.face, null, xp, checks);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void right(PlayerInteractEvent.RightClickBlock event) {
        ServerPlayer player = manualPlayer(event);
        if (player == null) return;
        Session s = sessions.get(player.getUUID());
        if (s == null || s.left || !s.right || event.getFace() == null) return;
        if (rules.config.maxBlocks > 0 && BucketFill.trace(player) != null) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.PASS);
            return;
        }
        if (s.task != null) return;
        WorldAccess access = new WorldAccess(player.serverLevel());
        BlockPos pos = event.getPos();
        BlockState state = access.state(pos);
        if (state == null || !eligible(player, access, pos, state, s)) return;
        IRightClickHandler handler = Interactions.select(player, pos, state, event.getFace());
        if (handler == null) return;
        event.setCanceled(true);
        boolean success = startChain(s, player, access, pos, state, event.getFace(), handler, 0, null);
        event.setCancellationResult(success ? InteractionResult.SUCCESS : InteractionResult.FAIL);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void fill(PlayerInteractEvent.RightClickItem event) {
        if (operating || event.getLevel().isClientSide || event.getHand() != InteractionHand.MAIN_HAND
            || !(event.getEntity() instanceof ServerPlayer player) || rules.config.maxBlocks == 0) return;
        Session s = sessions.get(player.getUUID());
        if (s == null || s.left || !s.right) return;
        BlockHitResult hit = BucketFill.trace(player);
        if (hit == null) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        if (s.task != null || !Tools.available(player, rules.config)) return;
        WorldAccess access = new WorldAccess(player.serverLevel());
        BlockPos pos = hit.getBlockPos();
        BlockState state = access.state(pos);
        if (state == null || rules.blocked(state, s.excluded) || !access.neighborsLoaded(pos)) return;
        IRightClickHandler handler = Interactions.select(player, pos, state, hit.getDirection());
        if (handler != null && startChain(s, player, access, pos, state, hit.getDirection(), handler, 0, null))
            event.setCancellationResult(InteractionResult.SUCCESS);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void harvest(PlayerInteractEvent.RightClickBlock event) {
        ServerPlayer player = manualPlayer(event);
        if (player == null || !rules.config.singleCropHarvest || event.getFace() == null) return;
        Session s = sessions.get(player.getUUID());
        if (s == null || s.left || s.right || s.task != null) return;
        BlockPos pos = event.getPos();
        WorldAccess access = new WorldAccess(player.serverLevel());
        BlockState state = access.state(pos);
        if (state == null || !Interactions.mature(state) || !access.neighborsLoaded(pos)
            || !player.serverLevel().mayInteract(player, pos) || !player.mayUseItemAt(pos, event.getFace(), event.getItemStack()))
            return;
        operating = true;
        try {
            if (Chain.single(player, pos, state, event.getFace(), rules.config.spawnDrops)) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
            }
        } finally {
            operating = false;
        }
    }

    @Nullable
    private ServerPlayer manualPlayer(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide || operating || event.getHand() != InteractionHand.MAIN_HAND
            || !(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
            || player.isSpectator() || event.getUseBlock() == Event.Result.DENY
            || event.getUseItem() == Event.Result.DENY) return null;
        return player;
    }

    private boolean eligible(ServerPlayer player, WorldAccess access, BlockPos pos, BlockState state, Session s) {
        return rules.config.maxBlocks > 0 && Tools.available(player, rules.config)
            && access.chunk(pos) != null && !access.air(pos, state) && !WorldAccess.fluid(state)
            && !rules.blocked(state, s.excluded) && Traversal.pairAllowed(access, pos, state, rules, s.excluded)
            && access.neighborsLoaded(pos);
    }

    private boolean startChain(Session s, ServerPlayer player, WorldAccess access, BlockPos pos, BlockState state,
                               Direction face, @Nullable IRightClickHandler handler, int xp, @Nullable Tools.Cache checks) {
        long start = System.nanoTime();
        operating = true;
        try {
            if (!s.shape.enabled(rules.config)) s.shape = Shape.SHAPELESS;
            Traversal search = new Traversal(player, access, pos, state, face, s.shape, rules,
                s.excluded, s.match, s.tiles, handler);
            Chain task = new Chain(player, search, rules.config, checks);
            s.task = task;
            if (!task.start(batch, xp, tick)) {
                s.task = null;
                task.finish();
                return false;
            }
            if (handler == null) s.history = null;
            if (task.done || !task.valid()) stop(s, true);
            return true;
        } catch (RuntimeException e) {
            SupernovaExcavation.LOGGER.error("Failed to start excavation at {}", pos, e);
            stop(s, true);
            return false;
        } finally {
            startCost += System.nanoTime() - start;
            operating = false;
        }
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || rules == null) return;
        tick++;
        if (invalidated) {
            reload();
            Messages.sync(event.getServer());
        }
        long start = System.nanoTime() - startCost;
        startCost = 0;
        if (sessions.isEmpty() && !batch.hasPending()) return;
        MinecraftServer server = event.getServer();
        ProfilerFiller profiler = server.getProfiler();
        profiler.push("nove_excavation");
        operating = true;
        try {
            for (Map.Entry<UUID, Session> entry : sessions.entrySet()) {
                Session s = entry.getValue();
                if (s.history != null) {
                    ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                    if (player == null || !s.history.valid(player, tick)) s.history = null;
                }
                if (s.task == null) continue;
                if (!s.task.valid()) stop(s, true);
                else if (s.task.ready(tick)) runnable.add(s);
            }
            profiler.push("operations");
            try {
                budget.run(start, TimeUnit.MILLISECONDS.toNanos(rules.config.tickBudgetMillis),
                    runnable, this::advance);
            } finally {
                profiler.pop();
            }
        } finally {
            runnable.clear();
            try {
                profiler.push("lighting");
                try {
                    batch.flushLighting();
                } finally {
                    profiler.popPush("notifications");
                    try {
                        batch.flushNotifications();
                    } finally {
                        profiler.pop();
                    }
                }
                if (!hasTask()) batch.releaseBuffers();
            } finally {
                operating = false;
                profiler.pop();
            }
        }
    }

    private boolean advance(Session s, TickBudget.Slice slice) {
        Task task = s.task;
        if (task == null || !task.ready(tick)) return false;
        try {
            boolean again = task.advance(slice, batch, tick);
            if (s.task != task) return false;
            if (!task.done && task.valid()) return again;
        } catch (RuntimeException failure) {
            SupernovaExcavation.LOGGER.error("Excavation failed for {}", task.player.getName(), failure);
        }
        stop(s, true);
        return false;
    }

    private void settle() {
        try {
            batch.flushLighting();
        } finally {
            batch.flushNotifications();
        }
    }

    private boolean hasTask() {
        for (Session session : sessions.values()) if (session.task != null) return true;
        return false;
    }

    private void stop(Session s, boolean keepHistory) {
        Task task = s.task;
        s.task = null;
        if (!keepHistory) s.history = null;
        if (task == null) return;
        task.done = true;
        task.finish();
        if (keepHistory && task instanceof Chain chain && chain.samePlayer()) {
            History history = chain.history;
            if (history != null) {
                history.expires = tick + 600;
                s.history = history.size() == 0 ? null : history;
            }
        }
    }

    private static final class Session {
        boolean left, right, tiles = true;
        Shape shape = Shape.SHAPELESS;
        Settings.Match match = Settings.Match.PARTIAL;
        Groups excluded = Groups.EMPTY;
        BlockPos clicked;
        Direction face;
        Task task;
        History history;
    }
}
