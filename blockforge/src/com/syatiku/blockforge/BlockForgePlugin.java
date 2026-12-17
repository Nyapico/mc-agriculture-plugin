package com.syatiku.blockforge;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import com.syatiku.blockforge.api.BlockForgeAPI;
import com.syatiku.blockforge.command.RepairCommand;
import com.syatiku.blockforge.listener.ProtectionListener;
import com.syatiku.blockforge.storage.ChunkBlockStore;
import com.syatiku.blockforge.tick.RandomTicker;

/**
 * BlockForge 本体。tripwire のステートを乗っ取ったカスタムブロックエンジンを提供する。
 */
public final class BlockForgePlugin extends JavaPlugin {

    private BlockForgeAPI api;
    private RandomTicker ticker;
    private ProtectionListener protection;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        long interval = Math.max(1L, getConfig().getLong("tick-interval-ticks", 100L));
        double chance = clamp(getConfig().getDouble("tick-chance", 0.3D));

        this.api = BlockForgeAPI.initialize(this);
        ChunkBlockStore store = api.store();

        getServer().getPluginManager().registerEvents(store, this);
        this.protection = new ProtectionListener(this, api);
        getServer().getPluginManager().registerEvents(protection, this);

        RepairCommand repair = new RepairCommand(this, api);
        PluginCommand command = getCommand("blockforge");
        if (command != null) {
            command.setExecutor(repair);
            command.setTabCompleter(repair);
        } else {
            getLogger().warning("コマンド blockforge を登録できませんでした（plugin.yml を確認）。");
        }

        // リロード時など、既にロード済みのチャンクを取り込む
        store.loadExistingChunks();

        this.ticker = new RandomTicker(this, store, chance);
        this.ticker.runTaskTimer(this, interval, interval);

        getLogger().info("BlockForge 有効化完了 (interval=" + interval + " ticks, chance=" + chance + ")");
    }

    @Override
    public void onDisable() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        if (protection != null) {
            protection.shutdown();
            protection = null;
        }
        if (api != null) {
            api.store().clear();
            BlockForgeAPI.shutdown();
            api = null;
        }
        getLogger().info("BlockForge 無効化完了");
    }

    private static double clamp(double value) {
        if (value < 0.0D) {
            return 0.0D;
        }
        return Math.min(value, 1.0D);
    }
}
