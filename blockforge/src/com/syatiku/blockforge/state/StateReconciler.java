package com.syatiku.blockforge.state;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;

import com.syatiku.blockforge.api.CustomBlockType;
import com.syatiku.blockforge.storage.ChunkBlockStore;

/**
 * ストアに記録されている種別を正として、実ブロックの tripwire ステートを貼り直す。
 *
 * <p>tripwire は隣に別の tripwire が置かれる・壊されると、バニラの {@code updateShape}
 * 経路で n/s/e/w と attached を勝手に書き換えられる。この経路は
 * {@link org.bukkit.event.block.BlockPhysicsEvent} を飛ばさないため
 * {@code ProtectionListener#onPhysics} の握り潰しをすり抜け、ステートインデックスが
 * ずれる。ずれ先に別種別が居れば別の作物に見え、居なければ（attached=false や
 * disarmed=false の状態に落ちれば）モデルが1件も当たらず<b>完全に不可視</b>になる。
 * ストアの typeId は残るので、成長も収穫も普通にできてしまう。</p>
 *
 * <p>ここが行うのは「記録どおりの姿に戻す」ことだけ。<b>ストアに記録の無い位置には
 * 一切触らない</b>（ただのバニラ tripwire を壊さないため）。書き込みは
 * {@link StateCodec#apply} 経由＝物理更新なしなので、貼り直しが隣へ連鎖することもない。</p>
 */
public final class StateReconciler {

    /** 貼り直しを見に行く向き。tripwire の接続は水平4方向だけなので上下は不要。 */
    private static final BlockFace[] SIDES = {
        BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    private StateReconciler() {
    }

    /**
     * 対象ブロックの水平4方向の隣を貼り直す。中心そのものには触らない。
     *
     * @param store ストア（非null）
     * @param center 起点ブロック（非null）
     * @return 実際に貼り直した数（0..4）
     */
    public static int reconcileAround(ChunkBlockStore store, Block center) {
        if (store == null || center == null) {
            return 0;
        }
        int repaired = 0;
        // ⚠ 置いた本人も直す。2026-09-27 の実機検証で、**既存の作物の隣に植えた新しい作物**が
        // attached=false / disarmed=false になり、tripwire.json のどの part にも当たらず
        // 完全に不可視になることを確認した（周囲4方向だけ見ていると、これを取りこぼす）。
        if (reconcile(store, center)) {
            repaired++;
        }
        for (BlockFace face : SIDES) {
            if (reconcile(store, center.getRelative(face))) {
                repaired++;
            }
        }
        return repaired;
    }

    /**
     * 1ブロックを記録どおりのステートへ戻す。
     *
     * <p>次のいずれかに当たれば何もしない。
     * <ul>
     *   <li>ストアに記録が無い（＝バニラの tripwire。触ってはいけない）</li>
     *   <li>記録された typeId が未登録（＝依存プラグイン未ロード。姿を決められない）</li>
     *   <li>実ブロックが tripwire ですらない（＝陳腐化エントリ。掃除は破壊経路の仕事）</li>
     *   <li>既に記録どおりのステートである（<b>冪等</b>。無駄な書き込みを出さない）</li>
     * </ul>
     * 記録の参照はメモリ上のロード済みチャンクだけを見るので、未ロードチャンクの隣を
     * 渡してもチャンクを読み込ませない。</p>
     *
     * @param store ストア（非null）
     * @param block 対象ブロック（非null）
     * @return 貼り直したら true
     */
    public static boolean reconcile(ChunkBlockStore store, Block block) {
        if (store == null || block == null) {
            return false;
        }
        CustomBlockType type = store.typeAt(block);
        if (type == null) {
            return false;
        }
        if (block.getType() != Material.TRIPWIRE) {
            return false;
        }
        int expected = type.stateIndex();
        if (StateCodec.indexOf(block) == expected) {
            return false;
        }
        StateCodec.apply(block, expected);
        return true;
    }
}
