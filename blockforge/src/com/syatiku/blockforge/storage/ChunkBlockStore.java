package com.syatiku.blockforge.storage;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import com.syatiku.blockforge.api.BlockForgeAPI;
import com.syatiku.blockforge.api.CustomBlockType;
import com.syatiku.blockforge.state.StateCodec;

/**
 * カスタムブロックの位置→typeId 対応をチャンクPDCに永続化するストア。
 * <p>PDCキーは {@code blockforge:blocks}（STRING）。フォーマットは
 * {@code relX,y,relZ|typeId} を {@code ;} で連結したもの（relX/relZは0-15、yは絶対座標）。</p>
 * <p><b>1本の文字列は {@link #MAX_PART_BYTES} までに切り、残りは {@code blockforge:blocks_2},
 * {@code blockforge:blocks_3} … に分けて書く。</b>NBT の文字列は UTF-8 で 65535 バイトが上限で、
 * 超えるとサーバーは例外をログに出したうえで<b>空文字列として保存する</b>
 * （{@code NbtIo$StringFallbackDataOutput}）。次にそのチャンクを読むと記録が丸ごと消え、
 * 作物はただの tripwire になって壊すと糸を落とす。2026-10-03〜04 に本番 Main の
 * 多段農場（1チャンク約2,500株・約88KB）で実際に起きた。1本目のキー名は旧版と同じなので、
 * 旧版へ戻しても1本目の分は読める。</p>
 * <p>書き込みはwrite-through（変更の都度PDCを更新）。ロード済みチャンクのマップは
 * メモリにも保持し、参照はメモリのみで行う。</p>
 * <p>未登録typeId（依存プラグイン未ロード等）のエントリは破棄せず「不明」として保持し、
 * 当該ブロックへの干渉のみ防ぐ。</p>
 */
public final class ChunkBlockStore implements Listener {

    private static final String ENTRY_SEPARATOR = ";";

    /**
     * PDC の文字列1本あたりの上限（UTF-8 バイト数）。NBT の上限 65535 に対して十分な余裕を取る。
     */
    static final int MAX_PART_BYTES = 30000;

    /** 2本目以降のキー名の接頭辞（{@code blocks_2}, {@code blocks_3}, …）。 */
    private static final String PART_KEY_PREFIX = "blocks_";

    private final JavaPlugin plugin;
    private final BlockForgeAPI api;
    private final NamespacedKey dataKey;

    /** world UUID → chunkKey → (chunk内ローカルキー → typeId)。 */
    private final Map<UUID, Map<Long, Map<Long, String>>> loaded = new HashMap<>();

    /**
     * @param plugin BlockForge本体
     * @param api    typeId 解決に使うAPI
     */
    public ChunkBlockStore(JavaPlugin plugin, BlockForgeAPI api) {
        this.plugin = plugin;
        this.api = api;
        this.dataKey = new NamespacedKey(plugin, "blocks");
    }

    // ------------------------------------------------------------------
    // キー計算
    // ------------------------------------------------------------------

    /** チャンク内ローカルキー（relX 0-15 / relZ 0-15 / y 絶対値）。 */
    private static long localKey(int x, int y, int z) {
        return (x & 15L) | ((z & 15L) << 4) | (((long) (y + 4096) & 0xFFFFFFL) << 8);
    }

    private static int localX(long key) {
        return (int) (key & 15L);
    }

    private static int localZ(long key) {
        return (int) ((key >>> 4) & 15L);
    }

    private static int worldY(long key) {
        return (int) ((key >>> 8) & 0xFFFFFFL) - 4096;
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return (chunkX & 0xFFFFFFFFL) | ((long) chunkZ << 32);
    }

    private static int chunkKeyX(long key) {
        return (int) key;
    }

    private static int chunkKeyZ(long key) {
        return (int) (key >> 32);
    }

    // ------------------------------------------------------------------
    // 参照
    // ------------------------------------------------------------------

