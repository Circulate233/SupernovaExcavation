package com.circulation.excavation.selection;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.Map;

public final class Groups {
    public static final Groups EMPTY = new Groups(new String[0], new String[0]);
    private final String[] blocks;
    private final String[] tags;
    private Map<Block, BitSet> index;

    public Groups(String[] blocks, String[] tags) {
        this.blocks = blocks;
        this.tags = tags;
    }

    public boolean contains(BlockState state) {
        return groups(state) != null;
    }

    BitSet groups(BlockState state) {
        if (blocks.length == 0 && tags.length == 0) return null;
        if (index == null) build();
        return index.get(state.getBlock());
    }

    public void clear() {
        index = null;
    }

    private void build() {
        Map<Block, BitSet> result = new IdentityHashMap<>();
        for (int i = 0; i < blocks.length; i++) {
            for (String part : blocks[i].split(",")) {
                String rule = part.trim();
                if (rule.isEmpty()) continue;
                if (rule.indexOf(':') < 0) {
                    for (var entry : ForgeRegistries.BLOCKS.getEntries())
                        if (entry.getKey().location().getNamespace().equals(rule))
                            result.computeIfAbsent(entry.getValue(), ignored -> new BitSet()).set(i);
                } else {
                    ResourceLocation id = ResourceLocation.tryParse(rule);
                    if (id != null && ForgeRegistries.BLOCKS.containsKey(id))
                        result.computeIfAbsent(ForgeRegistries.BLOCKS.getValue(id), ignored -> new BitSet()).set(i);
                }
            }
        }
        var registry = ForgeRegistries.BLOCKS.tags();
        if (tags.length > 0 && registry != null) {
            var keys = registry.getTagNames().toList();
            for (int i = 0; i < tags.length; i++) {
                String rule = tags[i].trim();
                if (rule.startsWith("#")) rule = rule.substring(1);
                if (rule.isEmpty()) continue;
                for (var key : keys) {
                    if (!matches(rule, key.location().toString())) continue;
                    for (Block block : registry.getTag(key))
                        result.computeIfAbsent(block, ignored -> new BitSet()).set(blocks.length + i);
                }
            }
        }
        index = result;
    }

    private static boolean matches(String pattern, String name) {
        int i = 0, j = 0, star = -1, mark = 0;
        while (j < name.length()) {
            if (i < pattern.length() && pattern.charAt(i) == '*') {
                star = i++;
                mark = j;
            } else if (i < pattern.length() && pattern.charAt(i) == name.charAt(j)) {
                i++;
                j++;
            } else if (star >= 0) {
                i = star + 1;
                j = ++mark;
            } else return false;
        }
        while (i < pattern.length() && pattern.charAt(i) == '*') i++;
        return i == pattern.length();
    }
}
