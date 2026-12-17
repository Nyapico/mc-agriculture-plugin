package com.syatiku.agriculture.crop;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.ToDoubleFunction;
import java.util.logging.Logger;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import com.syatiku.agriculture.api.events.CropGrowEvent;
import com.syatiku.agriculture.item.ItemRegistry;
import com.syatiku.blockforge.api.BlockForgeAPI;
import com.syatiku.blockforge.api.CustomBlockType;

/**
 * 作物定義のレジストリ。crops.yml の読み込みと BlockForge への CustomBlockType 登録を担う。
 */
public final class CropRegistry {

    /** 作物ブロックのステージ参照。 */
    public record StageRef(CropDefinition crop, int stage) {
        /** @return 最終ステージかどうか */
        public boolean isFinalStage() {
            return stage >= crop.finalStage();
        }
    }

    private static final int MAX_STATE_INDEX = 31;
    private static final double DEFAULT_GROWTH_CHANCE = 0.3D;
    private static final int DEFAULT_GROWTH_STEPS = 1;
    private static final int MAX_GROWTH_STEPS = 64;
    private static final int DEFAULT_MIN_LIGHT = 9;

    private final Plugin plugin;
    private final Logger log;
    private final ItemRegistry items;

    private final Map<String, CropDefinition> crops = new LinkedHashMap<>();
    /** BlockForge type ID → ステージ参照。 */
    private final Map<String, StageRef> stagesByTypeId = new HashMap<>();
    /** 種アイテムID → 作物定義。 */
    private final Map<String, CropDefinition> cropsBySeedItem = new HashMap<>();
    /**
     * 成長途中のブロック → 現ステージで積んだ成功回数（growth-steps 未満）。
     * <p>永続化しない。再起動・reload で 0 に戻るが、遅くなる方向なので害はない。
     * 成長・破壊時に消すので、残るのは自然要因で消えたブロックのぶんだけ。</p>
     */
    private final Map<Location, Integer> growthProgress = new HashMap<>();
    /**
     * 自然成長の確率に掛ける倍率。既定は 1.0（無補正）。
     * <p>農業レベルなど、作物定義の外側にある要因をここから差し込む。
     * ランダムティックはメインスレッドなので、重い処理や DB 参照を入れてはいけない。</p>
     */
    private ToDoubleFunction<Block> growthModifier = block -> 1.0D;

