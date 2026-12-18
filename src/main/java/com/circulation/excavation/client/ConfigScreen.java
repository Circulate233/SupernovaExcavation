package com.circulation.excavation.client;

import com.circulation.excavation.selection.Shape;
import com.circulation.excavation.server.ServerEvents;
import com.circulation.excavation.Settings;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class ConfigScreen extends Screen {
    private final Screen parent;
    private final Controls controls;
    private final Map<ForgeConfigSpec.ConfigValue<?>, Object> edits = new LinkedHashMap<>();
    private final List<Component> labels = new ArrayList<>();
    private boolean server;
    private int page;
    private int left, fieldX;

    public ConfigScreen(Screen parent, Controls controls) {
        super(Component.literal("SupernovaExcavation"));
        this.parent = parent;
        this.controls = controls;
    }

    @Override
    protected void init() {
        disabled.clear();
        edits.values().removeIf(Objects::isNull);
        int w = Math.min(width - 24, 460);
        left = (width - w) / 2;
        fieldX = left + w / 2;
        int rows = Math.max(1, (height - 100) / 24);
        var spec = server ? Settings.SERVER_SPEC : Settings.CLIENT_SPEC;
        var entries = new ArrayList<>(spec.getValues().valueMap().entrySet());
        int last = (entries.size() - 1) / rows;
        page = Math.min(last, page);
        Button local = button(left, 26, w / 2 - 2, text("client"), b -> select(false));
        Button world = button(fieldX + 2, 26, w / 2 - 2, text("server"), b -> select(true));
        local.active = server;
        world.active = !server && minecraft.hasSingleplayerServer() && Settings.SERVER_SPEC.isLoaded();
        if (!world.active && !server) world.setTooltip(Tooltip.create(text("worldRequired")));
        int bottom = height - 29;
        button(left, bottom, 24, Component.literal("<"), b -> change(-1)).active = page > 0;
        button(left + 27, bottom, 24, Component.literal(">"), b -> change(1)).active = page < last;
        cancel = button(left + 56, bottom, w / 3 - 20, CommonComponents.GUI_CANCEL, b -> onClose());
        button(left + w - w / 3, bottom, w / 3, CommonComponents.GUI_DONE, b -> save());
        labels.clear();
        for (int i = page * rows; i < Math.min(entries.size(), (page + 1) * rows); i++) {
            var entry = entries.get(i);
            var value = (ForgeConfigSpec.ConfigValue<?>) entry.getValue();
            String key = (server ? "server." : "client.") + entry.getKey();
            int y = 54 + labels.size() * 24;
            labels.add(text(key));
            Object selected = edits.getOrDefault(value, value.get());
            Component hint = text(key + ".tooltip");
            int fieldWidth = left + w - fieldX;
            if (selected instanceof Boolean || selected instanceof Shape) {
                Button field = button(fieldX, y, fieldWidth, display(selected), b -> {
                    Object old = edits.getOrDefault(value, value.get());
                    Object next = old instanceof Shape shape ? Shape.values()[(shape.ordinal() + 1) % Shape.values().length] : !((Boolean) old);
                    edits.put(value, next);
                    b.setMessage(display(next));
                });
                field.setTooltip(Tooltip.create(hint));
            } else {
                boolean list = selected instanceof List<?>;
                var field = addRenderableWidget(new EditBox(font, fieldX, y, fieldWidth, 20, text(key)));
                field.setMaxLength(list ? 32767 : 11);
                field.setValue(list ? String.join(";", ((List<?>) selected).stream().map(Object::toString).toList()) : selected.toString());
                field.setTooltip(Tooltip.create(list ? hint.copy().append("\n").append(text("listHelp")) : hint));
                ForgeConfigSpec.ValueSpec validator = spec.getSpec().get(value.getPath());
                field.setResponder(raw -> {
                    Object parsed = null;
                    try {
                        parsed = list ? Arrays.stream(raw.split(";")).map(String::trim).filter(part -> !part.isEmpty()).toList()
                            : Integer.parseInt(raw);
                        if (!validator.test(parsed)) parsed = null;
                    } catch (NumberFormatException ignored) {
                    }
                    field.setTextColor(parsed == null ? 0xff6666 : 0xe0e0e0);
                    edits.put(value, parsed);
                    boolean valid = !edits.containsValue(null);
                    for (var widget : children()) if (widget instanceof Button button) {
                        if (!valid && button.active && button != cancel) {
                            disabled.add(button);
                            button.active = false;
                        }
                    }
                    if (valid) {
                        disabled.forEach(button -> button.active = true);
                        disabled.clear();
                    }
                });
            }
        }
    }

    private Button cancel;
    private final List<Button> disabled = new ArrayList<>();

    private Button button(int x, int y, int w, Component label, Button.OnPress action) {
        return addRenderableWidget(Button.builder(label, action).bounds(x, y, w, 20).build());
    }

    private Component text(String key) {
        return Component.translatable("nove_excavation.config." + key);
    }

    private Component display(Object value) {
        return value instanceof Shape shape ? Component.translatable(shape.translation)
            : (Boolean) value ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF;
    }

    private void select(boolean world) {
        server = world;
        page = 0;
        rebuildWidgets();
    }

    private void change(int offset) {
        page += offset;
        rebuildWidgets();
    }

    @SuppressWarnings("unchecked")
    private void save() {
        boolean local = false, world = false;
        for (var entry : edits.entrySet()) {
            var value = (ForgeConfigSpec.ConfigValue<Object>) entry.getKey();
            if (entry.getValue() == null || entry.getValue().equals(value.get())) continue;
            if (Settings.CLIENT_SPEC.getValues().valueMap().containsValue(value)) local = true;
            else if (minecraft.hasSingleplayerServer() && Settings.SERVER_SPEC.isLoaded()) world = true;
            else continue;
            value.set(entry.getValue());
        }
        if (local) Settings.CLIENT_SPEC.save();
        if (world) {
            Settings.SERVER_SPEC.save();
            ServerEvents.INSTANCE.invalidate();
        }
        if (local || world) controls.reload();
        onClose();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics gui, int x, int y, float delta) {
        renderBackground(gui);
        gui.drawCenteredString(font, title, width / 2, 8, 0xffffff);
        for (int i = 0; i < labels.size(); i++)
            gui.drawString(font, font.plainSubstrByWidth(labels.get(i).getString(), fieldX - left - 5), left, 60 + i * 24, 0xffffff);
        super.render(gui, x, y, delta);
    }
}
