package com.syatiku.blockforge.api.events;

import java.util.List;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;

import com.syatiku.blockforge.api.CustomBlockType;

/**
 * カスタムブロックが破壊される直前に発火する。
 * <p>キャンセルするとブロックは残存する。{@link #getDrops()} は可変リストで、
 * リスナーが要素を追加・削除・置換できる。</p>
 */
public class CustomBlockBreakEvent extends Event implements Cancellable {

    private static final HandlerList HANDLER_LIST = new HandlerList();

    private final Player player;
    private final Block block;
    private final CustomBlockType type;
    private final List<ItemStack> drops;
    private boolean cancelled;

    /**
     * @param player 破壊したプレイヤー。爆発・支持ブロック消失など自然要因の場合 null
     * @param block  破壊対象ブロック
     * @param type   カスタムブロック種別
     * @param drops  ドロップ予定アイテムの可変リスト
     */
    public CustomBlockBreakEvent(Player player, Block block, CustomBlockType type, List<ItemStack> drops) {
        this.player = player;
        this.block = block;
        this.type = type;
        this.drops = drops;
    }

    /** @return 破壊したプレイヤー。自然要因なら null */
    public Player getPlayer() {
        return player;
    }

    /** @return 破壊対象ブロック */
    public Block getBlock() {
        return block;
    }

    /** @return カスタムブロック種別 */
    public CustomBlockType getType() {
        return type;
    }

    /** @return ドロップ予定アイテムの可変リスト（編集可） */
    public List<ItemStack> getDrops() {
        return drops;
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
