package com.circulation.excavation.client;

import com.circulation.excavation.Settings;
import com.circulation.excavation.interaction.BucketFill;
import com.circulation.excavation.network.Messages;
import com.circulation.excavation.selection.Groups;
import com.circulation.excavation.selection.Rules;
import com.circulation.excavation.selection.Shape;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.lwjgl.glfw.GLFW;

public final class Controls {
    private static final String CATEGORY = "key.categories.nove_excavation";
    private final KeyMapping mine = new KeyMapping("key.nove_excavation.mine", GLFW.GLFW_KEY_GRAVE_ACCENT, CATEGORY);
    private final KeyMapping match = new KeyMapping("key.nove_excavation.match", GLFW.GLFW_KEY_LEFT_CONTROL, CATEGORY);
    private final KeyMapping tile = new KeyMapping("key.nove_excavation.tiles", InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_MIDDLE, CATEGORY);
    static final int SHAPE = 1, MATCH = 2;
    private final KeyMapping use = new KeyMapping("key.nove_excavation.use", GLFW.GLFW_KEY_BACKSLASH, CATEGORY);
    private final KeyMapping undo = new KeyMapping("key.nove_excavation.undo", GLFW.GLFW_KEY_U, CATEGORY);
    private final MatchPreferences preferences = new MatchPreferences();
    private final Hud hud = new Hud(preferences);
    private Groups excluded = Groups.EMPTY;
    private boolean synced;
    private volatile boolean settingsChanged = true;
    private final Preview preview = new Preview();
    private Messages.Input sent;
    private Rules rules;
    private Object level;
    private volatile boolean invalidated;

    public void register(RegisterKeyMappingsEvent event) {
        IKeyConflictContext adjusting = new IKeyConflictContext() {
            @Override
            public boolean isActive() {
                return preview.visible && mine.isDown() && KeyConflictContext.IN_GAME.isActive();
            }

            @Override
            public boolean conflicts(IKeyConflictContext other) {
                return other == this || other == KeyConflictContext.IN_GAME;
            }
        };
        match.setKeyConflictContext(adjusting);
        tile.setKeyConflictContext(adjusting);
        var options = Minecraft.getInstance().options;
        share(options.keySprint, adjusting);
        share(options.keyPickItem, adjusting);
        event.register(mine);
        event.register(use);
        event.register(undo);
        event.register(match);
        event.register(tile);
    }

    private void share(KeyMapping vanilla, IKeyConflictContext adjusting) {
        IKeyConflictContext original = vanilla.getKeyConflictContext();
        vanilla.setKeyConflictContext(new IKeyConflictContext() {
            @Override
            public boolean isActive() {
                return original.isActive() && !(adjusting.isActive()
                    && (match.isActiveAndMatches(vanilla.getKey()) || tile.isActiveAndMatches(vanilla.getKey())));
            }

            @Override
            public boolean conflicts(IKeyConflictContext other) {
                return other != adjusting && original.conflicts(other);
            }
        });
    }

    public void reload() {
        settingsChanged = true;
        invalidated = true;
    }

