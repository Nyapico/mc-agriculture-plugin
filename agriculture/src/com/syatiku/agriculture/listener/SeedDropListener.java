package com.syatiku.agriculture.listener;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.inventory.ItemStack;

import com.syatiku.agriculture.config.AgricultureConfig;
import com.syatiku.agriculture.crop.CropDefinition;
import com.syatiku.agriculture.crop.CropRegistry;
import com.syatiku.agriculture.item.ItemRegistry;

/**
 * 草・シダを壊したときに一定確率で作物の種を追加ドロップする。
 */
public final class SeedDropListener implements Listener {

    private final CropRegistry crops;
    private final ItemRegistry items;
    private final AgricultureConfig config;

    /**
     * @param crops  作物レジストリ
     * @param items  アイテムレジストリ
     * @param config 設定
     */
    public SeedDropListener(CropRegistry crops, ItemRegistry items, AgricultureConfig config) {
        this.crops = crops;
        this.items = items;
        this.config = config;
    }

    /**
     * 草からの種ドロップ処理。
     *
     * @param event ブロックドロップイベント
     */
    // MONITOR はワールドを変更してはならない優先度なので HIGHEST で処理する
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockDropItem(BlockDropItemEvent event) {
        Material broken = event.getBlockState().getType();
        if (broken != Material.SHORT_GRASS && broken != Material.TALL_GRASS && broken != Material.FERN) {
            return;
        }

        Player player = event.getPlayer();
        ItemStack tool = player.getInventory().getItemInMainHand();
        if (tool != null && !tool.isEmpty() && tool.containsEnchantment(Enchantment.SILK_TOUCH)) {
            return;
        }

        if (ThreadLocalRandom.current().nextDouble() >= config.grassSeedChance()) {
            return;
        }

        List<String> seedItemIds = new ArrayList<>();
        for (String cropId : config.grassSeedCrops()) {
            CropDefinition def = crops.getCrop(cropId);
            if (def != null) {
                seedItemIds.add(def.seedItemId());
            }
        }
        if (seedItemIds.isEmpty()) {
            return;
        }

        String pick = seedItemIds.get(ThreadLocalRandom.current().nextInt(seedItemIds.size()));
        ItemStack seed = items.createItem(pick, 1);
        if (seed == null) {
            return;
        }
        // getItems() は Item エンティティのリストなので、ワールドに直接ドロップする
        event.getBlock().getWorld().dropItemNaturally(
                event.getBlock().getLocation().add(0.5D, 0.25D, 0.5D), seed);
    }
}
