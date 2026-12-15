package com.circulation.excavation.client;

import com.circulation.excavation.Settings;
import com.circulation.excavation.selection.Shape;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.KeyBinding;

final class Hud {
    private static final int[][] ICONS = {
        {0x000, 0x380, 0x280, 0x2fc, 0x104, 0x745, 0x45d, 0x741, 0x05f, 0x050, 0x070, 0x000},
        {0xe07, 0x801, 0xa65, 0x168, 0x0f0, 0x39c, 0x39c, 0x0f0, 0x168, 0xa65, 0x801, 0xe07},
        {0x000, 0x03f, 0x061, 0x0a1, 0x121, 0x23f, 0x7e2, 0x444, 0x448, 0x450, 0x7e0, 0x000},
        {0x0ff, 0x181, 0x281, 0x481, 0xff1, 0x913, 0x915, 0xff9, 0x912, 0x914, 0xff8, 0x000},
        {0x000, 0x7ff, 0x491, 0x491, 0x7ff, 0x491, 0x491, 0x7ff, 0x491, 0x491, 0x7ff, 0x000},
        {0x000, 0x600, 0x500, 0x280, 0x140, 0x0a0, 0x050, 0x02a, 0x016, 0x00e, 0x03e, 0x000},
        {0x000, 0x03e, 0x00e, 0x016, 0x02a, 0x050, 0x0a0, 0x140, 0x280, 0x500, 0x600, 0x000}
    };

    private final Column shapes = new Column(5);
    private final Column blocks = new Column(3);
    private final String[] shortcuts = new String[4];
    private final String[] details = new String[4];

    private static void icon(Shape shape, int x, int y, int color) {
        int[] rows = ICONS[shape.ordinal()];
        for (int row = 0; row < rows.length; row++) {
            int bits = rows[row];
            for (int i = 0; i < 12; ) {
                if ((bits & (2048 >> i)) == 0) {
                    i++;
                    continue;
                }
                int start = i++;
                while (i < 12 && (bits & (2048 >> i)) != 0) i++;
                Gui.drawRect(x + start, y + row, x + i, y + row + 1, color);
            }
        }
    }

    void draw(Minecraft mc, ScaledResolution resolution, Settings.Server config, Preview preview,
              int active, KeyBinding match, KeyBinding tiles, KeyBinding undo) {
        FontRenderer font = mc.fontRenderer;
        int cx = resolution.getScaledWidth() / 2;
        int cy = resolution.getScaledHeight() / 2;
        Shape shape = Settings.client.shape;
        String title = I18n.format(shape.translation);
        String count = preview.total + (preview.capped ? "+" : "");
        String description = preview.action == null ? I18n.format("nove_excavation.action.mine", count)
            : I18n.format(preview.action.translationKey(), count);
        int x = cx + 17;
        int width = Math.max(17 + font.getStringWidth(title), font.getStringWidth(description));
        int left = x + (width - 17 - font.getStringWidth(title)) / 2;
        icon(shape, left + 1, cy - 6, 0xaa171717);
        icon(shape, left, cy - 7, 0xffeeeeee);
        font.drawStringWithShadow(title, left + 17, cy - 4, 0xffffff);
        if (Settings.client.previewLimit != 0)
            font.drawStringWithShadow(description, x + (width - font.getStringWidth(description)) / 2F, cy + 10, 0xaff08b);
        hints(mc, resolution, active, match, tiles, undo, preview.action == null);
        if (active != 0) columns(font, cx, cy, active, config);
    }

