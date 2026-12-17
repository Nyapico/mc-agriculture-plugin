package com.syatiku.agriculture.recipe;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.plugin.Plugin;

import com.syatiku.agriculture.crop.CropDefinition;
import com.syatiku.agriculture.crop.CropRegistry;
import com.syatiku.agriculture.item.ItemRegistry;

/**
 * クラフトレシピの登録・再登録を担う。
 */
public final class RecipeManager {

    /** 作物→種レシピの NamespacedKey 接頭辞。 */
    private static final String SEED_RECIPE_KEY_PREFIX = "seed_from_";

    private final Plugin plugin;
    private final Logger log;
    private final ItemRegistry items;
    private final CropRegistry crops;
    private final List<NamespacedKey> registered = new ArrayList<>();

    /**
     * @param plugin Agriculture プラグイン本体
     * @param items  アイテムレジストリ
     * @param crops  作物レジストリ（収穫物→種レシピの生成に使う）
     */
    public RecipeManager(Plugin plugin, ItemRegistry items, CropRegistry crops) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
        this.items = items;
        this.crops = crops;
    }

    /** 登録済みレシピを全て削除してから、レシピを再登録する。 */
    public void register() {
        unregister();

        // 肥料: 骨粉×3 + 小麦×1 → 肥料×2
        ItemStack fertilizer = items.createItem("fertilizer", 2);
        if (fertilizer != null) {
            NamespacedKey key = new NamespacedKey(plugin, "fertilizer");
            ShapelessRecipe recipe = new ShapelessRecipe(key, fertilizer);
            recipe.addIngredient(3, Material.BONE_MEAL);
            recipe.addIngredient(1, Material.WHEAT);
            add(key, recipe);
        } else {
            log.warning("レシピ登録スキップ: アイテム 'fertilizer' が items.yml にありません。");
        }

        registerSeedRecipes();

        Bukkit.updateRecipes();
        log.info("レシピを " + registered.size() + " 件登録しました。");
    }

    /**
     * 各作物について「収穫物×1 → 種×1」のクラフトレシピを登録する。
     *
     * <p>独自アイテムは全て {@link ItemRegistry#BASE_MATERIAL}（紙）ベースで PDC の item id
     * だけが違うため、{@code addIngredient(Material.PAPER)} で材料を指定すると独自アイテム全種が
     * マッチしてしまう。材料は必ず {@link RecipeChoice.ExactChoice} で収穫物そのものを指定する。</p>
     */
    private void registerSeedRecipes() {
        for (CropDefinition def : crops.getCrops()) {
            if (!isValidKeyPart(def.id())) {
                // NamespacedKey は [a-z0-9_.-] しか受け付けず、違反すると例外で
                // 以降の作物の登録ごと落ちる。CropRegistry は a-z0-9_ しか通さないが、
                // API 経由で registerCrop された作物は検証を通っていない
                log.warning("レシピ登録スキップ: 作物ID '" + def.id() + "' はレシピキーに使えない文字を含みます。");
                continue;
            }

            ItemStack produce = items.createItem(def.produceItemId(), 1);
            if (produce == null) {
                log.warning("レシピ登録スキップ: 作物 '" + def.id() + "' の収穫物 '"
                        + def.produceItemId() + "' が items.yml にありません。");
                continue;
            }
            ItemStack seed = items.createItem(def.seedItemId(), 1);
            if (seed == null) {
                log.warning("レシピ登録スキップ: 作物 '" + def.id() + "' の種 '"
                        + def.seedItemId() + "' が items.yml にありません。");
                continue;
            }

            NamespacedKey key = new NamespacedKey(plugin, SEED_RECIPE_KEY_PREFIX + def.id());
            ShapelessRecipe recipe = new ShapelessRecipe(key, seed);
            recipe.addIngredient(new RecipeChoice.ExactChoice(produce));
            add(key, recipe);
        }
    }

    /** NamespacedKey のキー部に使える文字は a-z / 0-9 / _ / . / - のみ。 */
    private static boolean isValidKeyPart(String id) {
        if (id == null || id.isEmpty()) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '.' || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private void add(NamespacedKey key, org.bukkit.inventory.Recipe recipe) {
        // 既存の同名レシピ（前回起動分など）を除去してから追加
        Bukkit.removeRecipe(key);
        if (Bukkit.addRecipe(recipe)) {
            registered.add(key);
        } else {
            log.warning("レシピの追加に失敗しました: " + key);
        }
    }

    /** 本プラグインが登録したレシピを全て削除する。 */
    public void unregister() {
        for (NamespacedKey key : registered) {
            Bukkit.removeRecipe(key);
        }
        registered.clear();
    }
}
