package com.syatiku.agriculture;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.logging.Level;

import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import com.syatiku.agriculture.api.AgricultureAPI;
import com.syatiku.agriculture.command.AgriCommand;
import com.syatiku.agriculture.config.AgricultureConfig;
import com.syatiku.agriculture.crop.CropRegistry;
import com.syatiku.agriculture.item.ItemRegistry;
import com.syatiku.agriculture.level.LevelManager;
import com.syatiku.agriculture.level.LevelStorage;
import com.syatiku.agriculture.level.PlanterStore;
import com.syatiku.agriculture.listener.BreakListener;
import com.syatiku.agriculture.listener.HarvestLevelListener;
import com.syatiku.agriculture.listener.InteractListener;
import com.syatiku.agriculture.listener.PlantListener;
import com.syatiku.agriculture.listener.SeedDropListener;
import com.syatiku.agriculture.recipe.RecipeManager;

/**
 * Agriculture プラグイン本体。BlockForge のカスタムブロックエンジン上に作物システムを構築する。
 */
public final class AgriculturePlugin extends JavaPlugin {

    private final AgricultureConfig settings = new AgricultureConfig();

    private ItemRegistry itemRegistry;
    private CropRegistry cropRegistry;
    private RecipeManager recipeManager;
    private LevelManager levelManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveResourceIfMissing("items.yml");
        saveResourceIfMissing("crops.yml");

        this.itemRegistry = new ItemRegistry(this);
        this.cropRegistry = new CropRegistry(this, itemRegistry);
        this.recipeManager = new RecipeManager(this, itemRegistry, cropRegistry);

        AgricultureAPI.init(cropRegistry, itemRegistry);

        reloadAll();

        PlanterStore planters = new PlanterStore(this);
        this.levelManager = setupLevels(planters);
        cropRegistry.setGrowthModifier(levelManager::growthMultiplier);

        getServer().getPluginManager().registerEvents(new PlantListener(cropRegistry, itemRegistry, planters), this);
        getServer().getPluginManager().registerEvents(new InteractListener(cropRegistry, itemRegistry), this);
        getServer().getPluginManager().registerEvents(new BreakListener(cropRegistry, planters), this);
        getServer().getPluginManager().registerEvents(new HarvestLevelListener(levelManager), this);
        getServer().getPluginManager().registerEvents(new SeedDropListener(cropRegistry, itemRegistry, settings), this);

        PluginCommand command = getCommand("agri");
        if (command == null) {
            getLogger().severe("plugin.yml にコマンド 'agri' が定義されていません。");
        } else {
            AgriCommand executor = new AgriCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }

        getLogger().info("Agriculture を有効化しました。");
    }

    /**
     * 農業レベルの準備。DB に繋がらなければ機能ごと止め、作物そのものは従来どおり動かす。
     * レベル無しでも畑は困らないが、畑が止まると全員が困るため。
     */
    private LevelManager setupLevels(PlanterStore planters) {
        LevelStorage storage = new LevelStorage(getConfig());
        boolean available = false;
        if (getConfig().getBoolean("levels.enabled", true)) {
            try {
                storage.createTables();
                available = true;
            } catch (SQLException e) {
                getLogger().log(Level.SEVERE, "農業レベルの DB に接続できません。レベル機能を無効にして続行します。", e);
            }
        }
        LevelManager manager = new LevelManager(this, getConfig(), storage, planters, available);
        if (manager.isEnabled()) {
            // /reload や途中有効化でも、いる人のレベルを載せておく
            for (Player online : getServer().getOnlinePlayers()) {
                manager.loadAsync(online.getUniqueId());
            }
            getLogger().info("農業レベル: 有効（上限 Lv" + manager.curve().maxLevel() + "）");
        } else {
            getLogger().info("農業レベル: 無効");
        }
        return manager;
    }

    @Override
    public void onDisable() {
        if (recipeManager != null) {
            recipeManager.unregister();
        }
        AgricultureAPI.shutdown();
    }

    /**
     * config.yml / items.yml / crops.yml を再読込し、レシピを再登録する。
     */
    public void reloadAll() {
        reloadConfig();
        settings.load(getConfig(), getLogger());
        itemRegistry.load(loadYaml("items.yml"));
        cropRegistry.load(loadYaml("crops.yml"));
        recipeManager.register();
    }

    /**
     * データフォルダのYAMLを読み込む。ファイルが無い場合は jar 内のデフォルトを直接読む。
     *
     * @param name ファイル名
     * @return 読み込まれた設定
     */
    private FileConfiguration loadYaml(String name) {
        File file = new File(getDataFolder(), name);
        if (file.isFile()) {
            return YamlConfiguration.loadConfiguration(file);
        }
        InputStream defaults = getResource(name);
        if (defaults == null) {
            getLogger().severe(name + " が見つかりません（データフォルダ・jar内ともに存在しません）。");
            return new YamlConfiguration();
        }
        getLogger().warning(name + " がデータフォルダにありません。jar内のデフォルトを使用します。");
        try (Reader reader = new InputStreamReader(defaults, StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        } catch (IOException e) {
            getLogger().severe(name + " の読み込みに失敗しました: " + e.getMessage());
            return new YamlConfiguration();
        }
    }

    private void saveResourceIfMissing(String name) {
        File file = new File(getDataFolder(), name);
        if (file.exists()) {
            return;
        }
        if (getResource(name) == null) {
            getLogger().warning("jar内に " + name + " が見つかりません。");
            return;
        }
        saveResource(name, false);
    }

    /** @return アイテムレジストリ */
    public ItemRegistry itemRegistry() {
        return itemRegistry;
    }

    /** @return 作物レジストリ */
    public CropRegistry cropRegistry() {
        return cropRegistry;
    }

    /** @return 設定値 */
    public AgricultureConfig settings() {
        return settings;
    }

    /** @return 農業レベル */
    public LevelManager levels() {
        return levelManager;
    }
}