    private void hints(Minecraft mc, ScaledResolution resolution, int active, KeyBinding match, KeyBinding tiles,
                       KeyBinding undo, boolean mining) {
        FontRenderer font = mc.fontRenderer;
        int rows = mining ? 4 : 1;
        shortcuts[0] = I18n.format("nove_excavation.hint.sneak", mc.gameSettings.keyBindSneak.getDisplayName());
        details[0] = I18n.format("nove_excavation.hint.shape");
        String note = null;
        if (mining) {
            shortcuts[1] = I18n.format("nove_excavation.hint.scroll", match.getDisplayName());
            shortcuts[2] = I18n.format("nove_excavation.hint.press", tiles.getDisplayName());
            shortcuts[3] = I18n.format("nove_excavation.hint.twice", undo.getDisplayName());
            details[1] = I18n.format(Settings.client.matching.translation + ".scope");
            details[2] = I18n.format(Settings.client.matchTiles ? "nove_excavation.tiles.strict" : "nove_excavation.tiles.ignore");
            details[3] = I18n.format("nove_excavation.hint.undo");
            if (!Settings.client.shape.usesMatching()) note = I18n.format("nove_excavation.hint.fixed");
            else if ((active & Controls.MATCH) != 0) note = I18n.format("nove_excavation.hint.groups");
        }
        int keyWidth = 0, detailWidth = 0;
        for (int i = 0; i < rows; i++) {
            keyWidth = Math.max(keyWidth, font.getStringWidth(shortcuts[i]));
            detailWidth = Math.max(detailWidth, font.getStringWidth(details[i]));
        }
        int detailX = keyWidth + 11;
        boolean matching = Settings.client.shape.usesMatching();
        int width = detailX + detailWidth + 4;
        if (note != null) width = Math.max(width, 8 + font.getStringWidth(note));
        float scale = Math.min(1F, (resolution.getScaledWidth() - 6F) / width);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(3 + Settings.client.hintOffsetX, 3 + Settings.client.hintOffsetY, Settings.client.hintOffsetZ);
            GlStateManager.scale(scale, scale, 1F);
            Gui.drawRect(0, 0, width, 2 + rows * 12 + (note == null ? 0 : 12), 0x99000000);
            for (int i = 0; i < rows; i++) {
                int y = 3 + i * 12;
                boolean held = i == 3 ? undo.isKeyDown() : i == 2 ? tiles.isKeyDown() : (active & (1 << i)) != 0;
                font.drawStringWithShadow(shortcuts[i], 3, y, held ? 0xffdf83 : 0xeeeeee);
                font.drawStringWithShadow(details[i], detailX, y, i == 0 || i == 3 || matching ? 0xaff08b : 0xbfc8d1);
            }
            if (note != null) font.drawStringWithShadow(note, 3, 3 + rows * 12, 0xbfc8d1);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    private void columns(FontRenderer font, int cx, int cy, int active, Settings.Server config) {
        int width = 0;
        if ((active & Controls.SHAPE) != 0) {
            Shape shape = Settings.client.shape.next(-1, config).next(-1, config);
            for (int i = 0; i < 5; i++) {
                shapes.labels[i] = I18n.format(shape.translation);
                shape = shape.next(1, config);
            }
            width += shapes.measure(font, 2);
        }
        if ((active & Controls.MATCH) != 0) {
            Settings.Match mode = Settings.client.matching;
            for (int i = 0; i < 3; i++) blocks.labels[i] = I18n.format(mode.next(i - 1).translation);
            width += blocks.measure(font, 1);
        }
        float scale = Math.min(1F, (cx - 12F) / width);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(cx - 12, cy, 0);
            GlStateManager.scale(scale, scale, 1F);
            int right = 0;
            if ((active & Controls.SHAPE) != 0) right = shapes.draw(font, right);
            if ((active & Controls.MATCH) != 0) blocks.draw(font, right);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    private static final class Column {
        final String[] labels;
        final int[] widths;
        int selected, width;

        Column(int size) {
            labels = new String[size];
            widths = new int[size];
        }

        int measure(FontRenderer font, int selected) {
            this.selected = selected;
            width = 0;
            for (int i = 0; i < labels.length; i++) {
                labels[i] += i == selected ? "  >" : "   ";
                widths[i] = font.getStringWidth(labels[i]);
                width = Math.max(width, widths[i] + 5);
            }
            return width + 4;
        }

        int draw(FontRenderer font, int right) {
            for (int i = 0; i < labels.length; i++) {
                int left = right - widths[i] - 5;
                int y = (i - selected) * 12;
                boolean current = i == selected;
                Gui.drawRect(left, y - 6, right, y + 6, current ? 0xa018191a : 0x651f2022);
                font.drawStringWithShadow(labels[i], left + 3, y - 4, current ? 0xffffff : 0xb7b7b7);
            }
            return right - width - 4;
        }
    }
}
