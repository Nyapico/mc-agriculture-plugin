package com.syatiku.agriculture.listener;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.EquipmentSlot;

import com.syatiku.agriculture.crop.CropDefinition;
import com.syatiku.agriculture.crop.CropRegistry;
import com.syatiku.agriculture.item.ItemRegistry;
import com.syatiku.agriculture.util.ItemConsumer;
import com.syatiku.blockforge.api.events.CustomBlockInteractEvent;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * 作物ブロックへの右クリック処理（肥料・状態表示）。
 *
 * <p>収穫は左クリック破壊のみで行う（{@code BreakListener} が担当）。
 * 右クリックでは収穫せず、最終ステージなら収穫可能である旨を通知するだけ。</p>
 *
 * <p>BlockForge の {@code CustomBlockInteractEvent} を購読する。
 * BlockForge 側でメインハンドのみに絞られているが、念のためここでも確認する。</p>
 */
public final class InteractListener implements Listener {

    /** 肥料アイテムのID。 */
    public static final String FERTILIZER_ITEM_ID = "fertilizer";

    private final CropRegistry crops;
    private final ItemRegistry items;

    /**
     * @param crops 作物レジストリ
     * @param items アイテムレジストリ
     */
    public InteractListener(CropRegistry crops, ItemRegistry items) {
        this.crops = crops;
        this.items = items;
    }

    /**
     * 作物ブロックへの右クリック。
     *
     * @param event BlockForge の右クリックイベント
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onCustomBlockInteract(CustomBlockInteractEvent event) {
        // 両手二重発火対策
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        CropRegistry.StageRef ref = crops.getStage(event.getType().id());
        if (ref == null) {
            // 作物ステージ以外のカスタムブロックは無視
            return;
        }

        Player player = event.getPlayer();
        Block block = event.getBlock();
        CropDefinition def = ref.crop();
        String heldId = items.getItemId(event.getItemInHand());

        if (FERTILIZER_ITEM_ID.equals(heldId) && !ref.isFinalStage()) {
            applyFertilizer(player, block, def, ref.stage());
            event.setCancelled(true);
            return;
        }

        if (ref.isFinalStage()) {
            // 収穫は左クリック破壊に一本化。ここでは案内のみ表示し、
            // 手持ちアイテムの誤使用を防ぐためキャンセルする。
            player.sendActionBar(Component.text("✔ " + def.displayName() + " 成長完了！壊して収穫",
                    NamedTextColor.GOLD));
            event.setCancelled(true);
            return;
        }

        // 未成長かつ肥料以外を持っている場合。成長度だけ知らせ、手持ちアイテムの
        // 誤使用（作物の上へのブロック設置・食事など）を防ぐためキャンセルする。
        // 表示は「積んだ成功回数 / 収穫までに必要な成功回数」（ステージ×growth-steps 換算）
        int steps = def.growthSteps();
        player.sendActionBar(Component.text("🌱 " + def.displayName() + " 成長 "
                + (ref.stage() * steps + crops.progressOf(block)) + "/" + (def.finalStage() * steps),
                NamedTextColor.GREEN));
        event.setCancelled(true);
    }

    private void applyFertilizer(Player player, Block block, CropDefinition def, int stage) {
        // 肥料1個 = 成功1回ぶん。growth-steps 未満なら段階は進まないが消費はする
        if (!crops.advance(block, def, stage)) {
            return;
        }
        ItemConsumer.consumeOne(player, EquipmentSlot.HAND);
        Location center = block.getLocation().add(0.5D, 0.35D, 0.5D);
        block.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, center, 12, 0.3D, 0.2D, 0.3D, 0.0D);
        block.getWorld().playSound(center, Sound.BLOCK_GROWING_PLANT_CROP, SoundCategory.BLOCKS, 1.0F, 1.0F);
    }
}
