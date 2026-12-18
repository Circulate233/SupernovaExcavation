package com.circulation.excavation.selection;

import com.circulation.excavation.Settings;
import net.minecraft.world.level.block.state.BlockState;

public final class Rules {
    public final Settings.Server config;
    final Groups merged;
    private final Groups excluded;
    private int[] blastOffsets;

    public Rules(Settings.Server config) {
        this.config = config;
        merged = new Groups(config.mergedBlocks, config.mergedTags);
        excluded = new Groups(config.blockBlacklist, config.tagBlacklist);
    }

    int[] blastOffsets() {
        if (blastOffsets == null) blastOffsets = DistanceQueue.orderedOffsets(config.blastRadius);
        return blastOffsets;
    }

    public boolean blocked(BlockState state, Groups local) {
        return excluded.contains(state) || local.contains(state);
    }
}
