package com.syatiku.agriculture.util;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** 手持ちアイテムの消費ヘルパー。 */
public final class ItemConsumer {

    private ItemConsumer() {
    }

    /**
     * 指定した手のアイテムを1個消費する。クリエイティブモードでは消費しない。
     *
     * @param player 対象プレイヤー
     * @param hand   消費する手（HAND / OFF_HAND のみ意味を持つ）
     */
    public static void consumeOne(Player player, EquipmentSlot hand) {
        if (player.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        ItemStack stack = hand == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand()
                : player.getInventory().getItemInMainHand();
        if (stack == null || stack.isEmpty()) {
            return;
        }
        int remaining = stack.getAmount() - 1;
        ItemStack result = null;
        if (remaining > 0) {
            result = stack.clone();
            result.setAmount(remaining);
        }
        // 実装依存のミラー挙動に頼らず、明示的に書き戻す
        if (hand == EquipmentSlot.OFF_HAND) {
            player.getInventory().setItemInOffHand(result);
        } else {
            player.getInventory().setItemInMainHand(result);
        }
    }
}
