package com.syatiku.agriculture.api.events;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import com.syatiku.agriculture.crop.CropDefinition;

/**
 * プレイヤーが作物を植え付けたときに発火する。
 * キャンセルすると植え付けは行われず、種も消費されない。
 */
public class CropPlantEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final Block cropBlock;
    private final CropDefinition crop;
    private boolean cancelled;

    /**
     * @param player    植え付けたプレイヤー（非null）
     * @param cropBlock 作物が設置されるブロック（設置前はAIR）
     * @param crop      作物定義
     */
    public CropPlantEvent(Player player, Block cropBlock, CropDefinition crop) {
        this.player = player;
        this.cropBlock = cropBlock;
        this.crop = crop;
    }

    /** @return 植え付けたプレイヤー */
    public Player getPlayer() { return player; }

    /** @return 作物が設置されるブロック */
    public Block getCropBlock() { return cropBlock; }

    /** @return 作物定義 */
    public CropDefinition getCrop() { return crop; }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancel) { this.cancelled = cancel; }
    @Override public HandlerList getHandlers() { return HANDLERS; }

    /** Bukkitイベント定型。 */
    public static HandlerList getHandlerList() { return HANDLERS; }
}