    @SubscribeEvent
    public void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        synced = false;
        settingsChanged = true;
        sent = null;
        level = null;
        rules = null;
        excluded = Groups.EMPTY;
        preview.reset();
    }

    @SubscribeEvent
    public void tags(TagsUpdatedEvent event) {
        invalidated = true;
    }

    @SubscribeEvent
    public void tick(ClientTickEvent.Post event) {
        update(true);
    }

    private void update(boolean refreshPreview) {
        Minecraft mc = Minecraft.getInstance();
        if (level != mc.level || invalidated) {
            invalidated = false;
            level = mc.level;
            excluded.clear();
            rules = null;
            preview.reset();
        }
        if (mc.player == null || mc.level == null || mc.getConnection() == null || !Settings.SERVER_SPEC.isLoaded()) return;
        boolean reload = settingsChanged;
        if (reload) {
            settingsChanged = false;
            String[] blocks = Settings.BLOCKS.get().toArray(String[]::new);
            String[] tags = Settings.TAG_BLACKLIST.get().toArray(String[]::new);
            boolean nonEmpty = blocks.length + tags.length != 0;
            if (nonEmpty || synced) Messages.send(new Messages.Exclusions(blocks, tags));
            excluded = nonEmpty ? new Groups(blocks, tags) : Groups.EMPTY;
            synced = nonEmpty;
        }
        boolean active = mc.screen == null && mc.isWindowActive() && mc.player.isAlive();
        boolean right = !mine.isDown() && use.isDown();
        boolean held = active && (mine.isDown() || right);
        while (undo.consumeClick()) if (active) Messages.send(new Messages.Undo());
        boolean toggle = false;
        while (tile.consumeClick()) toggle = !toggle;
        if (!held || right || !preview.visible) {
            match.setDown(false);
            tile.setDown(false);
        }
        if (!held && sent == null) return;
        if (rules == null) rules = new Rules(new Settings.Server());
        if (toggle && held && !right && preview.visible) {
            preferences.tiles = !preferences.tiles;
            preferences.save();
        }
        Shape shape = Settings.SHAPE.get();
        if (!shape.enabled(rules.config)) shape = Shape.SHAPELESS;
        Messages.Input input = new Messages.Input(held, shape, preferences.mode, preferences.tiles, right, false);
        if (!input.equals(sent) || reload) {
            Messages.send(reload ? new Messages.Input(held, shape, preferences.mode, preferences.tiles, right, true) : input);
            sent = held ? input : null;
            preview.reset();
        }
        if (!refreshPreview) return;
        BlockHitResult hit = right ? BucketFill.trace(mc.player) : null;
        if (hit == null && mc.hitResult instanceof BlockHitResult target) hit = target;
        if (held && hit != null && hit.getType() == HitResult.Type.BLOCK)
            preview.update(mc.player, hit, rules, excluded, input);
        else preview.reset();
    }

    private boolean filling(PlayerInteractEvent event) {
        return event.getLevel().isClientSide && event.getHand() == InteractionHand.MAIN_HAND
            && sent != null && sent.right() && rules != null && rules.config.maxBlocks > 0
            && BucketFill.trace(event.getEntity()) != null;
    }

    @SubscribeEvent
    public void useBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!filling(event)) return;
        event.setCancellationResult(InteractionResult.PASS);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void useBucket(PlayerInteractEvent.RightClickItem event) {
        if (!filling(event)) return;
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void scroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!preview.visible || mc.player == null || sent == null || event.getScrollDeltaY() == 0) return;
        boolean shape = mc.player.isShiftKeyDown();
        boolean mode = !sent.right() && match.isDown();
        if (!shape && !mode) return;
        int direction = event.getScrollDeltaY() > 0 ? -1 : 1;
        if (shape) {
            Settings.SHAPE.set(sent.shape().next(direction, rules.config));
            Settings.CLIENT_SPEC.save();
        }
        if (mode) {
            Settings.Match[] values = Settings.Match.values();
            preferences.mode = values[Math.floorMod(preferences.mode.ordinal() + direction, values.length)];
            preferences.save();
        }
        update(true);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void interact(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isAttack() || event.isUseItem()) update(false);
    }

    @SubscribeEvent
    public void render(RenderLevelStageEvent event) {
        if (preview.visible && event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) preview.outline.draw(event);
    }

    @SubscribeEvent
    public void hud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (sent == null || !preview.visible || mc.options.hideGui) return;
        int active = (mc.player != null && mc.player.isShiftKeyDown() ? SHAPE : 0)
            | (!sent.right() && match.isDown() ? MATCH : 0);
        hud.draw(mc, event.getGuiGraphics(), rules.config, preview, active, match, tile, undo, sent.shape());
    }
}
