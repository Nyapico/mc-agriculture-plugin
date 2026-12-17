package com.syatiku.blockforge.command;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import com.syatiku.blockforge.api.BlockForgeAPI;
import com.syatiku.blockforge.api.BlockForgeAPI.RepairAction;

/**
 * 未登録種別として取り残されたエントリを一括修復するコマンド。
 *
 * <p>種別定義（例: 作物のステージ構成）を変更すると、既に世界に置かれているブロックの
 * typeId が登録済み一覧から消える。BlockForge はそれを「不明」として保持し、当該ブロックへの
 * 干渉を防ぐが、放置すると <b>プレイヤーがそのブロックを壊せない</b> ままになる。
 * このコマンドはそれをまとめて片付ける。</p>
 *
 * <p>判定規則は {@link BlockForgeAPI#inspectRepair} に集約されている。ここが行うのは
 * 「どのチャンクを、どれくらいの速度で見に行くか」だけ。</p>
 *
 * <pre>
 * /blockforge repair loaded &lt;dry|apply&gt;             今ロードされているチャンクだけ（即座に終わる）
 * /blockforge repair here &lt;半径チャンク&gt; &lt;dry|apply&gt;  自分の周囲だけ
 * /blockforge repair &lt;world|*&gt; &lt;dry|apply&gt;          ワールド全体（リージョンファイルを走査）
 * /blockforge repair status                         進捗
 * /blockforge repair stop                           中断
 * </pre>
 *
 * <p><b>ワールド全体の走査は生成済みチャンク数に比例して時間がかかる。</b>
 * 開始前に上限見積もりを表示するので、現実的でなければ {@code loaded} と {@code here} を
 * 使うこと。壊された瞬間に自動で修復される仕組みもあるため、全走査は必須ではない。</p>
 *
 * <p><b>まず {@code dry} で件数を見てから {@code apply} すること。</b>
 * {@code dry} は世界にもストアにも書き込まない。</p>
 *
 * <p><b>{@code apply} でもブロックは消さない。</b> 見た目の所有者がいない
 * （{@link RepairAction#DISCARD}）エントリは、数えるだけで手を付けない。
 * リソースパック側が旧ステートに独自のモデルを残している場合、所有者がいない＝
 * 見えないゴミとは限らないため。その状態のブロックは修復後に
 * <b>プレイヤーが壊せるようになる</b>ので、畑は自然に片付く。
 * それでも一括で消したい場合だけ、末尾に {@code delete} を足す。</p>
 */
public final class RepairCommand implements CommandExecutor, TabCompleter {

    /** 1リージョンファイルあたりのチャンク数（32×32）。 */
    private static final int CHUNKS_PER_REGION = 32 * 32;

    /** リージョンファイル先頭のチャンク位置テーブルのサイズ（バイト）。 */
    private static final int REGION_HEADER_BYTES = 4096;

    /** 進捗を報告するチャンク間隔。 */
    private static final int PROGRESS_INTERVAL = 5000;

    private final JavaPlugin plugin;
    private final BlockForgeAPI api;

    /** 実行中のジョブ。同時に1つだけ走らせる。 */
    private Job job;

    /** 直近のコマンドで delete が指定されていたか（Job 生成時に引き継ぐ）。 */
    private boolean pendingDeleteOrphans;

    /**
     * @param plugin BlockForge本体
     * @param api    APIシングルトン
     */
    public RepairCommand(JavaPlugin plugin, BlockForgeAPI api) {
        this.plugin = plugin;
        this.api = api;
    }