    /** メモリ上のチャンクマップを取得する（生成しない）。 */
    private Map<Long, String> peek(World world, int chunkX, int chunkZ) {
        if (world == null) {
            return null;
        }
        Map<Long, Map<Long, String>> chunks = loaded.get(world.getUID());
        if (chunks == null) {
            return null;
        }
        return chunks.get(chunkKey(chunkX, chunkZ));
    }

    private Map<Long, String> peek(Block block) {
        if (block == null) {
            return null;
        }
        return peek(block.getWorld(), block.getX() >> 4, block.getZ() >> 4);
    }

    /**
     * 当該ブロックがカスタムブロックとして登録されているか。
     * <p>typeId が未登録（不明）のエントリでも true を返す。保護判定に用いる。</p>
     *
     * @param block 対象ブロック（null可）
     * @return 登録済みなら true
     */
    public boolean contains(Block block) {
        Map<Long, String> map = peek(block);
        return map != null && map.containsKey(localKey(block.getX(), block.getY(), block.getZ()));
    }

    /**
     * 当該ブロックに記録されている typeId を返す。
     *
     * @param block 対象ブロック（null可）
     * @return typeId、未登録なら null
     */
    public String typeIdAt(Block block) {
        Map<Long, String> map = peek(block);
        if (map == null) {
            return null;
        }
        return map.get(localKey(block.getX(), block.getY(), block.getZ()));
    }

    /**
     * 当該ブロックのカスタムブロック種別を返す。
     *
     * @param block 対象ブロック（null可）
     * @return 種別。未登録、または typeId が未登録種別（不明）なら null
     */
    public CustomBlockType typeAt(Block block) {
        String typeId = typeIdAt(block);
        return typeId == null ? null : api.getType(typeId);
    }

    // ------------------------------------------------------------------
    // 更新（write-through）
    // ------------------------------------------------------------------

    /**
     * エントリを登録・上書きする（PDCも即時更新）。
     *
     * @param block  対象ブロック（非null）
     * @param typeId 登録する typeId（非null）
     */
    public void put(Block block, String typeId) {
        Chunk chunk = block.getChunk();
        Map<Long, String> map = ensure(chunk);
        map.put(localKey(block.getX(), block.getY(), block.getZ()), typeId);
        save(chunk, map);
    }

    /**
     * エントリを削除する（PDCも即時更新）。
     *
     * @param block 対象ブロック（非null）
     * @return 実際に削除されたら true
     */
    public boolean remove(Block block) {
        Chunk chunk = block.getChunk();
        Map<Long, String> map = ensure(chunk);
        if (map.remove(localKey(block.getX(), block.getY(), block.getZ())) == null) {
            return false;
        }
        save(chunk, map);
        return true;
    }

    // ------------------------------------------------------------------
    // ロード／アンロード
    // ------------------------------------------------------------------

