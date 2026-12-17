package com.syatiku.agriculture.level;

import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * 農業レベル。経験値の加算とレベルの計算、レベルに応じた補正を一手に持つ。
 *
 * <p><b>成長判定はメインスレッドで走る</b>（BlockForge の RandomTicker は runTaskTimer）。
 * そこで DB を引くと固まるので、累計経験値はメモリに載せておき、DB は非同期で読み書きする。
 * 未ロードの人は「Lv1 扱い」で進め、ロードが済んだら差し替わる。</p>
 */
public final class LevelManager {

    private static final double DEFAULT_CUBIC_A = 0.6D;
    private static final double DEFAULT_CUBIC_B = 15.0D;
    private static final double DEFAULT_CUBIC_C = 120.0D;
    private static final int DEFAULT_MAX_LEVEL = 100;

    private final Plugin plugin;
    private final LevelStorage storage;
    private final PlanterStore planters;
    private final LevelCurve curve;

    /** 累計経験値のキャッシュ。UUID → total_exp。 */
    private final Map<UUID, Long> cache = new ConcurrentHashMap<>();

    private final boolean enabled;
    private final int defaultExp;
    private final Map<String, Integer> expByCrop = new ConcurrentHashMap<>();
    private final double extraDropChancePerLevel;
    private final int maxExtraDrops;
    private final double growthMultiplierAtMax;

    /**
     * @param available DB のテーブル準備が済んだか。false なら設定に関係なく無効にする
     */
    public LevelManager(Plugin plugin, FileConfiguration config, LevelStorage storage, PlanterStore planters,
                        boolean available) {
        this.plugin = plugin;
        this.storage = storage;
        this.planters = planters;

        ConfigurationSection s = config.getConfigurationSection("levels");
        this.enabled = available && s != null && s.getBoolean("enabled", true);
        int maxLevel = s == null ? DEFAULT_MAX_LEVEL : s.getInt("max-level", DEFAULT_MAX_LEVEL);
        this.curve = new LevelCurve(
                s == null ? DEFAULT_CUBIC_A : s.getDouble("curve-cubic.a", DEFAULT_CUBIC_A),
                s == null ? DEFAULT_CUBIC_B : s.getDouble("curve-cubic.b", DEFAULT_CUBIC_B),
                s == null ? DEFAULT_CUBIC_C : s.getDouble("curve-cubic.c", DEFAULT_CUBIC_C),
                maxLevel);

        this.defaultExp = s == null ? 3 : s.getInt("exp.default", 3);
        ConfigurationSection byCrop = s == null ? null : s.getConfigurationSection("exp.by-crop");
        if (byCrop != null) {
            for (String id : byCrop.getKeys(false)) {
                expByCrop.put(id, byCrop.getInt(id, defaultExp));
            }
        }
        this.extraDropChancePerLevel = s == null ? 0.005D : s.getDouble("bonus.extra-drop-chance-per-level", 0.005D);
        this.maxExtraDrops = s == null ? 2 : s.getInt("bonus.max-extra-drops", 2);
        this.growthMultiplierAtMax = s == null ? 1.5D : s.getDouble("bonus.growth-multiplier-at-max", 1.5D);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public LevelCurve curve() {
        return curve;
    }

    public PlanterStore planters() {
        return planters;
    }

    // ---------------------------------------------------------------- 読み書き

    /** ログイン時などに非同期で DB から載せる。 */
    public void loadAsync(UUID uuid) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                cache.put(uuid, storage.load(uuid));
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "農業レベルの読み込みに失敗: " + uuid, e);
            }
        });
    }

    public void unload(UUID uuid) {
        cache.remove(uuid);
    }

    /** 累計経験値。未ロードなら 0（= Lv1 扱い）。 */
    public long totalExp(UUID uuid) {
        return cache.getOrDefault(uuid, 0L);
    }

    public int level(UUID uuid) {
        return curve.levelFor(totalExp(uuid));
    }

    /**
     * 経験値を足す。キャッシュを先に更新して体感を即時にし、DB は非同期で加算する。
     * 返り値は「レベルが上がったなら新しいレベル、上がっていなければ -1」。
     */
    public int addExp(Player player, long delta) {
        if (!enabled || delta <= 0) {
            return -1;
        }
        UUID uuid = player.getUniqueId();
        long before = totalExp(uuid);
        long after = before + delta;
        cache.put(uuid, after);

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                // DB 側の合計を正とする。他鯖で同時に積んでいれば、ここで追いつく
                long authoritative = storage.add(uuid, player.getName(), delta);
                cache.put(uuid, authoritative);
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "農業レベルの保存に失敗: " + player.getName(), e);
            }
        });

        int lvBefore = curve.levelFor(before);
        int lvAfter = curve.levelFor(after);
        return lvAfter > lvBefore ? lvAfter : -1;
    }

    /** 運営用。累計を直接置く。 */
    public void setTotalExp(UUID uuid, String name, long totalExp) {
        long v = Math.max(0L, totalExp);
        cache.put(uuid, v);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                storage.set(uuid, name, v);
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "農業レベルの設定に失敗: " + name, e);
            }
        });
    }

    // ---------------------------------------------------------------- 補正

    /** 作物 1 回の収穫で入る経験値。 */
    public int expFor(String cropId) {
        return expByCrop.getOrDefault(cropId, defaultExp);
    }

    /**
     * 追加ドロップの個数を抽選する。
     *
     * <p>倍率にすると端数で揉め、高レベルで指数的に増える。確率にすれば
     * 「1 回の体感は小さいが、長期では確実に得」の形になる。</p>
     */
    public int rollExtraDrops(int level, java.util.random.RandomGenerator random) {
        if (!enabled || maxExtraDrops <= 0) {
            return 0;
        }
        double chance = Math.min(1.0D, extraDropChancePerLevel * (level - 1));
        int extra = 0;
        for (int i = 0; i < maxExtraDrops; i++) {
            if (random.nextDouble() < chance) {
                extra++;
            }
        }
        return extra;
    }

    /**
     * そのブロックを植えた人のレベルに応じた成長倍率。Lv1 で 1.0、上限で
     * {@code growth-multiplier-at-max}。植えた人が分からなければ 1.0。
     *
     * <p>「収穫する人」ではなく「植えた人」で見るのは、他人の畑を刈る人が
     * 得をしないようにするため。</p>
     */
    public double growthMultiplier(Block block) {
        if (!enabled) {
            return 1.0D;
        }
        UUID planter = planters.get(block);
        if (planter == null) {
            return 1.0D;
        }
        int level = level(planter);
        int max = curve.maxLevel();
        if (max <= 1) {
            return 1.0D;
        }
        double t = (double) (level - 1) / (double) (max - 1);
        return 1.0D + (growthMultiplierAtMax - 1.0D) * Math.max(0.0D, Math.min(1.0D, t));
    }
}