    // ------------------------------------------------------------------
    // コマンド
    // ------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || !args[0].equalsIgnoreCase("repair")) {
            sendUsage(sender, label);
            return true;
        }
        if (args.length < 2) {
            sendUsage(sender, label);
            return true;
        }
        String target = args[1].toLowerCase(Locale.ROOT);
        boolean deleteOrphans = false;
        for (String arg : args) {
            if (arg.equalsIgnoreCase("delete")) {
                deleteOrphans = true;
            }
        }
        this.pendingDeleteOrphans = deleteOrphans;

        if (target.equals("stop")) {
            if (job == null) {
                sender.sendMessage("§e実行中の修復はありません。");
                return true;
            }
            sender.sendMessage("§e修復を中断します。");
            finish(true);
            return true;
        }
        if (target.equals("status")) {
            if (job == null) {
                sender.sendMessage("§e実行中の修復はありません。");
            } else {
                sender.sendMessage("§b" + job.progressLine());
            }
            return true;
        }
        if (job != null) {
            sender.sendMessage("§c既に修復が実行中です。/" + label + " repair status で確認、"
                    + "/" + label + " repair stop で中断できます。");
            return true;
        }

        if (target.equals("loaded")) {
            handleLoaded(sender, label, args);
            return true;
        }
        if (target.equals("here")) {
            handleHere(sender, label, args);
            return true;
        }
        handleWorld(sender, label, args, target);
        return true;
    }

    /**
     * {@code /bf repair loaded <dry|apply>}。
     * <p>今ロードされているチャンクだけを見る。ディスクを読まないので即座に終わり、
     * 人がいる場所＝畑が動いている場所を確実に拾える。稼働中のサーバーではこれが既定の手。</p>
     */
    private void handleLoaded(CommandSender sender, String label, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("§c使い方: /" + label + " repair loaded <dry|apply>");
            return;
        }
        Boolean apply = parseMode(sender, args[2]);
        if (apply == null) {
            return;
        }
        Deque<Source> sources = new ArrayDeque<>();
        int total = 0;
        for (World world : plugin.getServer().getWorlds()) {
            List<int[]> coords = new ArrayList<>();
            for (Chunk chunk : world.getLoadedChunks()) {
                coords.add(new int[] {chunk.getX(), chunk.getZ()});
            }
            if (!coords.isEmpty()) {
                total += coords.size();
                sources.add(new Fixed(world, coords));
            }
        }
        if (sources.isEmpty()) {
            sender.sendMessage("§eロード済みチャンクがありません。");
            return;
        }
        start(sender, new Job(sender, "ロード済み", apply, sources), total);
    }

    /** {@code /bf repair here <半径> <dry|apply>}。 */
    private void handleHere(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§chere はプレイヤー専用です。ワールド名を指定してください。");
            return;
        }
        if (args.length < 4) {
            sender.sendMessage("§c使い方: /" + label + " repair here <半径チャンク> <dry|apply>");
            return;
        }
        int radius;
        try {
            radius = Integer.parseInt(args[2]);
        } catch (NumberFormatException ex) {
            sender.sendMessage("§c半径は数値で指定してください。");
            return;
        }
        if (radius < 0 || radius > 64) {
            sender.sendMessage("§c半径は 0〜64 チャンクで指定してください。");
            return;
        }
        Boolean apply = parseMode(sender, args[3]);
        if (apply == null) {
            return;
        }

        Chunk center = player.getLocation().getChunk();
        World world = player.getWorld();
        List<int[]> coords = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                coords.add(new int[] {center.getX() + dx, center.getZ() + dz});
            }
        }
        Deque<Source> sources = new ArrayDeque<>();
        sources.add(new Fixed(world, coords));
        start(sender, new Job(sender, world.getName() + " 半径" + radius, apply, sources), coords.size());
    }

    /** {@code /bf repair <world|*> <dry|apply>}。 */
    private void handleWorld(CommandSender sender, String label, String[] args, String target) {
        if (args.length < 3) {
            sender.sendMessage("§c使い方: /" + label + " repair <world|*> <dry|apply>");
            return;
        }
        Boolean apply = parseMode(sender, args[2]);
        if (apply == null) {
            return;
        }

        List<World> worlds = new ArrayList<>();
        if (target.equals("*")) {
            worlds.addAll(plugin.getServer().getWorlds());
        } else {
            World world = plugin.getServer().getWorld(args[1]);
            if (world == null) {
                sender.sendMessage("§cワールド '" + args[1] + "' が見つかりません。");
                return;
            }
            worlds.add(world);
        }

        Deque<Source> sources = new ArrayDeque<>();
        for (World world : worlds) {
            for (File file : findRegionFiles(world)) {
                sources.add(new Region(world, file));
            }
        }
        if (sources.isEmpty()) {
            sender.sendMessage("§cリージョンファイルが見つかりませんでした。");
            return;
        }
        start(sender, new Job(sender, target, apply, sources), sources.size() * CHUNKS_PER_REGION);
    }

    private Boolean parseMode(CommandSender sender, String raw) {
        if (raw.equalsIgnoreCase("dry")) {
            return Boolean.FALSE;
        }
        if (raw.equalsIgnoreCase("apply")) {
            return Boolean.TRUE;
        }
        sender.sendMessage("§cモードは dry（数えるだけ）か apply（実際に直す）で指定してください。");
        return null;
    }

    private void sendUsage(CommandSender sender, String label) {
        sender.sendMessage("§b/" + label + " repair loaded <dry|apply> §7… ロード済みチャンク（推奨）");
        sender.sendMessage("§b/" + label + " repair here <半径> <dry|apply> §7… 自分の周囲");
        sender.sendMessage("§b/" + label + " repair <world|*> <dry|apply> §7… ワールド全体（長時間）");
        sender.sendMessage("§b/" + label + " repair status §7/ §b" + label + " repair stop");
        sender.sendMessage("§7まず dry で件数を確認してから apply すること。");
        sender.sendMessage("§7apply でもブロックは消さない。消すなら末尾に delete を付ける。");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            return List.of("repair");
        }
        if (args.length == 2) {
            List<String> out = new ArrayList<>(List.of("loaded", "here", "*", "status", "stop"));
            for (World world : plugin.getServer().getWorlds()) {
                out.add(world.getName());
            }
            return out;
        }
        if (args.length == 3 && !args[1].equalsIgnoreCase("here")) {
            return List.of("dry", "apply");
        }
        if (args.length == 4 && args[1].equalsIgnoreCase("here")) {
            return List.of("dry", "apply");
        }
        return List.of();
    }

    // ------------------------------------------------------------------
    // ジョブ
    // ------------------------------------------------------------------

    private void start(CommandSender sender, Job newJob, int upperBoundChunks) {
        this.job = newJob;
        int perTick = Math.max(1, plugin.getConfig().getInt("repair.chunks-per-tick", 4));
        newJob.perTick = perTick;
        sender.sendMessage("§a修復を開始します（" + (newJob.apply ? "apply" : "dry")
                + " / " + perTick + "チャンク毎tick）。中断は /blockforge repair stop。");
        long seconds = upperBoundChunks / Math.max(1L, perTick * 20L);
        if (seconds > 120L) {
            sender.sendMessage("§e最大 " + upperBoundChunks + " チャンク＝およそ "
                    + (seconds / 60L) + "分かかる見込みです（未生成チャンクを除くので実際はこれより短い）。"
                    + "長すぎる場合は stop で止めて、loaded か here を使ってください。");
        }
        newJob.task = plugin.getServer().getScheduler()
                .runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    /** 1tick分のチャンクを処理する。 */
    private void tick() {
        Job current = job;
        if (current == null) {
            return;
        }
        for (int i = 0; i < current.perTick; i++) {
            int[] next = current.nextChunk();
            if (next == null) {
                finish(false);
                return;
            }
            repairChunk(current, current.currentWorld, next[0], next[1]);
            current.chunksDone++;
            if (current.chunksDone % PROGRESS_INTERVAL == 0) {
                current.report("§7[修復] " + current.progressLine());
            }
        }
    }

    /** 1チャンク分を判定（apply なら適用）する。 */
    private void repairChunk(Job current, World world, int chunkX, int chunkZ) {
        // 未生成のチャンクは走査対象に入れていないので、ここでの読み込みは
        // 既存チャンクのロードだけ。ワールド生成は起こさない。
        Chunk chunk = world.getChunkAt(chunkX, chunkZ);
        Map<Block, String> entries = api.store().entriesIn(chunk);
        if (entries.isEmpty()) {
            return;
        }
        for (Map.Entry<Block, String> entry : entries.entrySet()) {
            RepairAction action = api.inspectRepair(entry.getKey(), entry.getValue());
            if (action == RepairAction.NONE) {
                continue;
            }
            current.counts.merge(action, 1, Integer::sum);
            current.sample(action, entry.getValue());
            if (!current.apply) {
                continue;
            }
            if (action == RepairAction.DISCARD && !current.deleteOrphans) {
                // 見た目の所有者がいないだけで、リソースパックが独自のモデルを
                // 割り当てている可能性がある。勝手に消さず、数えるだけにする。
                continue;
            }
            api.applyRepair(entry.getKey(), action);
        }
    }

    /** ジョブを終了して結果を報告する。 */
    private void finish(boolean aborted) {
        Job current = job;
        if (current == null) {
            return;
        }
        job = null;
        if (current.task != null) {
            current.task.cancel();
        }
        String head = aborted ? "§e修復を中断しました。" : "§a修復が完了しました。";
        current.report(head + " " + current.progressLine());
        for (String line : current.resultLines()) {
            current.report(line);
        }
        if (!current.apply) {
            current.report("§7これは dry です。実際に直すには同じコマンドを apply で実行してください。");
        }
    }

    // ------------------------------------------------------------------
    // リージョンファイル
    // ------------------------------------------------------------------

    /**
     * ワールドのリージョンディレクトリを探して .mca を集める。
     * <p>ネザー / エンドは同じワールドフォルダの DIM-1 / DIM1 配下に置かれる。</p>
     */
    private List<File> findRegionFiles(World world) {
        List<File> files = new ArrayList<>();
        File base = world.getWorldFolder();
        for (String sub : new String[] {"region", "DIM-1/region", "DIM1/region"}) {
            File dir = new File(base, sub);
            if (!dir.isDirectory()) {
                continue;
            }
            File[] found = dir.listFiles((d, name) -> name.startsWith("r.") && name.endsWith(".mca"));
            if (found != null) {
                for (File file : found) {
                    files.add(file);
                }
            }
        }
        return files;
    }

    /**
     * リージョンファイルの先頭テーブルを読み、<b>実際に存在するチャンク</b>の座標だけを返す。
     * <p>これをやらないと未生成チャンクまで {@code getChunkAt} してしまい、
     * 修復のつもりが世界生成になる。</p>
     */
    private List<int[]> readExistingChunks(Region region) {
        List<int[]> coords = new ArrayList<>();
        String[] parts = region.file.getName().split("\\.");
        if (parts.length != 4) {
            return coords;
        }
        int regionX;
        int regionZ;
        try {
            regionX = Integer.parseInt(parts[1]);
            regionZ = Integer.parseInt(parts[2]);
        } catch (NumberFormatException ex) {
            return coords;
        }
        byte[] header = new byte[REGION_HEADER_BYTES];
        try (RandomAccessFile raf = new RandomAccessFile(region.file, "r")) {
            if (raf.length() < REGION_HEADER_BYTES) {
                return coords;
            }
            raf.readFully(header);
        } catch (IOException ex) {
            plugin.getLogger().warning("リージョンファイルを読めませんでした: "
                    + region.file.getName() + " (" + ex.getMessage() + ")");
            return coords;
        }
        for (int i = 0; i < CHUNKS_PER_REGION; i++) {
            int offset = ((header[i * 4] & 0xFF) << 16)
                    | ((header[i * 4 + 1] & 0xFF) << 8)
                    | (header[i * 4 + 2] & 0xFF);
            if (offset == 0) {
                // 未生成のチャンク
                continue;
            }
            coords.add(new int[] {regionX * 32 + (i % 32), regionZ * 32 + (i / 32)});
        }
        return coords;
    }

    /** 走査対象の供給元。チャンク座標の展開は必要になった時点で行う。 */
    private interface Source {

        /** @return 対象ワールド */
        World world();
    }

    /** 走査対象のリージョンファイル1つ。座標は先頭テーブルを読んで展開する。 */
    private record Region(World world, File file) implements Source {
    }

    /** 座標が既に確定している走査対象（loaded / here 用）。 */
    private record Fixed(World world, List<int[]> chunks) implements Source {
    }

    /** 供給元をチャンク座標の並びへ展開する。 */
    private List<int[]> expand(Source source) {
        if (source instanceof Region region) {
            return readExistingChunks(region);
        }
        return ((Fixed) source).chunks();
    }

    /** 実行中の修復ジョブ。 */
    private final class Job {

        private final CommandSender initiator;
        private final String targetName;
        private final boolean apply;
        private final boolean deleteOrphans;
        private final Deque<Source> sources;
        private final Map<RepairAction, Integer> counts = new EnumMap<>(RepairAction.class);
        private final Map<RepairAction, String> samples = new EnumMap<>(RepairAction.class);

        private World currentWorld;
        private List<int[]> currentChunks;
        private int cursor;
        private int chunksDone;
        private int perTick = 4;
        private BukkitTask task;

        private Job(CommandSender initiator, String targetName, boolean apply, Deque<Source> sources) {
            this.initiator = initiator;
            this.targetName = targetName;
            this.apply = apply;
            this.deleteOrphans = pendingDeleteOrphans;
            this.sources = sources;
        }

        /** 次に処理すべきチャンク座標。もう無ければ null。 */
        private int[] nextChunk() {
            while (currentChunks == null || cursor >= currentChunks.size()) {
                Source source = sources.poll();
                if (source == null) {
                    return null;
                }
                currentWorld = source.world();
                currentChunks = expand(source);
                cursor = 0;
            }
            return currentChunks.get(cursor++);
        }

        /** 判定ごとに最初の1件だけ typeId を控えておく（報告用）。 */
        private void sample(RepairAction action, String typeId) {
            samples.putIfAbsent(action, typeId);
        }

        private String progressLine() {
            return "対象=" + targetName + " 走査済み=" + chunksDone + "チャンク"
                    + " 残り供給元=" + sources.size()
                    + " 張替=" + count(RepairAction.RETARGET)
                    + (deleteOrphans ? " 削除=" : " 所有者なし=") + count(RepairAction.DISCARD)
                    + " 記録のみ削除=" + count(RepairAction.STALE)
                    + " 保護=" + count(RepairAction.PROTECTED);
        }

        private List<String> resultLines() {
            List<String> lines = new ArrayList<>();
            lines.add("§7張替 " + count(RepairAction.RETARGET)
                    + " 件: 見た目を今持っている種別へ付け替えた（収穫できるようになる）"
                    + sampleOf(RepairAction.RETARGET));
            int discard = count(RepairAction.DISCARD);
            if (deleteOrphans) {
                lines.add("§7削除 " + discard + " 件: 見た目の持ち主がいないブロックを消した"
                        + sampleOf(RepairAction.DISCARD));
            } else {
                lines.add("§7所有者なし " + discard + " 件: 手を付けていない。"
                        + "修復後は壊せるので、壊れれば消える。"
                        + "一括で消すなら末尾に delete を付けて実行" + sampleOf(RepairAction.DISCARD));
            }
            lines.add("§7記録のみ削除 " + count(RepairAction.STALE)
                    + " 件: 実ブロックが既に別物だった残骸" + sampleOf(RepairAction.STALE));
            if (count(RepairAction.PROTECTED) > 0) {
                lines.add("§c保護 " + count(RepairAction.PROTECTED)
                        + " 件: 名前空間ごと未登録のため触っていない。"
                        + "依存プラグインがロードされているか確認すること"
                        + sampleOf(RepairAction.PROTECTED));
            }
            return lines;
        }

        private int count(RepairAction action) {
            return counts.getOrDefault(action, 0);
        }

        private String sampleOf(RepairAction action) {
            String sample = samples.get(action);
            return sample == null ? "" : "（例: " + sample + "）";
        }

        private void report(String message) {
            plugin.getLogger().info(message.replaceAll("§.", ""));
            if (!(initiator instanceof org.bukkit.command.ConsoleCommandSender)) {
                initiator.sendMessage(message);
            }
        }
    }
}
