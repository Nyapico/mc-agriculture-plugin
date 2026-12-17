package com.syatiku.agriculture.listener;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import com.syatiku.agriculture.api.events.CropHarvestEvent;
import com.syatiku.agriculture.crop.CropRegistry;
import com.syatiku.agriculture.level.PlanterStore;
import com.syatiku.blockforge.api.events.CustomBlockBreakEvent;

/**
 * 作物ブロックの破壊（＝収穫）処理。
 *
 * <p>BlockForge の {@code CustomBlockBreakEvent} を購読し、最終ステージの作物を
 * プレイヤーが壊した場合に {@link CropHarvestEvent} を発火する。ドロップの生成自体は
 * BlockForge の dropSupplier に任せ、ここではドロップリストを他プラグインが編集できる
 * ようにするだけ。破壊音はバニラの破壊音があるため追加しない。</p>
 */
public final class BreakListener implements Listener {

    private final CropRegistry crops;
    private final PlanterStore planters;

    /**
     * @param crops    作物レジストリ
     * @param planters 植えた人の記録
     */
    public BreakListener(CropRegistry crops, PlanterStore planters) {
        this.crops = crops;
        this.planters = planters;
    }

    /**
     * 作物ブロックの破壊。
     *
     * @param event BlockForge の破壊イベント
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onCustomBlockBreak(CustomBlockBreakEvent event) {
        // 成長途中の記録は植え直しに持ち越さない（収穫かどうかに関係なく消す）
        crops.clearProgress(event.getBlock());
        // 植えた人の記録も同じ。残すとチャンク PDC に溜まる
        planters.remove(event.getBlock());
        CropRegistry.StageRef ref = crops.getStage(event.getType().id());
        if (ref == null) {
            // 作物ステージ以外のカスタムブロックは無視
            return;
        }
        if (!ref.isFinalStage()) {
            // 未成熟な作物を壊しただけ。収穫扱いにはしない
            return;
        }
        Player player = event.getPlayer();
        if (player == null) {
            // 爆発・支持ブロック消失など自然要因の破壊は収穫ではない
            return;
        }

        // drops は CustomBlockBreakEvent の可変リストをそのまま渡し、
        // CropHarvestEvent のリスナーが編集した結果が実際のドロップに反映されるようにする。
        CropHarvestEvent harvestEvent =
                new CropHarvestEvent(player, event.getBlock(), ref.crop(), event.getDrops());
        if (!harvestEvent.callEvent()) {
            event.setCancelled(true);
        }
    }
}
