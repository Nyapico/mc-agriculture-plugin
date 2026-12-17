package com.syatiku.blockforge.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import com.syatiku.blockforge.state.StateCodec;
import com.syatiku.blockforge.storage.ChunkBlockStore;

/**
 * BlockForge の公開API。{@link #get()} でシングルトンを取得する。
 * <p>ここで提供されるブロック操作メソッドはいずれも BlockForge のイベントを発火しない。
 * イベントを伴う破壊はプレイヤー操作・環境要因の検出時にエンジン側が行う。</p>
 */
public final class BlockForgeAPI {

    private static BlockForgeAPI instance;

    private final JavaPlugin plugin;
    private final ChunkBlockStore store;

    /** id → 種別。 */
    private final Map<String, CustomBlockType> types = new LinkedHashMap<>();
    /** stateIndex → id（重複検出用）。 */
    private final Map<Integer, String> stateIndexOwners = new HashMap<>();

    private BlockForgeAPI(JavaPlugin plugin) {
        this.plugin = plugin;
        this.store = new ChunkBlockStore(plugin, this);
    }

    /**
     * シングルトンを生成する。BlockForge の onEnable からのみ呼ばれる内部メソッド。
     *
     * @param plugin BlockForge本体
     * @return 生成されたインスタンス
     */
    public static BlockForgeAPI initialize(JavaPlugin plugin) {
        instance = new BlockForgeAPI(plugin);
        return instance;
    }

    /** シングルトンを破棄する。BlockForge の onDisable からのみ呼ばれる内部メソッド。 */
    public static void shutdown() {
        instance = null;
    }

    /**
     * @return APIシングルトン
     * @throws IllegalStateException BlockForge が有効化されていない場合
     */
    public static BlockForgeAPI get() {
        if (instance == null) {
            throw new IllegalStateException("BlockForge is not enabled yet");
        }
        return instance;
    }

    /** @return 内部ストア（エンジン内部用） */
    public ChunkBlockStore store() {
        return store;
    }

    /** @return BlockForge本体 */
    public JavaPlugin plugin() {
        return plugin;
    }

    // ------------------------------------------------------------------
    // 種別登録
    // ------------------------------------------------------------------

    /**
     * カスタムブロック種別を登録する。同一idの再登録は上書きする。
     * <p>同一idの再登録では、衝突判定の前に旧種別が押さえていた stateIndex を解放する。
     * これにより「自分が使っていた index を、誰も使っていない別の index に移す」という
     * リロード時の変更が通る。</p>
     * <p>ただし2つの id が互いの index を交換する（A:5→7 かつ B:7→5）ケースは、
     * どちらを先に登録しても相手側の旧claimと衝突するため依然として失敗する。
     * その場合はサーバー再起動が必要。</p>
     *
     * @param type 登録する種別（非null）
     * @throws IllegalArgumentException stateIndex が他のidと重複する場合
     */
    public void register(CustomBlockType type) {
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        CustomBlockType previous = types.get(type.id());
        if (previous != null) {
            stateIndexOwners.remove(previous.stateIndex(), previous.id());
        }
        String owner = stateIndexOwners.get(type.stateIndex());
        if (owner != null && !owner.equals(type.id())) {
            // 解放した旧indexを元に戻してから失敗させる（レジストリを壊さない）
            if (previous != null) {
                stateIndexOwners.putIfAbsent(previous.stateIndex(), previous.id());
            }
            throw new IllegalArgumentException("stateIndex " + type.stateIndex()
                    + " is already used by \"" + owner + "\" (requested by \"" + type.id() + "\")");
        }
        types.put(type.id(), type);
        stateIndexOwners.put(type.stateIndex(), type.id());
    }

    /**
     * @param id 名前空間付きID（null可）
     * @return 登録済み種別。未登録なら null
     */
    public CustomBlockType getType(String id) {
        return id == null ? null : types.get(id);
    }

    /** @return 登録済み種別の不変ビュー */
    public Collection<CustomBlockType> getTypes() {
        return Collections.unmodifiableCollection(types.values());
    }

    /**
     * 当該ステートインデックスを現在所有している種別を返す。
     *
     * @param stateIndex ステートインデックス（0..31）
     * @return 所有している種別。誰も使っていなければ null
     */
    public CustomBlockType typeAtIndex(int stateIndex) {
        String id = stateIndexOwners.get(stateIndex);
        return id == null ? null : types.get(id);
    }