    /**
     * @param plugin Agriculture プラグイン本体
     * @param items  アイテムレジストリ（種/収穫物の存在確認に使う）
     */
    public CropRegistry(Plugin plugin, ItemRegistry items) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
        this.items = items;
    }

    /**
     * crops.yml を読み込み、各作物を BlockForge に登録する。
     * 不正値はログ警告のうえデフォルトを使い、致命的な不備がある作物のみスキップする。
     *
     * @param config crops.yml の内容
     */
    public void load(FileConfiguration config) {
        Set<String> previousCropIds = new HashSet<>(crops.keySet());
        crops.clear();
        stagesByTypeId.clear();
        cropsBySeedItem.clear();
        growthProgress.clear();

        ConfigurationSection root = config.getConfigurationSection("crops");
        if (root == null) {
            log.warning("crops.yml に 'crops' セクションがありません。作物は登録されません。");
            return;
        }

        Map<Integer, String> stateIndexOwner = new HashMap<>();
        for (String id : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(id);
            if (sec == null) {
                log.warning("crops.yml: '" + id + "' はマップ形式ではありません。スキップします。");
                continue;
            }
            CropDefinition def = parseCrop(id, sec, stateIndexOwner);
            if (def != null) {
                registerCrop(def);
            }
        }

        previousCropIds.removeAll(crops.keySet());
        for (String gone : previousCropIds) {
            log.warning("crops.yml から作物 '" + gone + "' が削除されましたが、BlockForge に登録済みの"
                    + "カスタムブロックtypeは解除できません（API契約に解除手段なし）。"
                    + "既設置ブロックは次回サーバー再起動まで残ります。");
        }
        log.info("crops.yml: " + crops.size() + " 件の作物を読み込みました。");
    }

    private CropDefinition parseCrop(String id, ConfigurationSection sec, Map<Integer, String> stateIndexOwner) {
        if (!isValidId(id)) {
            // 作物IDは BlockForge type ID になり、チャンクPDCへ ';' / '|' 区切りで
            // 保存されるため、区切り文字を含むIDはフォーマットを破壊する
            log.severe("crops.yml: 作物ID '" + id + "' に使えない文字が含まれます（a-z 0-9 _ のみ）。"
                    + "この作物をスキップします。");
            return null;
        }
        String displayName = sec.getString("display-name");
        if (displayName == null || displayName.isBlank()) {
            log.warning("crops.yml[" + id + "]: display-name が未設定です。IDを使います。");
            displayName = id;
        }

        String seedItem = sec.getString("seed-item");
        String produceItem = sec.getString("produce-item");
        if (seedItem == null || seedItem.isBlank()) {
            log.severe("crops.yml[" + id + "]: seed-item が未設定です。この作物をスキップします。");
            return null;
        }
        if (produceItem == null || produceItem.isBlank()) {
            log.severe("crops.yml[" + id + "]: produce-item が未設定です。この作物をスキップします。");
            return null;
        }
        if (items.getDefinition(seedItem) == null) {
            log.severe("crops.yml[" + id + "]: seed-item '" + seedItem + "' が items.yml に存在しません。"
                    + "この作物をスキップします。");
            return null;
        }
        if (items.getDefinition(produceItem) == null) {
            log.severe("crops.yml[" + id + "]: produce-item '" + produceItem + "' が items.yml に存在しません。"
                    + "この作物をスキップします。");
            return null;
        }

        List<Integer> indices = new ArrayList<>();
        for (Object raw : sec.getList("stage-state-indices", List.of())) {
            if (!(raw instanceof Number n)) {
                log.warning("crops.yml[" + id + "]: stage-state-indices に数値でない値 '" + raw + "' があります。無視します。");
                continue;
            }
            int idx = n.intValue();
            if (idx < 0 || idx > MAX_STATE_INDEX) {
                log.warning("crops.yml[" + id + "]: stage-state-indices の値 " + idx
                        + " が範囲外(0..31)です。無視します。");
                continue;
            }
            if (indices.contains(idx)) {
                log.warning("crops.yml[" + id + "]: stage-state-indices に重複した値 " + idx + " があります。無視します。");
                continue;
            }
            String owner = stateIndexOwner.get(idx);
            if (owner != null) {
                log.severe("crops.yml[" + id + "]: ステートインデックス " + idx + " は作物 '" + owner
                        + "' が既に使用しています。この作物をスキップします。");
                return null;
            }
            indices.add(idx);
        }
        if (indices.isEmpty()) {
            log.severe("crops.yml[" + id + "]: 有効な stage-state-indices がありません。この作物をスキップします。");
            return null;
        }
        if (indices.size() < 2) {
            log.warning("crops.yml[" + id + "]: ステージが1つしかありません。成長しない作物になります。");
        }

        double growthChance = sec.getDouble("growth-chance", DEFAULT_GROWTH_CHANCE);
        if (growthChance <= 0.0D || growthChance > 1.0D) {
            log.warning("crops.yml[" + id + "]: growth-chance " + growthChance
                    + " が範囲外(0<x<=1)です。" + DEFAULT_GROWTH_CHANCE + " を使います。");
            growthChance = DEFAULT_GROWTH_CHANCE;
        }

        int growthSteps = sec.getInt("growth-steps", DEFAULT_GROWTH_STEPS);
        if (growthSteps < 1 || growthSteps > MAX_GROWTH_STEPS) {
            log.warning("crops.yml[" + id + "]: growth-steps " + growthSteps
                    + " が範囲外(1.." + MAX_GROWTH_STEPS + ")です。" + DEFAULT_GROWTH_STEPS + " を使います。");
            growthSteps = DEFAULT_GROWTH_STEPS;
        }

        int minLight = sec.getInt("min-light", DEFAULT_MIN_LIGHT);
        if (minLight < 0 || minLight > 15) {
            log.warning("crops.yml[" + id + "]: min-light " + minLight + " が範囲外(0..15)です。"
                    + DEFAULT_MIN_LIGHT + " を使います。");
            minLight = DEFAULT_MIN_LIGHT;
        }

        int min = 1;
        int max = 1;
        ConfigurationSection harvest = sec.getConfigurationSection("harvest-produce");
        if (harvest == null) {
            log.warning("crops.yml[" + id + "]: harvest-produce が未設定です。1個固定にします。");
        } else {
            min = harvest.getInt("min", 1);
            max = harvest.getInt("max", Math.max(min, 1));
            if (min < 0) {
                log.warning("crops.yml[" + id + "]: harvest-produce.min が負です。0 にします。");
                min = 0;
            }
            if (max < min) {
                log.warning("crops.yml[" + id + "]: harvest-produce.max(" + max + ") < min(" + min
                        + ") です。max を min に合わせます。");
                max = min;
            }
        }

        boolean breakDropsProduce = sec.getBoolean("break-drops-produce", true);

        for (int idx : indices) {
            stateIndexOwner.put(idx, id);
        }
        return new CropDefinition(id, displayName, seedItem, produceItem,
                List.copyOf(indices), growthChance, growthSteps, minLight, min, max, breakDropsProduce);
    }

    /** 作物IDに使える文字は a-z / 0-9 / _ のみ（ItemRegistry と同一ルール）。 */
    private static boolean isValidId(String id) {
        if (id == null || id.isEmpty()) {
            return false;
        }
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * 作物を登録し、各ステージを BlockForge の CustomBlockType として登録する。
     * 同一IDの再登録は上書き。
     *
     * @param def 作物定義
     */
    public void registerCrop(CropDefinition def) {
        BlockForgeAPI forge = BlockForgeAPI.get();
        List<String> registeredTypeIds = new ArrayList<>(def.stageCount());

        for (int stage = 0; stage < def.stageCount(); stage++) {
            final int k = stage;
            String typeId = def.stageTypeId(k);

            CustomBlockType.Builder builder = CustomBlockType.builder(typeId, def.stateIndex(k));
            if (k < def.finalStage()) {
                builder.tickHandler((block, instance) -> tryNaturalGrow(block, def, k));
            }
            builder.dropSupplier(instance -> computeBreakDrops(def, k));

            try {
                forge.register(builder.build());
                registeredTypeIds.add(typeId);
            } catch (RuntimeException e) {
                // 一部ステージだけ登録された状態で作物を有効にすると placeBlock/swapType が
                // 例外を投げるため、この作物全体を無効化する。
                // なお BlockForge 側に登録解除APIは無いため、成功済みの type は残る
                // （stagesByTypeId には未登録なので Agriculture からは参照されない）。
                log.severe("BlockForge への type 登録に失敗しました: " + typeId + " — " + e.getMessage());
                log.severe("作物 '" + def.id() + "' は無効化されます（登録済み "
                        + registeredTypeIds.size() + " 件の type は解除できず残ります）。");
                return;
            }
        }

        crops.put(def.id(), def);
        cropsBySeedItem.put(def.seedItemId(), def);
        for (int stage = 0; stage < def.stageCount(); stage++) {
            stagesByTypeId.put(def.stageTypeId(stage), new StageRef(def, stage));
        }
    }

    /**
     * 自然成長の確率倍率を差し替える。
     *
     * @param modifier ブロック → 倍率（1.0 で無補正）。null で既定に戻す
     */
    public void setGrowthModifier(ToDoubleFunction<Block> modifier) {
        this.growthModifier = modifier == null ? block -> 1.0D : modifier;
    }

    private void tryNaturalGrow(Block block, CropDefinition def, int fromStage) {
        // getLightLevel() は時間帯・天候で減衰する skylight を含むため夜・雨で成長が止まる。
        // バニラ作物は getRawBrightness(pos, 0) 相当（時間非依存）で判定するので、
        // 天空光の生の値とブロック光の大きい方を使う。
        int light = Math.max(block.getLightFromSky(), block.getLightFromBlocks());
        if (light < def.minLight()) {
            return;
        }
        double chance = def.growthChance() * growthModifier.applyAsDouble(block);
        if (ThreadLocalRandom.current().nextDouble() >= chance) {
            return;
        }
        advance(block, def, fromStage);
    }

    /**
     * 成功を1回積み、growth-steps に達したら1段階成長させる（自然成長・肥料の共通経路）。
     *
     * @param block     作物ブロック
     * @param def       作物定義
     * @param fromStage 現在のステージ
     * @return 成功を受け付けた場合 true（段階が進んだかどうかは問わない）。
     *         最終段階、または成長がキャンセルされた場合は false
     */
    public boolean advance(Block block, CropDefinition def, int fromStage) {
        if (fromStage >= def.finalStage()) {
            return false;
        }
        Location key = block.getLocation();
        int count = growthProgress.getOrDefault(key, 0) + 1;
        if (count < def.growthSteps()) {
            growthProgress.put(key, count);
            return true;
        }
        return grow(block, def, fromStage);
    }

    /**
     * @param block 作物ブロック
     * @return 現ステージで積んだ成功回数（0..growth-steps-1）
     */
    public int progressOf(Block block) {
        return growthProgress.getOrDefault(block.getLocation(), 0);
    }

    /**
     * ブロックの成長途中の記録を消す。破壊時に呼ぶ（植え直しに持ち越さないため）。
     *
     * @param block 作物ブロック
     */
    public void clearProgress(Block block) {
        growthProgress.remove(block.getLocation());
    }

    /**
     * 作物を1段階成長させる。CropGrowEvent を発火し、キャンセルされなければ実際に成長させる。
     *
     * @param block     作物ブロック
     * @param def       作物定義
     * @param fromStage 現在のステージ
     * @return 成長した場合 true（キャンセル/最終段階なら false）
     */
    public boolean grow(Block block, CropDefinition def, int fromStage) {
        if (fromStage >= def.finalStage()) {
            return false;
        }
        int toStage = fromStage + 1;
        CropGrowEvent event = new CropGrowEvent(block, def, fromStage, toStage);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        BlockForgeAPI forge = BlockForgeAPI.get();
        if (forge.getBlockAt(block) == null) {
            // イベント処理中にブロックが破壊された。swapType は no-op になるので
            // 成長したと report してはいけない（肥料の空消費を防ぐ）。
            clearProgress(block);
            return false;
        }
        forge.swapType(block, def.stageTypeId(toStage));
        clearProgress(block);
        return true;
    }

    /**
     * 破壊時のデフォルトドロップを計算する。
     *
     * <p>最終ステージ（＝収穫）では produce のみを落とし、種は含めない。
     * 非最終ステージの破壊では種×1だけを返す（植え直せるようにするため）。</p>
     *
     * @param def   作物定義
     * @param stage 破壊されたステージ
     * @return ドロップ一覧
     */
    public List<ItemStack> computeBreakDrops(CropDefinition def, int stage) {
        if (stage >= def.finalStage()) {
            return def.breakDropsProduce() ? computeProduceDrops(def) : new ArrayList<>();
        }
        List<ItemStack> drops = new ArrayList<>(1);
        ItemStack seed = items.createItem(def.seedItemId(), 1);
        if (seed != null) {
            drops.add(seed);
        }
        return drops;
    }

    /**
     * 収穫物のドロップを harvest-produce の範囲で計算する。
     *
     * @param def 作物定義
     * @return ドロップ一覧（0個なら空）
     */
    public List<ItemStack> computeProduceDrops(CropDefinition def) {
        int count = def.harvestMin() >= def.harvestMax()
                ? def.harvestMin()
                : ThreadLocalRandom.current().nextInt(def.harvestMin(), def.harvestMax() + 1);
        if (count <= 0) {
            return new ArrayList<>();
        }
        ItemStack produce = items.createItem(def.produceItemId(), count);
        List<ItemStack> out = new ArrayList<>(1);
        if (produce != null) {
            out.add(produce);
        }
        return out;
    }

    /**
     * @param cropId 作物ID
     * @return 作物定義。未登録なら null
     */
    public CropDefinition getCrop(String cropId) {
        return cropId == null ? null : crops.get(cropId);
    }

    /** @return 登録済み作物一覧 */
    public Collection<CropDefinition> getCrops() {
        return List.copyOf(crops.values());
    }

    /**
     * BlockForge の type ID から作物ステージを逆引きする。
     *
     * @param typeId BlockForge type ID
     * @return ステージ参照。作物ステージでなければ null
     */
    public StageRef getStage(String typeId) {
        return typeId == null ? null : stagesByTypeId.get(typeId);
    }

    /**
     * 種アイテムIDから作物を引く。
     *
     * @param seedItemId 種アイテムID
     * @return 作物定義。該当なしなら null
     */
    public CropDefinition getCropBySeed(String seedItemId) {
        return seedItemId == null ? null : cropsBySeedItem.get(seedItemId);
    }

    /** @return 所属プラグイン */
    public Plugin plugin() {
        return plugin;
    }
}
