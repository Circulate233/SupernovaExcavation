package com.circulation.excavation.server;

import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

final class Experience {
    private Experience() {}

    static void give(ServerPlayer player, int amount) {
        while (amount > 0) {
            var choice = EnchantmentHelper.getRandomItemWith(EnchantmentEffectComponents.REPAIR_WITH_XP, player, ItemStack::isDamaged);
            if (choice.isEmpty()) break;
            ItemStack stack = choice.get().itemStack();
            int potential = EnchantmentHelper.modifyDurabilityToRepairFromXp(player.serverLevel(), stack,
                (int) (amount * stack.getXpRepairRatio()));
            int repair = Math.min(stack.getDamageValue(), potential);
            if (repair <= 0) break;
            stack.setDamageValue(stack.getDamageValue() - repair);
            amount -= (int) ((long) repair * amount / potential);
        }
        if (amount > 0) player.giveExperiencePoints(amount);
    }

    static long available(ServerPlayer player) {
        long level = player.experienceLevel;
        long base = level <= 16 ? level * (level + 6)
            : level <= 31 ? (5 * level * level - 81 * level + 720) / 2
            : (9 * level * level - 325 * level + 4440) / 2;
        return base + Math.round(player.experienceProgress * player.getXpNeededForNextLevel());
    }

    static void take(ServerPlayer player, int amount) {
        int left = Math.round(player.experienceProgress * player.getXpNeededForNextLevel()) - amount;
        while (left < 0 && player.experienceLevel > 0) {
            player.experienceLevel--;
            left += player.getXpNeededForNextLevel();
        }
        player.experienceProgress = Math.max(0, left) / (float) player.getXpNeededForNextLevel();
        player.totalExperience = Math.max(0, player.totalExperience - amount);
    }

    static void sync(ServerPlayer player) {
        player.connection.send(new ClientboundSetExperiencePacket(player.experienceProgress, player.totalExperience, player.experienceLevel));
    }
}
