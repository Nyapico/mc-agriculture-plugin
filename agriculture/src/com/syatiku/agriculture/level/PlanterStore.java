package com.syatiku.agriculture.level;

import java.util.UUID;

import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * 「その作物を誰が植えたか」。
 *
 * <p>BlockForge の {@code CustomBlockInstance} は種別しか持たないので、agriculture 側で持つ。
 * 保存先は BlockForge と同じくチャンクの PDC。ワールドと一緒に保存されるので、
 * サーバーが落ちても植えた人の記録が作物とズレない。</p>
 *
 * <p>鍵はチャンク内の相対座標。1 チャンクぶんを 1 つのコンテナに入れると
 * 読み書きのたびに全部をほどく必要があるため、座標ごとに別の鍵にしている。</p>
 */
public final class PlanterStore {

    private final Plugin plugin;

    public PlanterStore(Plugin plugin) {
        this.plugin = plugin;
    }

    private NamespacedKey key(Block block) {
        // x/z はチャンク内 0..15、y はワールドの範囲なので負もある。負号は '_' に逃がす
        int x = block.getX() & 15;
        int z = block.getZ() & 15;
        String y = String.valueOf(block.getY()).replace('-', '_');
        return new NamespacedKey(plugin, "planter_" + x + "_" + y + "_" + z);
    }

    public void put(Block block, UUID planter) {
        PersistentDataContainer pdc = block.getChunk().getPersistentDataContainer();
        pdc.set(key(block), PersistentDataType.STRING, planter.toString());
    }

    /** 記録が無ければ null。 */
    public UUID get(Block block) {
        Chunk chunk = block.getChunk();
        PersistentDataContainer pdc = chunk.getPersistentDataContainer();
        String raw = pdc.get(key(block), PersistentDataType.STRING);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            // 壊れた値は消して、無かったことにする
            pdc.remove(key(block));
            return null;
        }
    }

    public void remove(Block block) {
        block.getChunk().getPersistentDataContainer().remove(key(block));
    }
}