    /** ChunkLoadEvent: PDC読込→メモリ展開＋整合性検証。 */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        ensure(event.getChunk());
    }

    /** ChunkUnloadEvent: メモリ解放（PDCは常に最新なので書き込み不要）。 */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        Map<Long, Map<Long, String>> chunks = loaded.get(chunk.getWorld().getUID());
        if (chunks == null) {
            return;
        }
        chunks.remove(chunkKey(chunk.getX(), chunk.getZ()));
        if (chunks.isEmpty()) {
            loaded.remove(chunk.getWorld().getUID());
        }
    }

    /**
     * チャンクのマップをメモリに確保する。未展開ならPDCから読み込んで検証する。
     *
     * @param chunk 対象チャンク（非null）
     * @return チャンクマップ（非null、可変）
     */
    public Map<Long, String> ensure(Chunk chunk) {
        Map<Long, Map<Long, String>> chunks =
                loaded.computeIfAbsent(chunk.getWorld().getUID(), uid -> new HashMap<>());
        long ck = chunkKey(chunk.getX(), chunk.getZ());
        Map<Long, String> existing = chunks.get(ck);
        if (existing != null) {
            return existing;
        }
        Map<Long, String> map = read(chunk);
        chunks.put(ck, map);
        return map;
    }

    /** PDCを読み込み、実ブロックとの整合性を検証したマップを返す。不整合があればPDCを書き戻す。 */
    private Map<Long, String> read(Chunk chunk) {
        Map<Long, String> map = new LinkedHashMap<>();
        PersistentDataContainer container = chunk.getPersistentDataContainer();
        List<String> stored = readParts(container);
        if (stored.isEmpty()) {
            return map;
        }
        boolean dirty = false;
        List<String> tokens = new ArrayList<>();
        for (String part : stored) {
            for (String token : part.split(ENTRY_SEPARATOR)) {
                tokens.add(token);
            }
        }
        for (String token : tokens) {
            if (token.isEmpty()) {
                dirty = true;
                continue;
            }
            int pipe = token.indexOf('|');
            if (pipe <= 0 || pipe == token.length() - 1) {
                dirty = true;
                continue;
            }
            String coords = token.substring(0, pipe);
            String typeId = token.substring(pipe + 1);
            String[] parts = coords.split(",");
            if (parts.length != 3) {
                dirty = true;
                continue;
            }
            int relX;
            int y;
            int relZ;
            try {
                relX = Integer.parseInt(parts[0].trim());
                y = Integer.parseInt(parts[1].trim());
                relZ = Integer.parseInt(parts[2].trim());
            } catch (NumberFormatException ex) {
                dirty = true;
                continue;
            }
            if (relX < 0 || relX > 15 || relZ < 0 || relZ > 15) {
                dirty = true;
                continue;
            }
            Block block = chunk.getBlock(relX, y, relZ);
            int index = StateCodec.indexOf(block);
            CustomBlockType type = api.getType(typeId);
            if (type != null && block.getType() == Material.TRIPWIRE) {
                // 記録された種別が登録済みで、実ブロックも tripwire ＝ 自分が置いたもの。
                // 見た目（ステート）だけがずれているなら記録を正として貼り直す。
                // ⚠ 以前はここで記録を捨てていた。捨てると実ブロックはただの tripwire として
                // 残り、壊すとバニラの糸を落とす（作物は出ない・二度と育たない）。
                if (index != type.stateIndex()) {
                    StateCodec.apply(block, type.stateIndex());
                }
            } else if (index < 0) {
                // 実ブロックがカスタム状態のtripwireでない → 陳腐化エントリなので破棄
                dirty = true;
                continue;
            }
            if (map.put(localKey(block.getX(), y, block.getZ()), typeId) != null) {
                dirty = true;
            }
        }
        if (dirty) {
            save(chunk, map);
        }
        return map;
    }

    /** メモリマップをPDCへ書き出す。{@link #MAX_PART_BYTES} ごとに別キーへ分ける。 */
    private void save(Chunk chunk, Map<Long, String> map) {
        PersistentDataContainer container = chunk.getPersistentDataContainer();
        List<String> parts = new ArrayList<>();
        StringBuilder builder = new StringBuilder();
        int builderBytes = 0;
        for (Map.Entry<Long, String> entry : map.entrySet()) {
            long key = entry.getKey();
            String token = localX(key) + "," + worldY(key) + "," + localZ(key) + "|" + entry.getValue();
            int tokenBytes = token.getBytes(StandardCharsets.UTF_8).length;
            if (builderBytes > 0 && builderBytes + 1 + tokenBytes > MAX_PART_BYTES) {
                parts.add(builder.toString());
                builder.setLength(0);
                builderBytes = 0;
            }
            if (builderBytes > 0) {
                builder.append(ENTRY_SEPARATOR);
                builderBytes++;
            }
            builder.append(token);
            builderBytes += tokenBytes;
        }
        if (builderBytes > 0) {
            parts.add(builder.toString());
        }
        writeParts(container, parts);
    }

    /** n 本目（0始まり）のキー。0本目は旧版と同じ {@code blockforge:blocks}。 */
    private NamespacedKey partKey(int part) {
        return part == 0 ? dataKey : new NamespacedKey(plugin, PART_KEY_PREFIX + (part + 1));
    }

    /** 0本目から順に、欠けるところまで読む。 */
    private List<String> readParts(PersistentDataContainer container) {
        List<String> parts = new ArrayList<>();
        for (int part = 0; ; part++) {
            String raw = container.get(partKey(part), PersistentDataType.STRING);
            if (raw == null || raw.isEmpty()) {
                break;
            }
            parts.add(raw);
        }
        return parts;
    }

    /** parts を書き、余った古いキー（前回より本数が減った分）を消す。 */
    private void writeParts(PersistentDataContainer container, List<String> parts) {
        for (int part = 0; part < parts.size(); part++) {
            container.set(partKey(part), PersistentDataType.STRING, parts.get(part));
        }
        for (int part = parts.size(); container.has(partKey(part), PersistentDataType.STRING); part++) {
            container.remove(partKey(part));
        }
    }

    /** サーバー起動時など、既にロード済みのチャンクを取り込む。 */
    public void loadExistingChunks() {
        for (World world : plugin.getServer().getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                ensure(chunk);
            }
        }
    }

    /** 全メモリマップを解放する（PDCは触らない）。 */
    public void clear() {
        loaded.clear();
    }

    /**
     * チャンク内の全エントリのスナップショットを返す。
     * <p>{@link #forEachLoaded} と違い <b>未登録typeId（不明）のエントリも含む</b>。
     * 一括修復のように「不明なエントリ自体」を対象にする処理のために用意している。
     * 未展開のチャンクならPDCから読み込む。</p>
     *
     * @param chunk 対象チャンク（非null）
     * @return ブロック → typeId のスナップショット（非null、順序保持）
     */
    public Map<Block, String> entriesIn(Chunk chunk) {
        Map<Block, String> result = new LinkedHashMap<>();
        for (Map.Entry<Long, String> entry : ensure(chunk).entrySet()) {
            long key = entry.getKey();
            result.put(chunk.getBlock(localX(key), worldY(key), localZ(key)), entry.getValue());
        }
        return result;
    }

    // ------------------------------------------------------------------
    // 走査
    // ------------------------------------------------------------------

    /**
     * ロード済みチャンクの全カスタムブロックを走査する。
     * <p>コールバック中にストアを変更しても安全なようスナップショットを取る。
     * 種別が未登録（不明）のエントリは走査対象から除外する。</p>
     *
     * @param action ブロックと種別を受け取る処理（非null）
     */
    public void forEachLoaded(BiConsumer<Block, CustomBlockType> action) {
        List<Block> blocks = new ArrayList<>();
        List<CustomBlockType> types = new ArrayList<>();
        for (Map.Entry<UUID, Map<Long, Map<Long, String>>> worldEntry : loaded.entrySet()) {
            World world = plugin.getServer().getWorld(worldEntry.getKey());
            if (world == null) {
                continue;
            }
            for (Map.Entry<Long, Map<Long, String>> chunkEntry : worldEntry.getValue().entrySet()) {
                long ck = chunkEntry.getKey();
                int chunkX = chunkKeyX(ck);
                int chunkZ = chunkKeyZ(ck);
                if (!world.isChunkLoaded(chunkX, chunkZ)) {
                    continue;
                }
                for (Map.Entry<Long, String> blockEntry : chunkEntry.getValue().entrySet()) {
                    CustomBlockType type = api.getType(blockEntry.getValue());
                    if (type == null) {
                        continue;
                    }
                    long key = blockEntry.getKey();
                    blocks.add(world.getBlockAt(chunkX * 16 + localX(key), worldY(key),
                            chunkZ * 16 + localZ(key)));
                    types.add(type);
                }
            }
        }
        for (int i = 0; i < blocks.size(); i++) {
            action.accept(blocks.get(i), types.get(i));
        }
    }
}
