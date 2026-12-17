package com.syatiku.agriculture.config;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import org.bukkit.configuration.file.FileConfiguration;

/**
 * config.yml の設定値保持。不正値はログ警告のうえデフォルトを使う。
 */
public final class AgricultureConfig {

    private static final double DEFAULT_GRASS_SEED_CHANCE = 0.07D;
    private static final List<String> DEFAULT_GRASS_SEED_CROPS = List.of(
            "tomato", "corn", "cucumber", "eggplant",
            "cabbage", "broccoli", "sweet_potato", "onion");

    private double grassSeedChance = DEFAULT_GRASS_SEED_CHANCE;
    private List<String> grassSeedCrops = DEFAULT_GRASS_SEED_CROPS;

    /**
     * 設定を読み込む。
     *
     * @param config config.yml の内容
     * @param log    ログ出力先
     */
    public void load(FileConfiguration config, Logger log) {
        double chance = config.getDouble("grass-seed-chance", DEFAULT_GRASS_SEED_CHANCE);
        if (chance < 0.0D || chance > 1.0D) {
            log.warning("config.yml: grass-seed-chance " + chance + " が範囲外(0..1)です。"
                    + DEFAULT_GRASS_SEED_CHANCE + " を使います。");
            chance = DEFAULT_GRASS_SEED_CHANCE;
        }
        this.grassSeedChance = chance;

        List<String> cropIds = new ArrayList<>(config.getStringList("grass-seed-crops"));
        cropIds.removeIf(s -> s == null || s.isBlank());
        if (cropIds.isEmpty()) {
            this.grassSeedCrops = DEFAULT_GRASS_SEED_CROPS;
        } else {
            this.grassSeedCrops = List.copyOf(cropIds);
        }
    }

    /** @return 草を壊したときに種がドロップする確率 */
    public double grassSeedChance() {
        return grassSeedChance;
    }

    /** @return 草からドロップする種の候補作物ID一覧（等確率） */
    public List<String> grassSeedCrops() {
        return grassSeedCrops;
    }
}
