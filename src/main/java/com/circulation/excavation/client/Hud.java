package com.circulation.excavation.client;

import com.circulation.excavation.Settings;
import com.circulation.excavation.selection.Shape;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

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

    private final MatchPreferences preferences;

    Hud(MatchPreferences preferences) {
        this.preferences = preferences;
    }
    private final Column shapes = new Column(5);
    private final Column blocks = new Column(3);
    private final String[] shortcuts = new String[4];
    private final String[] details = new String[4];

    private static void icon(GuiGraphicsExtractor gui, Shape shape, int x, int y, int color) {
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
                gui.fill(x + start, y + row, x + i, y + row + 1, color);
            }
        }
    }

    void draw(Minecraft mc, GuiGraphicsExtractor gui, Settings.Server config, Preview preview,
              int active, KeyMapping match, KeyMapping tiles, KeyMapping undo, Shape selected) {
        Font font = mc.font;
        int cx = gui.guiWidth() / 2;
        int cy = gui.guiHeight() / 2;
        Shape shape = selected;
        String title = I18n.get(shape.translation);
        String count = preview.total + (preview.capped ? "+" : "");
        String description = preview.action == null ? I18n.get("nove_excavation.action.mine", count)
            : I18n.get(preview.action.translationKey(), count);
        int x = cx + 17;
        int width = Math.max(17 + font.width(title), font.width(description));
        int left = x + (width - 17 - font.width(title)) / 2;
        icon(gui, shape, left + 1, cy - 6, 0xaa171717);
        icon(gui, shape, left, cy - 7, 0xffeeeeee);
        gui.text(font, title, left + 17, cy - 4, 0xffffffff);
        if (Settings.PREVIEW.get() != 0)
            gui.text(font, description, x + (width - font.width(description)) / 2, cy + 10, 0xffaff08b);
        if (Settings.Z.get() == 0) hints(mc, gui, active, match, tiles, undo, preview.action == null, selected);
        if (active != 0) columns(gui, font, cx, cy, active, config, selected);
        if (Settings.Z.get() > 0) {
            gui.nextStratum();
            hints(mc, gui, active, match, tiles, undo, preview.action == null, selected);
        }
    }

    void hints(Minecraft mc, GuiGraphicsExtractor gui, int active, KeyMapping match, KeyMapping tiles,
                       KeyMapping undo, boolean mining, Shape current) {
        Font font = mc.font;
        int rows = mining ? 4 : 1;
        shortcuts[0] = I18n.get("nove_excavation.hint.sneak", mc.options.keyShift.getTranslatedKeyMessage().getString());
        details[0] = I18n.get("nove_excavation.hint.shape");
        String note = null;
        if (mining) {
            shortcuts[1] = I18n.get("nove_excavation.hint.scroll", match.getTranslatedKeyMessage().getString());
            shortcuts[2] = I18n.get("nove_excavation.hint.press", tiles.getTranslatedKeyMessage().getString());
            shortcuts[3] = I18n.get("nove_excavation.hint.twice", undo.getTranslatedKeyMessage().getString());
            details[1] = I18n.get(preferences.mode.translation + ".scope");
            details[2] = I18n.get(preferences.tiles ? "nove_excavation.tiles.strict" : "nove_excavation.tiles.ignore");
            details[3] = I18n.get("nove_excavation.hint.undo");
            if (!current.usesMatching()) note = I18n.get("nove_excavation.hint.fixed");
            else if ((active & Controls.MATCH) != 0) note = I18n.get("nove_excavation.hint.groups");
        }
        int keyWidth = 0, detailWidth = 0;
        for (int i = 0; i < rows; i++) {
            keyWidth = Math.max(keyWidth, font.width(shortcuts[i]));
            detailWidth = Math.max(detailWidth, font.width(details[i]));
        }
        int detailX = keyWidth + 11;
        boolean matching = current.usesMatching();
        int width = detailX + detailWidth + 4;
        if (note != null) width = Math.max(width, 8 + font.width(note));
        float scale = Math.min(1F, (gui.guiWidth() - 6F) / width);
        gui.pose().pushMatrix();
        try {
            gui.pose().translate(3 + Settings.X.get(), 3 + Settings.Y.get());
            gui.pose().scale(scale, scale);
            gui.fill(0, 0, width, 2 + rows * 12 + (note == null ? 0 : 12), 0x99000000);
            for (int i = 0; i < rows; i++) {
                int y = 3 + i * 12;
                boolean held = i == 3 ? undo.isDown() : i == 2 ? tiles.isDown() : (active & (1 << i)) != 0;
                gui.text(font, shortcuts[i], 3, y, held ? 0xffffdf83 : 0xffeeeeee);
                gui.text(font, details[i], detailX, y, i == 0 || i == 3 || matching ? 0xffaff08b : 0xffbfc8d1);
            }
            if (note != null) gui.text(font, note, 3, 3 + rows * 12, 0xffbfc8d1);
        } finally {
            gui.pose().popMatrix();
        }
    }

    private void columns(GuiGraphicsExtractor gui, Font font, int cx, int cy, int active, Settings.Server config, Shape current) {
        int width = 0;
        if ((active & Controls.SHAPE) != 0) {
            Shape shape = current.next(-1, config).next(-1, config);
            for (int i = 0; i < 5; i++) {
                shapes.labels[i] = I18n.get(shape.translation);
                shape = shape.next(1, config);
            }
            width += shapes.measure(font, 2);
        }
        if ((active & Controls.MATCH) != 0) {
            Settings.Match mode = preferences.mode;
            for (int i = 0; i < 3; i++) blocks.labels[i] = I18n.get(Settings.Match.values()[Math.floorMod(mode.ordinal() + i - 1, 3)].translation);
            width += blocks.measure(font, 1);
        }
        float scale = Math.min(1F, (cx - 12F) / width);
        gui.pose().pushMatrix();
        try {
            gui.pose().translate(cx - 12, cy);
            gui.pose().scale(scale, scale);
            int right = 0;
            if ((active & Controls.SHAPE) != 0) right = shapes.draw(gui, font, right);
            if ((active & Controls.MATCH) != 0) blocks.draw(gui, font, right);
        } finally {
            gui.pose().popMatrix();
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

        int measure(Font font, int selected) {
            this.selected = selected;
            width = 0;
            for (int i = 0; i < labels.length; i++) {
                labels[i] += i == selected ? "  >" : "   ";
                widths[i] = font.width(labels[i]);
                width = Math.max(width, widths[i] + 5);
            }
            return width + 4;
        }

        int draw(GuiGraphicsExtractor gui, Font font, int right) {
            for (int i = 0; i < labels.length; i++) {
                int left = right - widths[i] - 5;
                int y = (i - selected) * 12;
                boolean current = i == selected;
                gui.fill(left, y - 6, right, y + 6, current ? 0xa018191a : 0x651f2022);
                gui.text(font, labels[i], left + 3, y - 4, current ? 0xffffffff : 0xffb7b7b7);
            }
            return right - width - 4;
        }
    }
}
