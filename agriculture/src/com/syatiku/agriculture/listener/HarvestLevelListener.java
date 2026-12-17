package com.syatiku.agriculture.listener;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import com.syatiku.agriculture.api.events.CropHarvestEvent;
import com.syatiku.agriculture.level.LevelManager;

import net.kyori.adventure.text.Component;

/**
 * 収穫で経験値を入れ、レベルに応じてドロップを増やす。
 *
 * <p>MONITOR ではなく NORMAL の後（HIGH）で拾う。他のプラグインがドロップを
 * 差し替える余地を残しつつ、最終的な個数にボーナスを掛けたい。</p>
 */
public final class HarvestLevelListener implements Listener {

    private final LevelManager levels;

    public HarvestLevelListener(LevelManager levels) {
        this.levels = levels;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        levels.loadAsync(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        levels.unload(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHarvest(CropHarvestEvent event) {
        if (!levels.isEnabled()) {
            return;
        }
        Player player = event.getPlayer();

        // --- 追加ドロップ。先頭のスタック（= その作物の収穫物）を増やす
        int level = levels.level(player.getUniqueId());
        int extra = levels.rollExtraDrops(level, ThreadLocalRandom.current());
        if (extra > 0) {
            List<ItemStack> drops = event.getDrops();
            if (!drops.isEmpty() && drops.get(0) != null) {
                ItemStack bonus = drops.get(0).clone();
                bonus.setAmount(extra);
                drops.add(bonus);
            }
        }

        // --- 経験値
        int exp = levels.expFor(event.getCrop().id());
        int newLevel = levels.addExp(player, exp);
        if (newLevel > 0) {
            player.sendMessage(Component.text("§a農業レベルが §e" + newLevel + " §aに上がった！"));
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8F, 1.2F);
        }
    }
}
