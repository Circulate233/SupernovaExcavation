package com.circulation.excavation.selection;

import com.circulation.excavation.Settings;

import java.util.Locale;

public enum Shape {
    SHAPELESS(0), BLAST(6), SMALL_TUNNEL(1), LARGE_TUNNEL(2), SQUARE(3), MINING(4), ESCAPE(5);

    public static final int MAX_BLAST_RADIUS = 64;
    private static final Shape[] ORDER = values();
    public final int networkId;
    public final String translation = "nove_excavation.shape." + name().toLowerCase(Locale.ROOT);

    Shape(int networkId) {
        this.networkId = networkId;
    }

    public static Shape fromNetwork(int id) {
        for (Shape shape : ORDER) if (shape.networkId == id) return shape;
        return SHAPELESS;
    }

    public boolean usesMatching() {
        return this == SHAPELESS || this == BLAST;
    }

    @Override
    public String toString() {
        return translation;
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
