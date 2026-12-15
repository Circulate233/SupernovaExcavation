package com.circulation.excavation.client;

import com.circulation.excavation.Reference;
import com.circulation.excavation.Settings;
import com.circulation.excavation.SupernovaExcavation;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

final class MatchPreferences {
    private final File file;

    MatchPreferences(File gameDir) {
        file = new File(new File(gameDir, "local"), Reference.MOD_ID + ".dat");
        try {
            NBTTagCompound data = CompressedStreamTools.read(file);
            if (data == null) {
                if (Settings.client.matching != Settings.Match.PARTIAL || !Settings.client.matchTiles) save();
                return;
            }
            Settings.client.matching = Settings.Match.parse(data.getString("Match"));
            Settings.client.matchTiles = !data.hasKey("Tiles") || data.getBoolean("Tiles");
        } catch (IOException | RuntimeException e) {
            SupernovaExcavation.LOGGER.warn("Unable to read matching preferences", e);
        }
    }

    void save() {
        NBTTagCompound data = new NBTTagCompound();
        data.setString("Match", Settings.client.matching.name());
        data.setBoolean("Tiles", Settings.client.matchTiles);
        try {
            Files.createDirectories(file.getParentFile().toPath());
            CompressedStreamTools.safeWrite(data, file);
        } catch (IOException | RuntimeException e) {
            SupernovaExcavation.LOGGER.warn("Unable to save matching preferences", e);
        }
    }
}
