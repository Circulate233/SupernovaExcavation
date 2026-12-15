package com.circulation.excavation.selection;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.oredict.OreDictionary;
import org.jetbrains.annotations.Nullable;

import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.Map;

public final class Groups {
    public static final Groups EMPTY = new Groups(new String[0], new String[0]);
    private final String[] blocks;
    private final String[] ores;
    private Map<Block, Entry> index;

    public Groups(String[] blocks, String[] ores) {
        this.blocks = blocks;
        this.ores = ores;
    }

    private static void add(Map<Block, Entry> result, Block block, int meta, int id) {
        if (block == null || block == Blocks.AIR || meta > 15 || meta < -1) return;
        Entry e = result.computeIfAbsent(block, ignored -> new Entry());
        if (meta < 0) {
            if (e.all == null) e.all = new BitSet();
            e.all.set(id);
        } else {
            if (e.variants == null) e.variants = new BitSet[16];
            if (e.variants[meta] == null) e.variants[meta] = new BitSet();
            e.variants[meta].set(id);
        }
    }

    private static boolean matches(String pattern, String name) {
        int i = 0, j = 0, star = -1, retry = 0;
        while (j < name.length()) {
            if (i < pattern.length() && pattern.charAt(i) == '*') {
                star = i++;
                retry = j;
            } else if (i < pattern.length() && pattern.charAt(i) == name.charAt(j)) {
                i++;
                j++;
            } else if (star >= 0) {
                i = star + 1;
                j = ++retry;
            } else return false;
        }
        while (i < pattern.length() && pattern.charAt(i) == '*') i++;
        return i == pattern.length();
    }

    public void clear() {
        index = null;
    }

    public boolean contains(IBlockState state) {
        return groups(state) != null;
    }

    @Nullable
    BitSet groups(IBlockState state) {
        if (blocks.length == 0 && ores.length == 0) return null;
        if (index == null) build();
        Entry entry = index.get(state.getBlock());
        if (entry == null) return null;
        if (entry.variants == null) return entry.all;
        int meta = state.getBlock().getMetaFromState(state);
        return meta >= 0 && meta < 16 && entry.variants[meta] != null ? entry.variants[meta] : entry.all;
    }

    private void build() {
        Map<Block, Entry> result = new IdentityHashMap<>();
        for (int id = 0; id < blocks.length; id++) {
            for (String part : blocks[id].split(",")) {
                String[] fields = part.trim().split(":", -1);
                if (fields.length > 3 || fields[0].isEmpty() || fields[0].contains("*")) continue;
                if (fields.length == 1) {
                    for (Block block : ForgeRegistries.BLOCKS) {
                        ResourceLocation name = block.getRegistryName();
                        if (name != null && name.getNamespace().equals(fields[0])) add(result, block, -1, id);
                    }
                    continue;
                }
                if (fields[1].isEmpty() || fields[1].contains("*")) continue;
                int meta = -1;
                if (fields.length == 3 && !"*".equals(fields[2])) {
                    try {
                        meta = Integer.parseInt(fields[2]);
                    } catch (NumberFormatException ignored) {
                        continue;
                    }
                    if (meta < 0 || meta > 15) continue;
                }
                ResourceLocation name = new ResourceLocation(fields[0], fields[1]);
                if (ForgeRegistries.BLOCKS.containsKey(name))
                    add(result, ForgeRegistries.BLOCKS.getValue(name), meta, id);
            }
        }
        if (ores.length > 0) {
            String[] names = OreDictionary.getOreNames();
            for (int i = 0; i < ores.length; i++) {
                String pattern = ores[i].trim();
                if (pattern.isEmpty()) continue;
                for (String name : names) {
                    if (!matches(pattern, name)) continue;
                    for (ItemStack item : OreDictionary.getOres(name, false)) {
                        if (item.isEmpty()) continue;
                        int meta = item.getItemDamage();
                        add(result, Block.getBlockFromItem(item.getItem()),
                            meta == OreDictionary.WILDCARD_VALUE ? -1 : meta, blocks.length + i);
                    }
                }
            }
        }
        for (Entry e : result.values()) {
            if (e.all != null && e.variants != null) {
                for (BitSet variant : e.variants) if (variant != null) variant.or(e.all);
            }
        }
        index = result;
    }

    private static final class Entry {
        BitSet all;
        BitSet[] variants;
    }
}
