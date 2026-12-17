package com.syatiku.blockforge.api;

import org.bukkit.block.Block;

/**
 * ワールド上に存在するカスタムブロック1個の実体。
 *
 * @param block 対象ブロック（null不可）
 * @param type  そのブロックのカスタムブロック種別（null不可）
 */
public record CustomBlockInstance(Block block, CustomBlockType type) {
}
