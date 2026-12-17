package com.syatiku.agriculture.api.events;

import org.bukkit.block.Block;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import com.syatiku.agriculture.crop.CropDefinition;

/**
 * 作物が1段階成長する直前に発火する（自然成長・肥料の両方）。
 * キャンセルすると成長しない（肥料も消費されない）。
 *
 * <p>非同期スレッドからは発火しない。</p>
 */
public class CropGrowEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final Block block;
    private final CropDefinition crop;
    private final int fromStage;
    private final int toStage;
    private boolean cancelled;

    /**
     * @param block     作物ブロック
     * @param crop      作物定義
     * @param fromStage 成長前ステージ（0始まり）
     * @param toStage   成長後ステージ（0始まり）
     */
    public CropGrowEvent(Block block, CropDefinition crop, int fromStage, int toStage) {
        this.block = block;
        this.crop = crop;
        this.fromStage = fromStage;
        this.toStage = toStage;
    }

    /** @return 作物ブロック */
    public Block getBlock() { return block; }

    /** @return 作物定義 */
    public CropDefinition getCrop() { return crop; }

    /** @return 成長前ステージ */
    public int getFromStage() { return fromStage; }

    /** @return 成長後ステージ */
    public int getToStage() { return toStage; }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public HandlerList getHandlers() { return HANDLERS; }

    /** Bukkitイベント定型。 */
    public static HandlerList getHandlerList() { return HANDLERS; }
}
