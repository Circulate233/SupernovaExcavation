package com.circulation.excavation.client;

import com.circulation.excavation.interaction.BucketFill;
import com.circulation.excavation.network.Messages;
import com.circulation.excavation.selection.Groups;
import com.circulation.excavation.selection.Rules;
import com.circulation.excavation.selection.Shape;
import com.circulation.excavation.selection.Traversal;
import com.circulation.excavation.Settings;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.glfw.GLFW;

import java.util.Arrays;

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
    private String[] lastBlocks = {}, lastTags = {};
    private volatile boolean settingsChanged = true;
    private final Preview preview = new Preview();
    private Messages.Input sent;
    private Rules rules;
    private Object level;
    private boolean tileDown;
    private volatile boolean invalidated;

    public void register(RegisterKeyMappingsEvent event) {
        event.register(mine);
        event.register(use);
        event.register(undo);
        event.register(match);
        event.register(tile);
    }

    public void reload() {
        settingsChanged = true;
        invalidated = true;
    }

    @SubscribeEvent
    public void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        Traversal.releaseTileCache();
        lastBlocks = lastTags = new String[0];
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
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) update(true);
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
            if (!Arrays.equals(lastBlocks, blocks) || !Arrays.equals(lastTags, tags))
                Messages.send(new Messages.Exclusions(blocks, tags));
            excluded = nonEmpty ? new Groups(blocks, tags) : Groups.EMPTY;
            lastBlocks = blocks;
            lastTags = tags;
        }
        boolean active = mc.screen == null && mc.isWindowActive() && mc.player.isAlive();
        boolean right = !mine.isDown() && use.isDown();
        boolean held = active && (mine.isDown() || right);
        while (undo.consumeClick()) if (active) Messages.send(new Messages.Undo());
        boolean toggle = tile.isDown() && !tileDown;
        tileDown = tile.isDown();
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
        if (!preview.visible || mc.player == null || sent == null || event.getScrollDelta() == 0) return;
        boolean shape = mc.player.isShiftKeyDown();
        boolean mode = !sent.right() && match.isDown();
        if (!shape && !mode) return;
        int direction = event.getScrollDelta() > 0 ? -1 : 1;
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
        if (event.isPickBlock() && preview.visible && mine.isDown() && tile.same(event.getKeyMapping())) event.setCanceled(true);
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
