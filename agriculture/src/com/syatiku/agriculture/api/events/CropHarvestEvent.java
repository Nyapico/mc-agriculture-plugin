package com.syatiku.agriculture.api.events;

import java.util.List;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;

import com.syatiku.agriculture.crop.CropDefinition;

/**
 * 最終段階の作物をプレイヤーが左クリック破壊（＝収穫）したときに発火する。
 *
 * <p>キャンセルすると破壊自体もキャンセルされ、作物はその場に残る。
 * {@link #getDrops()} は BlockForge の破壊ドロップリストそのもので、
 * リスナーが編集した内容が実際のドロップに反映される。</p>
 */
public class CropHarvestEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final Block block;
    private final CropDefinition crop;
    private final List<ItemStack> drops;
    private boolean cancelled;

    /**
     * @param player 収穫したプレイヤー
     * @param block  作物ブロック
     * @param crop   作物定義
     * @param drops  ドロップ一覧（可変リスト。リスナーが編集可能）
     */
    public CropHarvestEvent(Player player, Block block, CropDefinition crop, List<ItemStack> drops) {
        this.player = player;
        this.block = block;
        this.crop = crop;
        this.drops = drops;
    }

    /** @return 収穫したプレイヤー */
    public Player getPlayer() { return player; }

    /** @return 作物ブロック */
    public Block getBlock() { return block; }

    /** @return 作物定義 */
    public CropDefinition getCrop() { return crop; }

    /** @return ドロップ一覧（可変。編集可能） */
    public List<ItemStack> getDrops() { return drops; }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public HandlerList getHandlers() { return HANDLERS; }

    /** Bukkitイベント定型。 */
    public static HandlerList getHandlerList() { return HANDLERS; }
}
