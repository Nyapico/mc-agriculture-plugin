package com.syatiku.agriculture.level;

/**
 * レベルごとの必要経験値。
 *
 * <p>式は FishingSystem と同じ cubic（{@code a·Lv³ + b·Lv² + c}）。釣りと農業で
 * 「Lv50 の重さ」が揃うように、既定値もそのまま流用している。</p>
 */
public final class LevelCurve {

    private final double a;
    private final double b;
    private final double c;
    private final int maxLevel;

    public LevelCurve(double a, double b, double c, int maxLevel) {
        this.a = a;
        this.b = b;
        this.c = c;
        this.maxLevel = Math.max(1, maxLevel);
    }

    /** {@code level} から次のレベルへ上がるのに必要な経験値。上限なら 0。 */
    public long requiredFor(int level) {
        if (level >= maxLevel) {
            return 0L;
        }
        double v = a * level * level * level + b * level * level + c;
        return Math.max(1L, Math.round(v));
    }

    /**
     * 累計経験値からレベルを求める。
     *
     * <p>累計で持つのは、途中で式を調整しても「積んだ経験値」自体は失われないようにするため。
     * レベルは毎回ここで計算し直す。</p>
     */
    public int levelFor(long totalExp) {
        int level = 1;
        long remain = totalExp;
        while (level < maxLevel) {
            long need = requiredFor(level);
            if (remain < need) {
                break;
            }
            remain -= need;
            level++;
        }
        return level;
    }

    /** いまのレベル内で積んだ経験値（進捗バー用）。 */
    public long progressWithin(long totalExp) {
        int level = 1;
        long remain = totalExp;
        while (level < maxLevel) {
            long need = requiredFor(level);
            if (remain < need) {
                break;
            }
            remain -= need;
            level++;
        }
        return remain;
    }

    public int maxLevel() {
        return maxLevel;
    }
}
