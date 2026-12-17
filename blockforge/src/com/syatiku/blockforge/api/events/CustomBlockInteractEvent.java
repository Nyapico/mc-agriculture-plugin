package com.syatiku.blockforge.api.events;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import com.syatiku.blockforge.api.CustomBlockType;

/**
 * プレイヤーがカスタムブロックを右クリックしたときに発火する。
 * <p>キャンセルすると元の {@code PlayerInteractEvent} もキャンセルされる。</p>
 */
public class CustomBlockInteractEvent extends Event implements Cancellable {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final Player player;
    private final Block block;
    private final CustomBlockType type;
    private final EquipmentSlot hand;
    private final ItemStack itemInHand;
    private boolean cancelled;

    /**
     * @param player     操作したプレイヤー
     * @param block      対象ブロック
     * @param type       カスタムブロック種別
     * @param hand       使用した手（常に {@link EquipmentSlot#HAND}）
     * @param itemInHand その手に持っているアイテム（空手の場合 AIR のスタック）
     */
    public CustomBlockInteractEvent(Player player, Block block, CustomBlockType type,
            EquipmentSlot hand, ItemStack itemInHand) {
        this.player = player;
        this.block = block;
        this.type = type;
        this.hand = hand;
        this.itemInHand = itemInHand;
    }

    /** @return 操作したプレイヤー */
    public Player getPlayer() {
        return player;
    }

    /** @return 対象ブロック */
    public Block getBlock() {
        return block;
    }

    /** @return カスタムブロック種別 */
    public CustomBlockType getType() {
        return type;
    }

    /** @return 使用した手 */
    public EquipmentSlot getHand() {
        return hand;
    }

    /** @return 手に持っているアイテム */
    public ItemStack getItemInHand() {
        return itemInHand;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLER_LIST;
    }

    /** @return ハンドラリスト */
    public static HandlerList getHandlerList() {
        return HANDLER_LIST;
    }
}
