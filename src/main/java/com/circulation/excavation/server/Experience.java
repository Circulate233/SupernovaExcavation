package com.circulation.excavation.server;

import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.enchantment.EnchantmentMending;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Enchantments;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.SPacketSetExperience;

final class Experience {
    private static final EntityEquipmentSlot[] SLOTS = EntityEquipmentSlot.values();

    private Experience() {
    }

    private static boolean hasMending(EntityPlayerMP player) {
        if (Enchantments.MENDING.getClass() != EnchantmentMending.class) return true;
        for (EntityEquipmentSlot slot : SLOTS) {
            ItemStack stack = player.getItemStackFromSlot(slot);
            if (!stack.isEmpty() && stack.isItemEnchanted()
                && EnchantmentHelper.getEnchantmentLevel(Enchantments.MENDING, stack) > 0) return true;
        }
        return false;
    }

    static void give(EntityPlayerMP player, int amount) {
        if (!hasMending(player)) {
            credit(player, amount);
            return;
        }
        int grant = 0;
        while (amount > 0) {
            int points = EntityXPOrb.getXPSplit(amount);
            amount -= points;
            ItemStack tool = EnchantmentHelper.getEnchantedItem(Enchantments.MENDING, player);
            if (!tool.isEmpty() && tool.isItemDamaged()) {
                float ratio = tool.getItem().getXpRepairRatio(tool);
                if (ratio > 0) {
                    int repaired = Math.min(average(player, points * ratio), tool.getItemDamage());
                    tool.setItemDamage(tool.getItemDamage() - repaired);
                    points -= average(player, repaired / ratio);
                }
            }
            grant += Math.max(0, points);
        }
        if (grant > 0) credit(player, grant);
    }

    private static void credit(EntityPlayerMP player, int amount) {
        player.addExperience(amount);
        int capacity = player.xpBarCap();
        if (capacity <= 0) return;
        float progress = player.experience * capacity;
        int points = Math.round(progress);
        if (Math.abs(progress - points) > 2F * Math.ulp((float) capacity)) return;
        if (points == capacity) {
            player.experience = 0F;
            player.addExperienceLevel(1);
        } else player.experience = (float) points / capacity;
    }

    private static int average(EntityPlayerMP player, float value) {
        int base = (int) value;
        return base + (player.getRNG().nextFloat() < value - base ? 1 : 0);
    }

    static long available(EntityPlayerMP player) {
        long level = player.experienceLevel;
        long base = level <= 16 ? level * (level + 6)
            : level <= 31 ? (5 * level * level - 81 * level + 720) / 2
            : (9 * level * level - 325 * level + 4440) / 2;
        return base + Math.round(player.experience * player.xpBarCap());
    }

    static void take(EntityPlayerMP player, int amount) {
        int left = Math.round(player.experience * player.xpBarCap()) - amount;
        while (left < 0 && player.experienceLevel > 0) {
            player.experienceLevel--;
            left += player.xpBarCap();
        }
        player.experience = Math.max(0, left) / (float) player.xpBarCap();
        player.experienceTotal = Math.max(0, player.experienceTotal - amount);
    }

    static void sync(EntityPlayerMP player) {
        player.connection.sendPacket(new SPacketSetExperience(player.experience, player.experienceTotal, player.experienceLevel));
    }
}