    /**
     * typeId の名前空間に、登録済みの種別が1つでも存在するか。
     * <p>「種別が引けない」原因を <b>依存プラグインが丸ごと未ロード</b> と
     * <b>その種別だけが設定から消えた</b> に切り分けるために使う。前者ではデータを
     * 守るため一切手を出さない。</p>
     *
     * @param typeId 名前空間付きID（null可）
     * @return 同じ名前空間の種別が1つでも登録されていれば true
     */
    public boolean isNamespaceActive(String typeId) {
        if (typeId == null) {
            return false;
        }
        int colon = typeId.indexOf(':');
        if (colon <= 0) {
            return false;
        }
        String prefix = typeId.substring(0, colon + 1);
        for (String id : types.keySet()) {
            if (id.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 未登録エントリの修復
    // ------------------------------------------------------------------

    /** 未登録 typeId のエントリをどう扱うかの判定結果。 */
    public enum RepairAction {
        /** 種別が引けているので修復対象ではない。 */
        NONE,
        /** 名前空間ごと未登録＝依存プラグイン未ロード。触ってはいけない。 */
        PROTECTED,
        /** 実ブロックの見た目を今所有している種別へ張り替える。 */
        RETARGET,
        /** 見た目の所有者がいない。エントリと実ブロックを捨てる。 */
        DISCARD,
        /** 実ブロックがカスタム状態ですらない。エントリだけ捨てる。 */
        STALE
    }

    /**
     * 未登録 typeId のエントリをどう修復すべきか判定する。世界には触らない。
     *
     * <p>判定は <b>ステートインデックス＝プレイヤーが実際に見ている姿</b> を正とする。
     * 設定でステージ数を変えたときのように「IDは消えたが、そのインデックスの持ち主が
     * 別種別に替わって残っている」場合、そのブロックは画面上すでにその別種別に
     * 見えている。見えているとおりの種別へ張り替えるのが最も驚きが少なく、
     * プレイヤーの畑を消さずに済む。</p>
     *
     * @param block  対象ブロック（非null）
     * @param typeId ストアに記録されている typeId（null可）
     * @return 判定結果
     */
    public RepairAction inspectRepair(Block block, String typeId) {
        if (typeId == null || getType(typeId) != null) {
            return RepairAction.NONE;
        }
        if (!isNamespaceActive(typeId)) {
            return RepairAction.PROTECTED;
        }
        int index = StateCodec.indexOf(block);
        if (index < 0) {
            return RepairAction.STALE;
        }
        return typeAtIndex(index) == null ? RepairAction.DISCARD : RepairAction.RETARGET;
    }

    /**
     * {@link #inspectRepair} の判定を実際に適用する。
     * <p>{@link RepairAction#DISCARD} では実ブロックもAIRにする。破壊イベント経由で
     * 呼ぶ場合はバニラが先にブロックを消しているので、AIR化は空振りする。</p>
     *
     * @param block  対象ブロック（非null）
     * @param action {@link #inspectRepair} の戻り値（非null）
     */
    public void applyRepair(Block block, RepairAction action) {
        switch (action) {
            case RETARGET -> {
                CustomBlockType owner = typeAtIndex(StateCodec.indexOf(block));
                if (owner != null) {
                    store.put(block, owner.id());
                }
            }
            case DISCARD -> {
                store.remove(block);
                if (StateCodec.indexOf(block) >= 0) {
                    block.setType(Material.AIR, false);
                }
            }
            case STALE -> store.remove(block);
            default -> {
                // NONE / PROTECTED は何もしない
            }
        }
    }

    // ------------------------------------------------------------------
    // ブロック操作
    // ------------------------------------------------------------------

    /**
     * カスタムブロックを設置する（tripwire状態の書き込み＋ストア登録）。イベントは発火しない。
     *
     * @param block  設置先ブロック（非null）
     * @param typeId 種別ID（非null、登録済みであること）
     * @throws IllegalArgumentException 未登録の typeId の場合
     */
    public void placeBlock(Block block, String typeId) {
        CustomBlockType type = requireType(typeId);
        StateCodec.apply(block, type.stateIndex());
        store.put(block, type.id());
        reassertNextTick(block, type.stateIndex());
    }

    /**
     * 次の tick にステートを貼り直す。
     *
     * <p><b>置いた直後にバニラの tripwire が {@code attached} / {@code disarmed} を
     * 書き換えてしまうことがある。</b>隣にすでに tripwire（＝別のカスタムブロック）が
     * あるときに起きて、どの part にも当たらない状態へ落ちる＝**完全に不可視**になる。
     * 2026-09-27 に開発サーバーで再現を確認した（隣に植えた2本目が消える）。
     *
     * <p>バニラの更新はこの tick のうちに終わるので、次の tick に同じ値をもう一度書けば戻る。
     * {@link StateCodec#apply} は物理更新を伝播させないので、これが連鎖することはない。
     */
    private void reassertNextTick(Block block, int stateIndex) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!store.contains(block)) {
                return;   // すでに壊されている
            }
            if (StateCodec.indexOf(block) == stateIndex) {
                return;   // ずれていない
            }
            StateCodec.apply(block, stateIndex);
        });
    }

    /**
     * カスタムブロックを除去する。ストアから解除し、ブロックをAIRにする。イベントは発火しない。
     *
     * @param block 対象ブロック（非null）
     * @param drop  true なら種別の dropSupplier に従いアイテムをドロップする
     */
    public void removeBlock(Block block, boolean drop) {
        CustomBlockType type = store.typeAt(block);
        List<ItemStack> drops = drop ? computeDrops(block, type) : List.of();
        store.remove(block);
        block.setType(Material.AIR, false);
        spawnDrops(block, drops);
    }

    /**
     * 種別を差し替える（状態とストアを同時更新）。成長処理用。イベントは発火しない。
     * <p>対象がカスタムブロックとして生存していない場合は何もしない。走査中のスナップショットや
     * 収穫処理の途中でブロックが破壊された場合に、空気からブロックを復活させて
     * ゴースト作物を生むのを防ぐためのガード。</p>
     *
     * @param block     対象ブロック（非null）
     * @param newTypeId 新しい種別ID（非null、登録済みであること）
     * @throws IllegalArgumentException 未登録の typeId の場合
     */
    public void swapType(Block block, String newTypeId) {
        CustomBlockType type = requireType(newTypeId);
        if (!store.contains(block) || StateCodec.indexOf(block) < 0) {
            return;
        }
        StateCodec.apply(block, type.stateIndex());
        store.put(block, type.id());
        reassertNextTick(block, type.stateIndex());
    }

    /**
     * @param block 対象ブロック（null可）
     * @return カスタムブロック実体。未登録、または種別が未登録の場合 null
     */
    public CustomBlockInstance getBlockAt(Block block) {
        CustomBlockType type = store.typeAt(block);
        return type == null ? null : new CustomBlockInstance(block, type);
    }

    // ------------------------------------------------------------------
    // 内部ユーティリティ
    // ------------------------------------------------------------------

    private CustomBlockType requireType(String typeId) {
        CustomBlockType type = getType(typeId);
        if (type == null) {
            throw new IllegalArgumentException("unknown custom block type: " + typeId);
        }
        return type;
    }

    /**
     * 種別のドロップ計算を実行する。
     *
     * @param block 対象ブロック（非null）
     * @param type  種別（null可）
     * @return 可変リスト（非null）。dropSupplier が無い、または null を返した場合は空
     */
    public List<ItemStack> computeDrops(Block block, CustomBlockType type) {
        if (type == null) {
            return new ArrayList<>();
        }
        Function<CustomBlockInstance, List<ItemStack>> supplier = type.dropSupplier();
        if (supplier == null) {
            return new ArrayList<>();
        }
        List<ItemStack> result;
        try {
            result = supplier.apply(new CustomBlockInstance(block, type));
        } catch (Throwable throwable) {
            plugin.getLogger().warning("dropSupplier of " + type.id() + " threw: " + throwable);
            return new ArrayList<>();
        }
        if (result == null) {
            return new ArrayList<>();
        }
        List<ItemStack> copy = new ArrayList<>(result.size());
        for (ItemStack stack : result) {
            if (stack != null && !stack.getType().isAir() && stack.getAmount() > 0) {
                copy.add(stack);
            }
        }
        return copy;
    }

    /**
     * ブロック位置にアイテムをドロップする。
     *
     * @param block 対象ブロック（非null）
     * @param drops ドロップするアイテム（null可）
     */
    public void spawnDrops(Block block, List<ItemStack> drops) {
        if (drops == null || drops.isEmpty()) {
            return;
        }
        Location location = block.getLocation().add(0.5D, 0.25D, 0.5D);
        for (ItemStack stack : drops) {
            if (stack != null && !stack.getType().isAir() && stack.getAmount() > 0) {
                block.getWorld().dropItemNaturally(location, stack);
            }
        }
    }
}
