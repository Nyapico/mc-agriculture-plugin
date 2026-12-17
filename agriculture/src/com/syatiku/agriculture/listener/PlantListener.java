package com.syatiku.agriculture.listener;

import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import com.syatiku.agriculture.api.events.CropPlantEvent;
import com.syatiku.agriculture.crop.CropDefinition;
import com.syatiku.agriculture.crop.CropRegistry;
import com.syatiku.agriculture.item.ItemRegistry;
import com.syatiku.agriculture.level.PlanterStore;
import com.syatiku.agriculture.util.ItemConsumer;
import com.syatiku.blockforge.api.BlockForgeAPI;

/**
 * 耕地の上面を種アイテムで右クリックしたときに作物を植える。
 *
 * <p>{@code PlayerInteractEvent} は HAND / OFF_HAND の両方で発火するため、
 * メインハンドのみ処理して二重実行を防ぐ。</p>
 */
public final class PlantListener implements Listener {

    private final CropRegistry crops;
    private final ItemRegistry items;
    private final PlanterStore planters;

    /**
     * @param crops    作物レジストリ
     * @param items    アイテムレジストリ
     * @param planters 植えた人の記録
     */
    public PlantListener(CropRegistry crops, ItemRegistry items, PlanterStore planters) {
        this.crops = crops;
        this.items = items;
        this.planters = planters;
    }

    /**
     * 植え付け処理。
     *
     * @param event クリックイベント
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        // 両手二重発火対策: メインハンドのみ処理
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (event.getBlockFace() != BlockFace.UP) {
            return;
        }
        Block clicked = event.getClickedBlock();
        if (clicked == null || clicked.getType() != Material.FARMLAND) {
            return;
        }

        // カスタムアイテム判定は ItemRegistry#getItemId（PDC）に一元化
        String heldId = items.getItemId(event.getItem());
        CropDefinition def = crops.getCropBySeed(heldId);
        if (def == null) {
            return;
        }

        Block target = clicked.getRelative(BlockFace.UP);
        if (!target.getType().isAir()) {
            return;
        }

        Player player = event.getPlayer();
        CropPlantEvent plantEvent = new CropPlantEvent(player, target, def);
        if (!plantEvent.callEvent()) {
            event.setCancelled(true);
            return;
        }

        BlockForgeAPI.get().placeBlock(target, def.stageTypeId(0));
        // 成長倍率は「植えた人」のレベルで決まる。収穫者ではない
        planters.put(target, player.getUniqueId());
        ItemConsumer.consumeOne(player, EquipmentSlot.HAND);
        target.getWorld().playSound(target.getLocation().add(0.5D, 0.0D, 0.5D),
                Sound.ITEM_CROP_PLANT, SoundCategory.BLOCKS, 1.0F, 1.0F);

        event.setCancelled(true);
    }
}
