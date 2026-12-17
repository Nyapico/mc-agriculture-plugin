package com.syatiku.agriculture.api;

import java.util.Collection;

import org.bukkit.inventory.ItemStack;

import com.syatiku.agriculture.crop.CropDefinition;
import com.syatiku.agriculture.crop.CropRegistry;
import com.syatiku.agriculture.item.ItemRegistry;

/**
 * Agriculture の公開API。{@code onEnable} で初期化され、以降 {@link #get()} で取得できる。
 */
public final class AgricultureAPI {

    private static AgricultureAPI instance;

    private final CropRegistry crops;
    private final ItemRegistry items;

    private AgricultureAPI(CropRegistry crops, ItemRegistry items) {
        this.crops = crops;
        this.items = items;
    }

    /**
     * シングルトンを初期化する（プラグイン内部専用）。
     *
     * @param crops 作物レジストリ
     * @param items アイテムレジストリ
     * @return 生成されたインスタンス
     */
    public static AgricultureAPI init(CropRegistry crops, ItemRegistry items) {
        instance = new AgricultureAPI(crops, items);
        return instance;
    }

    /** シングルトンを破棄する（プラグイン内部専用）。 */
    public static void shutdown() {
        instance = null;
    }

    /**
     * @return APIインスタンス
     * @throws IllegalStateException Agriculture が有効化されていない場合
     */
    public static AgricultureAPI get() {
        if (instance == null) {
            throw new IllegalStateException("AgricultureAPI is not initialized (plugin not enabled)");
        }
        return instance;
    }

    /**
     * 作物を登録する。BlockForge へのカスタムブロックtype登録も内部で実施する。
     *
     * @param def 作物定義
     */
    public void registerCrop(CropDefinition def) {
        crops.registerCrop(def);
    }

    /**
     * @param id 作物ID
     * @return 作物定義。未登録なら null
     */
    public CropDefinition getCrop(String id) {
        return crops.getCrop(id);
    }

    /** @return 登録済み作物一覧 */
    public Collection<CropDefinition> getCrops() {
        return crops.getCrops();
    }

    /**
     * カスタムアイテムを生成する。
     *
     * @param itemId アイテムID
     * @param amount 個数
     * @return 生成された ItemStack。未登録IDなら null
     */
    public ItemStack createItem(String itemId, int amount) {
        return items.createItem(itemId, amount);
    }

    /**
     * カスタムアイテム判定（PDC {@code agriculture:item_id} のみを根拠とする）。
     *
     * @param stack 判定対象（null可）
     * @return アイテムID。カスタムアイテムでなければ null
     */
    public String getItemId(ItemStack stack) {
        return items.getItemId(stack);
    }

    /** @return 作物レジストリ（内部利用） */
    public CropRegistry cropRegistry() {
        return crops;
    }

    /** @return アイテムレジストリ（内部利用） */
    public ItemRegistry itemRegistry() {
        return items;
    }
}
