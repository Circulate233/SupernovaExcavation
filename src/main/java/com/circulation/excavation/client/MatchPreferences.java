package com.circulation.excavation.client;

import com.circulation.excavation.Settings;
import com.circulation.excavation.SupernovaExcavation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

final class MatchPreferences {
    private final Path file = FMLPaths.GAMEDIR.get().resolve("local").resolve(SupernovaExcavation.ID + ".dat");
    Settings.Match mode = Settings.Match.PARTIAL;
    boolean tiles = true;

    MatchPreferences() {
        try {
            CompoundTag data = NbtIo.read(file.toFile());
            if (data == null) return;
            mode = Settings.Match.valueOf(data.getString("Match"));
            tiles = !data.contains("Tiles") || data.getBoolean("Tiles");
        } catch (IOException | RuntimeException error) {
            SupernovaExcavation.LOGGER.warn("Unable to load matching preferences", error);
        }
    }

    void save() {
        CompoundTag data = new CompoundTag();
        data.putString("Match", mode.name());
        data.putBoolean("Tiles", tiles);
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            NbtIo.write(data, temp.toFile());
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException error) {
            SupernovaExcavation.LOGGER.warn("Unable to save matching preferences", error);
        }
    }
}
