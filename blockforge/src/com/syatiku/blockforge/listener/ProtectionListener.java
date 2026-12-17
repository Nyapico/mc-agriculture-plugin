package com.syatiku.blockforge.listener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import io.papermc.paper.event.entity.EntityInsideBlockEvent;

import com.syatiku.blockforge.api.BlockForgeAPI;
import com.syatiku.blockforge.api.CustomBlockType;
import com.syatiku.blockforge.api.events.CustomBlockBreakEvent;
import com.syatiku.blockforge.api.events.CustomBlockInteractEvent;
import com.syatiku.blockforge.state.StateCodec;
import com.syatiku.blockforge.state.StateReconciler;
import com.syatiku.blockforge.storage.ChunkBlockStore;

/**
 * エンジンの要となる保護リスナー。tripwire のバニラ挙動（物理落下・powered変化・
 * エンティティ接触・延焼・fade/form/spread）を封じ、破壊・爆発・ピストン・液流を
 * カスタムブロックのライフサイクルへ橋渡しする。
 */
public final class ProtectionListener implements Listener {

    /** ワールド＋座標の同一性キー。破壊予約の重複排除に使う。 */
    private record BlockKey(UUID world, int x, int y, int z) {
        static BlockKey of(Block block) {
            return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    /**
     * HIGH で確定させ MONITOR で適用する破壊内容。
     *
     * @param type  破壊されたカスタムブロック種別
     * @param drops 実際にドロップするアイテム（クリエイティブなら空）
     */
    private record PendingBreak(CustomBlockType type, List<ItemStack> drops) {
    }

    private final JavaPlugin plugin;
    private final BlockForgeAPI api;
    private final ChunkBlockStore store;

    /**
     * HIGH ハンドラで確定した破壊内容を MONITOR ハンドラへ渡す受け渡し表。
     * <p>キーは {@link BlockBreakEvent} インスタンスそのもの（同一性比較）。座標キーではなく
     * イベント個体をキーにすることで、同一tick内に複数ブロックが壊れた場合や、
     * 他プラグインが同じ座標に対して入れ子でイベントを発火した場合でも混線しない。</p>
     */
    private final Map<BlockBreakEvent, PendingBreak> pendingBreaks = new IdentityHashMap<>();

    /**
     * 爆発イベントから退避したカスタムブロックを MONITOR ハンドラへ渡す受け渡し表。
     * キーは爆発イベント個体（{@link BlockExplodeEvent} / {@link EntityExplodeEvent}）。
     */
    private final Map<Event, List<Block>> pendingExplosions = new IdentityHashMap<>();

    /** 受け渡し表に現在入っているエントリのtick。tickが変われば残骸として掃除する。 */
    private int pendingTick = -1;

    /** 遅延破壊の重複予約防止。ドロップは予約時に確定するため二重予約は複製になる。 */
    private final Set<BlockKey> pendingDestroys = new HashSet<>();

    /**
     * HIGH で「エントリを捨てるべき」と判定した破壊を MONITOR ハンドラへ渡す表。
     * <p>陳腐化エントリと未登録種別の掃除に使う。HIGH の時点で {@code store.remove()} して
     * しまうと、後段 HIGHEST の保護プラグインがキャンセルしたときに
     * 「記録だけ消えてブロックは残る」状態になるため、適用を MONITOR まで遅らせる。</p>
     */
    private final Set<BlockBreakEvent> pendingEntryPurges =
            Collections.newSetFromMap(new IdentityHashMap<>());

    /** 未登録種別の警告を typeId ごとに1回だけ出すための記録。 */
    private final Set<String> warnedUnknownTypes = new HashSet<>();

    /** 記録の無いカスタム状態 tripwire を引き取った件数（ログを間引くため）。 */
    private long adoptedOrphans;

    /**
     * @param plugin BlockForge本体
     * @param api    APIシングルトン
     */
    public ProtectionListener(JavaPlugin plugin, BlockForgeAPI api) {
        this.plugin = plugin;
        this.api = api;
        this.store = api.store();
    }

    // ------------------------------------------------------------------
    // バニラ挙動の封殺
    // ------------------------------------------------------------------

    /** 支持ブロック喪失によるポップや状態再計算を防ぐ。 */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent event) {
        if (store.contains(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** エンティティ接触による powered フリップ・sculk発火などを防ぐ。 */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onEntityInside(EntityInsideBlockEvent event) {
        if (store.contains(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** 液体の流入によるブロック消失を防ぐ。 */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onFromTo(BlockFromToEvent event) {
        if (guarded(event.getToBlock())) {
            event.setCancelled(true);
        }
    }

    /** tripwire は可燃。延焼による消滅を防ぐ。 */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (guarded(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** バケツの中身をカスタムブロックの位置に置くことによる消滅を防ぐ。 */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (store.contains(event.getBlock()) || store.contains(event.getBlockClicked())) {
            event.setCancelled(true);
        }
    }

    /**
     * fade（消滅）による消失を防ぐ。
     * <p>加えて、カスタムブロックの真下の耕地が乾いて土に戻るのも防ぐ。バニラでは
     * 上に作物があれば耕地は維持されるが、tripwire は作物と認識されないため
     * ここで補う。</p>
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        Block block = event.getBlock();
        if (store.contains(block)) {
            event.setCancelled(true);
            return;
        }
        if (block.getType() == Material.FARMLAND && store.contains(block.getRelative(BlockFace.UP))) {
            event.setCancelled(true);
        }
    }

    /** form（雪・氷・コンクリート等の生成）による上書きを防ぐ。 */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        if (store.contains(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** spread（草・菌糸・炎の伝播）による上書きを防ぐ。BlockFormEvent とは別のハンドラリスト。 */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        if (store.contains(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /**
     * 登録座標へ通常ブロックが設置された場合、陳腐化したストアエントリを破棄する。
     * <p>カスタム状態の tripwire は設置で上書きできないため、ここに来る時点で
     * エントリは既に実ブロックと乖離している（エンジン外での消失など）。</p>
     *
     * <p>あわせて隣接4方向を貼り直す。tripwire の隣に tripwire が置かれると、
     * バニラの {@code updateShape} が既存ブロックの n/s/e/w と attached を
     * 書き換える。この経路は {@link BlockPhysicsEvent} を飛ばさないので
     * {@link #onPhysics(BlockPhysicsEvent)} では止められない。
     * BlockPlaceEvent の時点で実ブロックは既に世界へ置かれており、隣の書き換えも
     * 済んでいるため、ここで貼り直せば間に合う。</p>
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlock();
        if (store.contains(block) && StateCodec.indexOf(block) < 0) {
            store.remove(block);
        }
        StateReconciler.reconcileAround(store, block);
    }

    // ------------------------------------------------------------------
    // 破壊
    // ------------------------------------------------------------------

    /**
     * カスタムブロック自身の破壊、および支持ブロック破壊による連動破壊。
     * <p>この優先度では判断（{@link CustomBlockBreakEvent} 発火とキャンセル）と
     * ドロップ内容の確定のみを行い、ストア更新とドロップ生成は
     * {@link #onBlockBreakMonitor(BlockBreakEvent)} に委ねる。HIGHEST の
     * 保護プラグインがキャンセルした場合に「ブロック残存＋ドロップ発生」に
     * ならないようにするため。</p>
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!store.contains(block) && !adoptOrphan(block) && StateCodec.indexOf(block) >= 0) {
            // 記録が無く、見た目の持ち主もいないカスタム状態の tripwire。
            // 何の作物だったか分からないので何も落とさないが、バニラの糸も落とさせない。
            event.setDropItems(false);
            return;
        }
        if (store.contains(block)) {
            CustomBlockType type = store.typeAt(block);
            if (type == null) {
                String unknownId = store.typeIdAt(block);
                BlockForgeAPI.RepairAction action = api.inspectRepair(block, unknownId);
                warnUnknownOnce(unknownId, action);
                if (action == BlockForgeAPI.RepairAction.PROTECTED) {
                    // 名前空間ごと未登録＝依存プラグインが丸ごと未ロード。
                    // どの種別だったか復元できないので、データを守るため破壊させない。
                    event.setCancelled(true);
                    return;
                }
                if (action == BlockForgeAPI.RepairAction.RETARGET) {
                    // 見た目を今所有している種別へ張り替えて、通常の破壊として続行する。
                    // 張り替えは記録の整合を取るだけなので、後段でキャンセルされても
                    // 「ブロックは残ったまま記録が正しくなる」だけで害がない。
                    api.applyRepair(block, action);
                    type = store.typeAt(block);
                }
                if (type == null) {
                    // DISCARD / STALE。エントリの掃除は MONITOR まで遅らせる。
                    if (action == BlockForgeAPI.RepairAction.DISCARD
                            || block.getType() == Material.TRIPWIRE) {
                        // 実体は tripwire なので、放置するとバニラの糸がドロップする。
                        event.setDropItems(false);
                    }
                    purgeStalePending();
                    pendingEntryPurges.add(event);
                    return;
                }
            }
            if (block.getType() != Material.TRIPWIRE) {
                // 実ブロックが tripwire ですらない陳腐化エントリ。掃除してバニラ処理に委ねる。
                // （このブロックは通常ブロックなので、支持喪失判定は MONITOR 側で行う）
                purgeStalePending();
                pendingEntryPurges.add(event);
                return;
            }
            // ⚠ 見た目（ステート）が記録とずれていても、tripwire なら記録の種別として壊す。
            // 以前はずれを「陳腐化」とみなしてバニラに渡しており、作物の代わりに糸が落ちていた。
            // 記録を正とするのは StateReconciler と同じ方針。
            boolean creative = event.getPlayer().getGameMode() == GameMode.CREATIVE;
            event.setDropItems(false);
            // クリエイティブ破壊はドロップ無し（無限アイテム源の防止）
            List<ItemStack> drops = creative ? new ArrayList<>() : api.computeDrops(block, type);
            CustomBlockBreakEvent breakEvent =
                    new CustomBlockBreakEvent(event.getPlayer(), block, type, drops);
            plugin.getServer().getPluginManager().callEvent(breakEvent);
            if (breakEvent.isCancelled()) {
                event.setCancelled(true);
                return;
            }
            List<ItemStack> finalDrops = creative
                    ? List.of()
                    : new ArrayList<>(breakEvent.getDrops());
            purgeStalePending();
            pendingBreaks.put(event, new PendingBreak(type, finalDrops));
            // ストア更新・ドロップ生成・ブロック自体の破壊は MONITOR / バニラに任せる
        }
        // 支持ブロック破壊による連動破壊の判定も MONITOR まで遅らせる
        // （HIGHEST でキャンセルされた場合に上の作物だけ消えるのを防ぐ）
    }

    /**
     * HIGH で確定した破壊内容を実際に適用し、支持喪失による連動破壊を予約する。
     * <p>{@code ignoreCancelled=false} なのは、キャンセルされた場合にも受け渡し表から
     * エントリを取り除く必要があるため。キャンセル時は何も適用しない。</p>
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockBreakMonitor(BlockBreakEvent event) {
        PendingBreak pending = pendingBreaks.remove(event);
        boolean purge = pendingEntryPurges.remove(event);
        if (event.isCancelled()) {
            return;
        }
        Block block = event.getBlock();
        if (pending != null) {
            store.remove(block);
            api.spawnDrops(block, pending.drops());
            return;
        }
        if (purge) {
            store.remove(block);
        }
        scheduleSupportLoss(block);
    }

    /**
     * 破壊で崩れた隣接4方向のステートを貼り直す。
     *
     * <p>設置時（{@link #onBlockPlace(BlockPlaceEvent)}）と同じ問題が破壊でも起きる。
     * ただし破壊は<b>イベントの後</b>に実ブロックが消え、そこで隣の
     * {@code updateShape} が走るため、このハンドラ内で貼り直しても上書きされる。
     * 1tick後に回す。</p>
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreakReconcile(BlockBreakEvent event) {
        Block block = event.getBlock();
        plugin.getServer().getScheduler().runTask(plugin,
                () -> StateReconciler.reconcileAround(store, block));
    }

    /**
     * 受け渡し表へ登録する直前に呼び、過去tickの残骸を掃除する。
     * <p>HIGH → MONITOR は同一イベント配送内（同一tick）で連続して走るため、tickを跨いで
     * 残っているエントリは MONITOR に到達しなかった異常系（他プラグインによる不正な発火など）
     * である。取り違えを防ぐため破棄する。</p>
     */
    private void purgeStalePending() {
        int now = plugin.getServer().getCurrentTick();
        if (now == pendingTick) {
            return;
        }
        pendingBreaks.clear();
        pendingExplosions.clear();
        pendingEntryPurges.clear();
        pendingTick = now;
    }

    /**
     * エンティティによるブロック変化（羊の草食み・村人の農耕・エンダーマン等）。
     * カスタムブロック自身への変化はここで止める。
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (store.contains(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** 支持ブロックが実際に変化したことを確認してから、上のカスタムブロックを破壊予約する。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityChangeBlockMonitor(EntityChangeBlockEvent event) {
        if (!store.contains(event.getBlock())) {
            scheduleSupportLoss(event.getBlock());
        }
    }

    /** ブロック起因の爆発（巻き込まれるカスタムブロックをリストから退避）。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        extractCustomBlocks(event, event.blockList());
    }

    /** ブロック起因の爆発の確定処理。 */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockExplodeMonitor(BlockExplodeEvent event) {
        commitExplosion(event, event.blockList());
    }

    /** エンティティ起因の爆発（巻き込まれるカスタムブロックをリストから退避）。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        extractCustomBlocks(event, event.blockList());
    }

    /** エンティティ起因の爆発の確定処理。 */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityExplodeMonitor(EntityExplodeEvent event) {
        commitExplosion(event, event.blockList());
    }

    /**
     * 爆発のブロックリストからカスタムブロックを取り除き、エンジン側で破壊するために記録する。
     * <p>バニラに壊させないためリスト操作はこの時点（HIGH）で行うが、実際の破壊予約は
     * MONITOR（キャンセルされなかったことの確認後）まで遅らせる。</p>
     *
     * @param event     元イベント（受け渡しキー）
     * @param blockList 爆発対象リスト（可変）
     */
    private void extractCustomBlocks(Event event, List<Block> blockList) {
        List<Block> extracted = new ArrayList<>();
        for (Iterator<Block> iterator = blockList.iterator(); iterator.hasNext();) {
            Block block = iterator.next();
            if (guarded(block)) {
                iterator.remove();
                if (store.contains(block)) {
                    extracted.add(block);
                }
                // 記録も持ち主も無いカスタム状態 tripwire は、爆発から外すだけ（糸を落とさせない）
            }
        }
        if (!extracted.isEmpty()) {
            purgeStalePending();
            pendingExplosions.put(event, extracted);
        }
    }

    /**
     * 爆発が成立した場合に、退避したカスタムブロックと巻き込まれる支持ブロックの上の
     * カスタムブロックを破壊予約する。
     *
     * @param event     元イベント（受け渡しキー）
     * @param blockList 最終的な爆発対象リスト
     */
    private void commitExplosion(Event event, List<Block> blockList) {
        List<Block> extracted = pendingExplosions.remove(event);
        if (event instanceof Cancellable cancellable && cancellable.isCancelled()) {
            return;
        }
        Set<Block> destroy = new LinkedHashSet<>();
        if (extracted != null) {
            destroy.addAll(extracted);
        }
        for (Block block : blockList) {
            Block above = block.getRelative(BlockFace.UP);
            if (store.contains(above)) {
                destroy.add(above);
            }
        }
        for (Block block : destroy) {
            scheduleDestroy(block);
        }
    }

    // ------------------------------------------------------------------
    // ピストン
    // ------------------------------------------------------------------

    /** 移動対象または押し込み先にカスタムブロックがあれば動作を止める。 */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        BlockFace direction = event.getDirection();
        for (Block block : event.getBlocks()) {
            if (guarded(block) || guarded(block.getRelative(direction))) {
                event.setCancelled(true);
                return;
            }
        }
        if (guarded(event.getBlock().getRelative(direction))) {
            event.setCancelled(true);
        }
    }

    /** 引き寄せ対象にカスタムブロックがあれば動作を止める。 */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        BlockFace direction = event.getDirection();
        for (Block block : event.getBlocks()) {
            if (guarded(block) || guarded(block.getRelative(direction))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    // ------------------------------------------------------------------
    // 右クリック
    // ------------------------------------------------------------------

    /**
     * カスタムブロックの右クリックを {@link CustomBlockInteractEvent} に変換する。
     * <p>{@code PlayerInteractEvent} は「手持ちアイテムの使用のみ拒否」でも
     * {@code isCancelled()} が true になるため {@code ignoreCancelled} は使わず、
     * ブロック側の使用が明示的に DENY されている場合だけ無視する。</p>
     */
    @EventHandler(priority = EventPriority.NORMAL)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND) {
            // 両手分発火するのでmainハンドのみ処理する
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        adoptOrphan(block);
        CustomBlockType type = store.typeAt(block);
        if (type == null) {
            return;
        }
        ItemStack itemInHand = event.getPlayer().getInventory().getItemInMainHand();
        CustomBlockInteractEvent interactEvent = new CustomBlockInteractEvent(
                event.getPlayer(), block, type, EquipmentSlot.HAND, itemInHand);
        plugin.getServer().getPluginManager().callEvent(interactEvent);
        if (interactEvent.isCancelled()) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------
    // 内部処理
    // ------------------------------------------------------------------

    /** support の直上にカスタムブロックがあれば1tick後に破壊予約する。 */
    private void scheduleSupportLoss(Block support) {
        Block above = support.getRelative(BlockFace.UP);
        if (store.contains(above)) {
            scheduleDestroy(above);
        }
    }

    /**
     * 1tick後にイベント付き破壊を行う。
     * <p>種別とドロップ内容は「今」（同期）確定させ、遅延タスクへ引き渡す。1tick後に
     * ブロックが自力でpopしていたり爆発で消えていてもドロップが失われないようにするため。</p>
     *
     * @param block 対象ブロック
     */
    private void scheduleDestroy(Block block) {
        CustomBlockType type = store.typeAt(block);
        if (type == null) {
            // 種別未登録（不明）。ドロップを決められないのでエントリごと保持して手を出さない。
            return;
        }
        if (block.getType() != Material.TRIPWIRE) {
            // 実ブロックが tripwire ですらない陳腐化エントリ。掃除のみ。
            // （見た目のずれだけなら記録の種別として壊す。onBlockBreak と同じ方針）
            store.remove(block);
            return;
        }
        BlockKey key = BlockKey.of(block);
        if (!pendingDestroys.add(key)) {
            // 同一ブロックへの二重予約（爆発＋支持喪失など）。ドロップ複製を防ぐ。
            return;
        }
        List<ItemStack> drops = new ArrayList<>(api.computeDrops(block, type));
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            pendingDestroys.remove(key);
            destroy(null, block, type, drops);
        });
    }

    /**
     * {@link CustomBlockBreakEvent} を発火してカスタムブロックを破壊する。
     * <p>予約時点で確定した種別・ドロップを使うため、実ブロックが既に消えていても
     * イベント発火とドロップは行う。</p>
     *
     * @param player 原因プレイヤー（自然要因なら null）
     * @param block  対象ブロック
     * @param type   予約時点の種別（非null）
     * @param drops  予約時点で確定したドロップ（可変）
     */
    private void destroy(Player player, Block block, CustomBlockType type, List<ItemStack> drops) {
        if (!store.contains(block)) {
            // 予約中に他経路（プレイヤー破壊など）で処理済み
            return;
        }
        CustomBlockBreakEvent breakEvent = new CustomBlockBreakEvent(player, block, type, drops);
        plugin.getServer().getPluginManager().callEvent(breakEvent);
        if (breakEvent.isCancelled()) {
            return;
        }
        store.remove(block);
        if (block.getType() == Material.TRIPWIRE) {
            // 見た目がずれていても消す。残すとただの tripwire になり、後で壊すと糸が落ちる
            block.setType(Material.AIR, false);
        }
        api.spawnDrops(block, breakEvent.getDrops());
    }

    /**
     * 記録が無いのに見た目がカスタム状態（attached=true かつ disarmed=true）の tripwire を、
     * 見た目のステートインデックスを今所有している種別として登録し直す。
     *
     * <p><b>記録だけが失われた作物を救うため。</b>チャンクの記録が NBT の文字列上限を超えて
     * 空で保存された（{@link ChunkBlockStore#MAX_PART_BYTES} 参照）・旧版が読み込み時に捨てた、
     * などで記録が消えると、実ブロックは作物の見た目のまま「ただの tripwire」になる。
     * そのままだと育たず、壊すとバニラの糸を落とす。</p>
     *
     * <p>カスタム状態の組み合わせ（attached と disarmed が同時に true）はバニラでは残らない
     * （disarmed はハサミで切った瞬間だけ立ち、そのまま消える）ので、プレイヤーが置いた
     * 普通の糸を取り違えることはない。見た目を正とするのは
     * {@link BlockForgeAPI.RepairAction#RETARGET} と同じ考え方。</p>
     *
     * @param block 対象ブロック（非null）
     * @return 今回登録したら true（元から記録がある・カスタム状態でない・持ち主がいないなら false）
     */
    private boolean adoptOrphan(Block block) {
        if (store.contains(block)) {
            return false;
        }
        int index = StateCodec.indexOf(block);
        if (index < 0) {
            return false;
        }
        CustomBlockType owner = api.typeAtIndex(index);
        if (owner == null) {
            return false;
        }
        store.put(block, owner.id());
        adoptedOrphans++;
        if (adoptedOrphans == 1 || adoptedOrphans % 1000 == 0) {
            plugin.getLogger().warning("記録の無い作物ブロックを見た目の種別で引き取りました（累計 "
                    + adoptedOrphans + " 件、例: " + owner.id() + " @ " + block.getWorld().getName()
                    + " " + block.getX() + "," + block.getY() + "," + block.getZ() + "）。");
        }
        return true;
    }

    /**
     * 保護対象か。記録があるもの・今引き取れたもの・持ち主のいないカスタム状態 tripwire のいずれか。
     *
     * @param block 対象ブロック（非null）
     * @return 保護すべきなら true
     */
    private boolean guarded(Block block) {
        return store.contains(block) || adoptOrphan(block) || StateCodec.indexOf(block) >= 0;
    }

    /**
     * 未登録 typeId を踏んだことを typeId ごとに1回だけ警告する。
     * <p>設定から種別を消したのなら想定どおりだが、crops.yml の書き損じや
     * リロード失敗で「一部の種別だけ登録されなかった」場合も同じ判定に落ちる。
     * 後者は掃除されると畑が消えるので、ログで気づけるようにしておく。</p>
     */
    private void warnUnknownOnce(String typeId, BlockForgeAPI.RepairAction action) {
        if (typeId == null || !warnedUnknownTypes.add(typeId)) {
            return;
        }
        plugin.getLogger().warning("未登録の種別 \"" + typeId + "\" のブロックが壊されました（判定: "
                + action + "）。設定から意図的に消した種別ならこれで正常です。"
                + "身に覚えがない場合は設定ファイルと起動ログを確認してください。");
    }

    /** プラグイン無効化時に受け渡し表を解放する。 */
    public void shutdown() {
        pendingBreaks.clear();
        pendingDestroys.clear();
        pendingEntryPurges.clear();
        warnedUnknownTypes.clear();
    }
}
