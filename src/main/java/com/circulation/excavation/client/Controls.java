package com.circulation.excavation.client;

import com.circulation.excavation.Reference;
import com.circulation.excavation.Settings;
import com.circulation.excavation.interaction.BucketFill;
import com.circulation.excavation.network.Messages;
import com.circulation.excavation.selection.Groups;
import com.circulation.excavation.selection.Rules;
import com.circulation.excavation.selection.Shape;
import com.circulation.excavation.selection.Traversal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.client.settings.IKeyConflictContext;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import org.lwjgl.input.Keyboard;

public final class Controls {
    static final int SHAPE = 1;
    static final int MATCH = 2;

    private final Minecraft mc = Minecraft.getMinecraft();
    private final KeyBinding left = bind("mine", Keyboard.KEY_GRAVE);
    private final KeyBinding right = bind("use", Keyboard.KEY_BACKSLASH);
    private final KeyBinding undo = bind("undo", Keyboard.KEY_U);
    private final KeyBinding match = bind("match", Keyboard.KEY_LCONTROL);
    private final KeyBinding tiles = bind("tiles", -98);
    private final MatchPreferences preferences = new MatchPreferences(mc.gameDir);
    private final Preview preview = new Preview();
    private final Hud overlay = new Hud();
    private Rules rules;
    private Groups exclusions = Groups.EMPTY;
    private boolean hasBlacklist, mining, using;

    public Controls() {
        IKeyConflictContext adjusting = new IKeyConflictContext() {
            @Override
            public boolean isActive() {
                return (mining || using) && preview.visible && mc.inGameHasFocus && mc.currentScreen == null;
            }

            @Override
            public boolean conflicts(IKeyConflictContext other) {
                return other == this || other == KeyConflictContext.IN_GAME;
            }
        };
        match.setKeyConflictContext(adjusting);
        tiles.setKeyConflictContext(adjusting);
        share(mc.gameSettings.keyBindSprint);
        share(mc.gameSettings.keyBindPickBlock);
    }

    private static KeyBinding bind(String name, int key) {
        KeyBinding result = new KeyBinding("key.nove_excavation." + name, key, Reference.MOD_NAME);
        ClientRegistry.registerKeyBinding(result);
        return result;
    }

    private void share(KeyBinding vanilla) {
        IKeyConflictContext original = vanilla.getKeyConflictContext();
        vanilla.setKeyConflictContext(new IKeyConflictContext() {
            @Override
            public boolean isActive() {
                int code = vanilla.getKeyCode();
                return original.isActive() && !(code == match.getKeyCode() && match.isKeyDown())
                    && !(code == tiles.getKeyCode() && tiles.isKeyDown());
            }

            @Override
            public boolean conflicts(IKeyConflictContext other) {
                return other != match.getKeyConflictContext() && original.conflicts(other);
            }
        });
    }

    private int adjustments() {
        return (mc.player.isSneaking() ? SHAPE : 0) | (match.isKeyDown() ? MATCH : 0);
    }

    public void receive(Settings.Server config) {
        mc.addScheduledTask(() -> {
            boolean login = rules == null;
            rules = new Rules(config);
            if (!Settings.client.shape.enabled(config)) save(Shape.SHAPELESS);
            if (login) updateBlacklist();
            Messages.input(mining, using, false);
            preview.invalidate();
        });
    }

    public void reload() {
        if (rules == null) return;
        if (!Settings.client.shape.enabled(rules.config)) save(Shape.SHAPELESS);
        updateBlacklist();
        Messages.input(mining, using, true);
        preview.invalidate();
    }

    private void updateBlacklist() {
        Settings.Client settings = Settings.client;
        boolean nonEmpty = settings.blockBlacklist.length != 0 || settings.oreBlacklist.length != 0;
        exclusions = nonEmpty ? new Groups(settings.blockBlacklist, settings.oreBlacklist) : Groups.EMPTY;
        if (nonEmpty || hasBlacklist) Messages.exclusions();
        hasBlacklist = nonEmpty;
    }

