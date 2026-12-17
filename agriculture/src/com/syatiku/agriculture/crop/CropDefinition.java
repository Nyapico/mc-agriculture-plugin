package com.syatiku.agriculture.crop;

import java.util.List;

/**
 * 作物1種の定義（crops.yml の1エントリ相当）。
 *
 * @param id                 作物ID（例 "tomato"）
 * @param displayName        表示名
 * @param seedItemId         種アイテムID（items.yml のキー）
 * @param produceItemId      収穫物アイテムID（items.yml のキー）
 * @param stageStateIndices  各ステージのBlockForgeステートインデックス（0..31）。要素数がステージ数
 * @param growthChance       ランダムティック採択時に成功1回を積む確率（0.0..1.0）
 * @param growthSteps        1段階進むのに必要な成功回数（1以上）。肥料1個も成功1回ぶん
 * @param minLight           成長に必要な最低明るさ（0..15）
 * @param harvestMin         右クリック収穫時の収穫物個数（最小、1以上）
 * @param harvestMax         右クリック収穫時の収穫物個数（最大、harvestMin以上）
 * @param breakDropsProduce  最終段階で破壊した場合に収穫物も落とすか
 */
public record CropDefinition(
        String id,
        String displayName,
        String seedItemId,
        String produceItemId,
        List<Integer> stageStateIndices,
        double growthChance,
        int growthSteps,
        int minLight,
        int harvestMin,
        int harvestMax,
        boolean breakDropsProduce
) {
    /** @return ステージ数（4固定ではない） */
    public int stageCount() {
        return stageStateIndices.size();
    }

    /** @return 最終ステージ番号（0始まり） */
    public int finalStage() {
        return stageStateIndices.size() - 1;
    }

    /**
     * ステージkに対応するBlockForgeのカスタムブロックtype IDを返す。
     *
     * @param stage ステージ番号（0始まり）
     * @return 例 "agriculture:tomato_stage0"
     */
    public String stageTypeId(int stage) {
        return "agriculture:" + id + "_stage" + stage;
    }

    /**
     * @param stage ステージ番号
     * @return 該当ステージのステートインデックス
     */
    public int stateIndex(int stage) {
        return stageStateIndices.get(stage);
    }
}
