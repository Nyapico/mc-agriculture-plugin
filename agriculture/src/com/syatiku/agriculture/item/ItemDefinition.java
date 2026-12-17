package com.syatiku.agriculture.item;

import java.util.List;

import org.bukkit.potion.PotionEffect;

/**
 * カスタムアイテム1種の定義（items.yml の1エントリ相当）。
 *
 * @param id          アイテムID（例 "tomato"）。PDC `agriculture:item_id` に格納される値
 * @param displayName 表示名
 * @param modelKey    ITEM_MODEL に使うキー文字列（例 "agriculture:tomato"）
 * @param food        食料設定（食べられないアイテムは null）
 */
public record ItemDefinition(
        String id,
        String displayName,
        String modelKey,
        FoodSpec food
) {
    /** @return 食料かどうか */
    public boolean isFood() {
        return food != null;
    }

    /**
     * 食料としての設定。
     *
     * @param nutrition   満腹度回復量（0以上）
     * @param saturation  隠し満腹度（0以上）
     * @param eatSeconds  食べるのにかかる秒数（0より大）
     * @param effects     食べたときに付与する効果（空可）
     */
    public record FoodSpec(int nutrition, float saturation, float eatSeconds, List<PotionEffect> effects) {}
}
