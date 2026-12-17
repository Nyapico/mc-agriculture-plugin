package com.syatiku.blockforge.state;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Tripwire;

/**
 * ステートインデックス（0..31）と {@code minecraft:tripwire} の BlockData を相互変換する。
 * <p>カスタム状態プールは <b>attached=true かつ disarmed=true</b> の32状態。
 * エンコードは次のとおりで、リソースパックのモデル定義と厳密に一致させること。</p>
 * <ul>
 *   <li>east    = (i &amp; 1) != 0</li>
 *   <li>north   = (i &amp; 2) != 0</li>
 *   <li>south   = (i &amp; 4) != 0</li>
 *   <li>west    = (i &amp; 8) != 0</li>
 *   <li>powered = (i &amp; 16) != 0</li>
 * </ul>
 */
public final class StateCodec {

    /** 利用可能なステート数。 */
    public static final int STATE_COUNT = 32;

    private StateCodec() {
    }

    /**
     * ステートインデックスから Tripwire の BlockData を生成する。
     *
     * @param index 0..31
     * @return 生成された BlockData（非null）
     * @throws IllegalArgumentException index が範囲外の場合
     */
    public static BlockData toBlockData(int index) {
        if (index < 0 || index >= STATE_COUNT) {
            throw new IllegalArgumentException("state index out of range 0..31: " + index);
        }
        Tripwire tripwire = (Tripwire) Material.TRIPWIRE.createBlockData();
        tripwire.setAttached(true);
        tripwire.setDisarmed(true);
        tripwire.setFace(BlockFace.EAST, (index & 1) != 0);
        tripwire.setFace(BlockFace.NORTH, (index & 2) != 0);
        tripwire.setFace(BlockFace.SOUTH, (index & 4) != 0);
        tripwire.setFace(BlockFace.WEST, (index & 8) != 0);
        tripwire.setPowered((index & 16) != 0);
        return tripwire;
    }

    /**
     * BlockData からステートインデックスを逆算する。
     *
     * @param data 対象 BlockData（null可）
     * @return 0..31、カスタム状態プール外（tripwireでない / attached・disarmedでない）なら -1
     */
    public static int fromBlockData(BlockData data) {
        if (!(data instanceof Tripwire tripwire)) {
            return -1;
        }
        if (!tripwire.isAttached() || !tripwire.isDisarmed()) {
            return -1;
        }
        int index = 0;
        if (tripwire.hasFace(BlockFace.EAST)) {
            index |= 1;
        }
        if (tripwire.hasFace(BlockFace.NORTH)) {
            index |= 2;
        }
        if (tripwire.hasFace(BlockFace.SOUTH)) {
            index |= 4;
        }
        if (tripwire.hasFace(BlockFace.WEST)) {
            index |= 8;
        }
        if (tripwire.isPowered()) {
            index |= 16;
        }
        return index;
    }

    /**
     * ワールド上のブロックのステートインデックスを取得する。
     *
     * @param block 対象ブロック（null可）
     * @return 0..31、カスタム状態でなければ -1
     */
    public static int indexOf(Block block) {
        if (block == null || block.getType() != Material.TRIPWIRE) {
            return -1;
        }
        return fromBlockData(block.getBlockData());
    }

    /**
     * ブロックへ物理更新なしでステートを書き込む。
     *
     * @param block 対象ブロック（非null）
     * @param index 0..31
     */
    public static void apply(Block block, int index) {
        block.setBlockData(toBlockData(index), false);
    }
}
