package com.syatiku.agriculture.item;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.FoodProperties;
import io.papermc.paper.datacomponent.item.consumable.ConsumeEffect;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * カスタムアイテムのレジストリ。items.yml の読み込みと ItemStack 生成・判定を担う。
 *
 * <p>カスタムアイテムの判定根拠は PDC キー {@code agriculture:item_id} のみ。
 * ItemStack の similar 比較は一切行わない。</p>
 */
public final class ItemRegistry {

    /** ベースマテリアル（バニラ挙動を持たないアイテム）。 */
    public static final Material BASE_MATERIAL = Material.PAPER;

    private static final float DEFAULT_EAT_SECONDS = 1.6f;

    private final Plugin plugin;
    private final Logger log;
    private final NamespacedKey itemIdKey;
    private final Map<String, ItemDefinition> definitions = new LinkedHashMap<>();

    /**
     * @param plugin Agriculture プラグイン本体
     */
    public ItemRegistry(Plugin plugin) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
        // plugin名は "Agriculture" なので小文字化され "agriculture:item_id" になる
        this.itemIdKey = new NamespacedKey(plugin, "item_id");
    }

    /** @return PDCキー {@code agriculture:item_id} */
    public NamespacedKey itemIdKey() {
        return itemIdKey;
    }

    /**
     * items.yml を読み込んで定義を再構築する。不正値はログ警告のうえデフォルトを使う。
     *
     * @param config items.yml の内容
     */
    public void load(FileConfiguration config) {
        definitions.clear();
        ConfigurationSection root = config.getConfigurationSection("items");
        if (root == null) {
            log.warning("items.yml に 'items' セクションがありません。カスタムアイテムは登録されません。");
            return;
        }
        for (String id : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(id);
            if (sec == null) {
                log.warning("items.yml: '" + id + "' はマップ形式ではありません。スキップします。");
                continue;
            }
            if (!isValidId(id)) {
                log.warning("items.yml: アイテムID '" + id + "' に使えない文字が含まれます（a-z 0-9 _ のみ）。スキップします。");
                continue;
            }
            definitions.put(id, parseItem(id, sec));
        }
        log.info("items.yml: " + definitions.size() + " 件のアイテムを読み込みました。");
    }

    private ItemDefinition parseItem(String id, ConfigurationSection sec) {
        String name = sec.getString("name");
        if (name == null || name.isBlank()) {
            log.warning("items.yml[" + id + "]: name が未設定です。IDを表示名に使います。");
            name = id;
        }
        String model = sec.getString("model");
        if (model == null || model.isBlank()) {
            model = "agriculture:" + id;
        } else if (!isValidKey(model)) {
            log.warning("items.yml[" + id + "]: model '" + model + "' が不正なキーです。'agriculture:" + id + "' を使います。");
            model = "agriculture:" + id;
        }

        ItemDefinition.FoodSpec food = null;
        ConfigurationSection foodSec = sec.getConfigurationSection("food");
        if (foodSec != null) {
            int nutrition = foodSec.getInt("nutrition", 1);
            if (nutrition < 0) {
                log.warning("items.yml[" + id + "]: food.nutrition が負です。0 にします。");
                nutrition = 0;
            }
            double satRaw = foodSec.getDouble("saturation", 0.0D);
            if (satRaw < 0.0D) {
                log.warning("items.yml[" + id + "]: food.saturation が負です。0 にします。");
                satRaw = 0.0D;
            }
            double eatRaw = sec.getDouble("eat-seconds", DEFAULT_EAT_SECONDS);
            if (eatRaw <= 0.0D) {
                log.warning("items.yml[" + id + "]: eat-seconds が0以下です。" + DEFAULT_EAT_SECONDS + " にします。");
                eatRaw = DEFAULT_EAT_SECONDS;
            }
            food = new ItemDefinition.FoodSpec(nutrition, (float) satRaw, (float) eatRaw, parseEffects(id, sec));
        } else if (sec.contains("eat-seconds") || sec.contains("effects")) {
            log.warning("items.yml[" + id + "]: food セクションが無いため eat-seconds/effects は無視されます。");
        }

        return new ItemDefinition(id, name, model, food);
    }

    private List<PotionEffect> parseEffects(String id, ConfigurationSection sec) {
        List<PotionEffect> out = new ArrayList<>();
        List<Map<?, ?>> raw = sec.getMapList("effects");
        for (Map<?, ?> entry : raw) {
            Object typeObj = entry.get("type");
            if (typeObj == null) {
                log.warning("items.yml[" + id + "]: effects の要素に type がありません。スキップします。");
                continue;
            }
            PotionEffectType type = resolveEffectType(String.valueOf(typeObj));
            if (type == null) {
                log.warning("items.yml[" + id + "]: 不明なポーション効果 '" + typeObj + "'。スキップします。");
                continue;
            }
            int duration = intOf(entry.get("duration-ticks"), 100);
            if (duration <= 0) {
                log.warning("items.yml[" + id + "]: duration-ticks が0以下です。100 にします。");
                duration = 100;
            }
            int amplifier = intOf(entry.get("amplifier"), 0);
            if (amplifier < 0) {
                log.warning("items.yml[" + id + "]: amplifier が負です。0 にします。");
                amplifier = 0;
            }
            out.add(new PotionEffect(type, duration, amplifier));
        }
        return out;
    }

    private static PotionEffectType resolveEffectType(String name) {
        String normalized = name.toLowerCase(Locale.ROOT).trim();
        NamespacedKey key = NamespacedKey.fromString(normalized.contains(":") ? normalized : "minecraft:" + normalized);
        if (key == null) {
            return null;
        }
        return Registry.POTION_EFFECT_TYPE.get(key);
    }

    private static int intOf(Object o, int def) {
        if (o instanceof Number n) {
            return n.intValue();
        }
        if (o != null) {
            try {
                return Integer.parseInt(String.valueOf(o).trim());
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return def;
    }

    private static boolean isValidId(String id) {
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_';
            if (!ok) {
                return false;
            }
        }
        return !id.isEmpty();
    }

    private static boolean isValidKey(String key) {
        try {
            Key.key(key);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** @return 登録済みアイテムID一覧（yml記述順） */
    public Collection<String> itemIds() {
        return List.copyOf(definitions.keySet());
    }

    /**
     * @param itemId アイテムID
     * @return 定義。未登録なら null
     */
    public ItemDefinition getDefinition(String itemId) {
        return itemId == null ? null : definitions.get(itemId);
    }

    /**
     * カスタムアイテムを生成する。
     *
     * @param itemId アイテムID
     * @param amount 個数（1以上に丸められる）
     * @return 生成された ItemStack。未登録IDなら null
     */
    public ItemStack createItem(String itemId, int amount) {
        ItemDefinition def = getDefinition(itemId);
        if (def == null) {
            return null;
        }
        int amt = Math.max(1, amount);
        ItemStack stack = new ItemStack(BASE_MATERIAL, amt);
        stack.setData(DataComponentTypes.ITEM_MODEL, Key.key(def.modelKey()));
        // ITEM_NAME はイタリックにならず、リネーム扱いにもならない
        stack.setData(DataComponentTypes.ITEM_NAME,
                Component.text(def.displayName()).color(NamedTextColor.WHITE));

        if (def.isFood()) {
            ItemDefinition.FoodSpec food = def.food();
            stack.setData(DataComponentTypes.FOOD, FoodProperties.food()
                    .nutrition(food.nutrition())
                    .saturation(food.saturation())
                    .build());
            Consumable.Builder consumable = Consumable.consumable()
                    .consumeSeconds(food.eatSeconds())
                    .animation(ItemUseAnimation.EAT)
                    .hasConsumeParticles(true);
            if (!food.effects().isEmpty()) {
                consumable.addEffect(ConsumeEffect.applyStatusEffects(List.copyOf(food.effects()), 1.0F));
            }
            stack.setData(DataComponentTypes.CONSUMABLE, consumable.build());
        }

        stack.editPersistentDataContainer(pdc -> pdc.set(itemIdKey, PersistentDataType.STRING, def.id()));
        return stack;
    }

    /**
     * カスタムアイテム判定の唯一の入口。
     *
     * @param stack 判定対象（null可）
     * @return カスタムアイテムIDまたは null
     */
    public String getItemId(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getType() != BASE_MATERIAL) {
            return null;
        }
        return stack.getPersistentDataContainer().get(itemIdKey, PersistentDataType.STRING);
    }

    /**
     * 指定IDのカスタムアイテムかどうか。
     *
     * @param stack  判定対象（null可）
     * @param itemId 期待するアイテムID
     * @return 一致すれば true
     */
    public boolean isItem(ItemStack stack, String itemId) {
        return itemId != null && itemId.equals(getItemId(stack));
    }

    /** @return 所属プラグイン */
    public Plugin plugin() {
        return plugin;
    }
}
