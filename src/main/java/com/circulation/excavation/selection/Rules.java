package com.circulation.excavation.selection;

import com.circulation.excavation.Settings;
import net.minecraft.block.state.IBlockState;

public final class Rules {
    public final Settings.Server config;
    final Groups merged;
    private final Groups excluded;
    private int[] blastOffsets;

    public Rules(Settings.Server config) {
        this.config = config;
        merged = new Groups(config.mergedBlocks, config.mergedOres);
        excluded = new Groups(config.blockBlacklist, config.oreBlacklist);
        blastOffsets = DistanceQueue.orderedOffsets(config.blastRadius);
    }

    int[] blastOffsets() {
        int side = config.blastRadius + 1;
        if (blastOffsets.length != side * side * side) blastOffsets = DistanceQueue.orderedOffsets(config.blastRadius);
        return blastOffsets;
    }

    public boolean blocked(IBlockState state, Groups local) {
        return excluded.contains(state) || local.contains(state);
    }
}
