package com.circulation.excavation.selection;

import com.circulation.excavation.Settings;

import java.util.Locale;

public enum Shape {
    SHAPELESS, BLAST, SMALL_TUNNEL, LARGE_TUNNEL, SQUARE, MINING, ESCAPE;

    public static final int MAX_BLAST_RADIUS = 64;
    private static final Shape[] ORDER = values();
    public final String translation = "nove_excavation.shape." + name().toLowerCase(Locale.ROOT);

    public boolean usesMatching() {
        return this == SHAPELESS || this == BLAST;
    }

    public boolean enabled(Settings.Server config) {
        return (this != BLAST || config.blastRadius > 0)
            && (this != SMALL_TUNNEL || config.smallTunnelLength > 0)
            && (this != LARGE_TUNNEL || config.largeTunnelLength > 0);
    }

    public Shape next(int direction, Settings.Server config) {
        int index = ordinal();
        do {
            index = (index + direction + ORDER.length) % ORDER.length;
        } while (!ORDER[index].enabled(config));
        return ORDER[index];
    }

    public boolean diagonal() {
        return this == MINING || this == ESCAPE;
    }
}