    @SubscribeEvent
    public void disconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        mc.addScheduledTask(() -> {
            rules = null;
            exclusions = Groups.EMPTY;
            hasBlacklist = mining = using = false;
            preview.reset();
            Traversal.releaseTileCache();
        });
    }

    private void save(Shape shape) {
        Settings.client.shape = shape;
        ConfigManager.sync(Reference.MOD_ID, Config.Type.INSTANCE);
    }

    private void keys() {
        if (rules == null || mc.player == null) return;
        boolean down = mc.currentScreen == null && mc.inGameHasFocus;
        boolean l = down && left.isKeyDown(), r = down && right.isKeyDown();
        if (l != mining || r != using) {
            mining = l;
            using = r;
            Messages.input(l, r, false);
            if (!l && !r) preview.reset();
            else if (mc.world != null) preview.update(mc, rules, exclusions, !mining);
        }
        while (tiles.isPressed()) {
            if (!(l || r) || mc.world == null) continue;
            preview.update(mc, rules, exclusions, !mining);
            if (!preview.visible) continue;
            Settings.client.matchTiles = !Settings.client.matchTiles;
            preferences.save();
            refreshSelection();
        }
        while (undo.isPressed()) if (down) Messages.undo();
    }

    @SubscribeEvent
    public void keyboard(InputEvent.KeyInputEvent event) {
        keys();
    }

    @SubscribeEvent
    public void mouse(InputEvent.MouseInputEvent event) {
        keys();
    }

    private boolean filling(PlayerInteractEvent event) {
        return event.getWorld().isRemote && event.getEntityPlayer() == mc.player && event.getHand() == EnumHand.MAIN_HAND
            && using && !mining && rules != null && rules.config.maxBlocks > 0 && BucketFill.trace(mc.player) != null;
    }

    @SubscribeEvent
    public void bucketBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!filling(event)) return;
        event.setCanceled(true);
        event.setCancellationResult(EnumActionResult.PASS);
    }

    @SubscribeEvent
    public void bucketItem(PlayerInteractEvent.RightClickItem event) {
        if (!filling(event)) return;
        event.setCanceled(true);
        event.setCancellationResult(EnumActionResult.SUCCESS);
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        keys();
        if (rules != null && mc.world != null && mc.player != null && (mining || using))
            preview.update(mc, rules, exclusions, !mining);
    }

    @SubscribeEvent
    public void wheel(MouseEvent event) {
        if (event.getDwheel() == 0 || rules == null || mc.player == null || mc.world == null
            || mc.currentScreen != null || !mc.inGameHasFocus || !(mining || using)) return;
        preview.update(mc, rules, exclusions, !mining);
        if (!preview.visible) return;
        int active = adjustments();
        if (active == 0) return;
        event.setCanceled(true);
        int direction = event.getDwheel() > 0 ? -1 : 1;
        if ((active & SHAPE) != 0) save(Settings.client.shape.next(direction, rules.config));
        if ((active & MATCH) != 0) {
            Settings.client.matching = Settings.client.matching.next(direction);
            preferences.save();
        }
        refreshSelection();
    }

    private void refreshSelection() {
        preview.invalidate();
        Messages.input(mining, using, false);
        preview.update(mc, rules, exclusions, !mining);
    }

    @SubscribeEvent
    public void hud(RenderGameOverlayEvent.Post event) {
        if (event.getType() == RenderGameOverlayEvent.ElementType.ALL && preview.visible && rules != null
            && mc.player != null && !mc.gameSettings.hideGUI)
            overlay.draw(mc, event.getResolution(), rules.config, preview, adjustments(), match, tiles, undo);
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        if (preview.visible && mc.getRenderViewEntity() != null)
            preview.outline.draw(mc.getRenderViewEntity(), event.getPartialTicks());
    }
}
