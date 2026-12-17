package com.syatiku.blockforge.tick;

import java.util.Random;
import java.util.function.BiConsumer;

import org.bukkit.block.Block;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import com.syatiku.blockforge.api.CustomBlockInstance;
import com.syatiku.blockforge.api.CustomBlockType;
import com.syatiku.blockforge.storage.ChunkBlockStore;

/**
 * ロード済みチャンクのカスタムブロックへ疑似ランダムティックを配る。
 * <p>周期は config の {@code tick-interval-ticks}、採択確率は {@code tick-chance}。
 * tickHandler を持つ種別のみが対象。</p>
 */
public final class RandomTicker extends BukkitRunnable {

    private final JavaPlugin plugin;
    private final ChunkBlockStore store;
    private final double chance;
    private final Random random = new Random();

    /**
     * @param plugin BlockForge本体
     * @param store  走査対象ストア
     * @param chance 1ブロックあたりの採択確率（0..1）
     */
    public RandomTicker(JavaPlugin plugin, ChunkBlockStore store, double chance) {
        this.plugin = plugin;
        this.store = store;
        this.chance = chance;
    }

    @Override
    public void run() {
        if (chance <= 0.0D) {
            return;
        }
        store.forEachLoaded(this::tick);
    }

    private void tick(Block block, CustomBlockType type) {
        BiConsumer<Block, CustomBlockInstance> handler = type.tickHandler();
        if (handler == null) {
            return;
        }
        if (chance < 1.0D && random.nextDouble() >= chance) {
            return;
        }
        try {
            handler.accept(block, new CustomBlockInstance(block, type));
        } catch (Throwable throwable) {
            plugin.getLogger().warning("tickHandler of " + type.id() + " threw: " + throwable);
        }
    }
}
