package com.syatiku.blockforge.api;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;

/**
 * カスタムブロックの種別定義。builderパターンで生成する。
 *
 * <pre>
 * CustomBlockType.builder("agriculture:tomato_stage0", 0)
 *         .tickHandler((block, instance) -&gt; { ... })
 *         .dropSupplier(instance -&gt; List.of(...))
 *         .build();
 * </pre>
 */
public final class CustomBlockType {

    /** ステートインデックスの上限（排他）。 */
    public static final int STATE_COUNT = 32;

    private final String id;
    private final int stateIndex;
    private final BiConsumer<Block, CustomBlockInstance> tickHandler;

    /**
     * 破壊時のデフォルトドロップ計算。null の場合ドロップなし。
     * <p>フィールドとしても {@link #dropSupplier()} メソッドとしてもアクセス可能。</p>
     */
    public final Function<CustomBlockInstance, List<ItemStack>> dropSupplier;

    private CustomBlockType(Builder builder) {
        this.id = builder.id;
        this.stateIndex = builder.stateIndex;
        this.tickHandler = builder.tickHandler;
        this.dropSupplier = builder.dropSupplier;
    }

    /**
     * 新しいビルダーを返す。
     *
     * @param id         名前空間付きID（例 {@code "agriculture:tomato_stage0"}）
     * @param stateIndex ステートインデックス（0..31）
     * @return ビルダー
     */
    public static Builder builder(String id, int stateIndex) {
        return new Builder(id, stateIndex);
    }

    /** @return 名前空間付きID */
    public String id() {
        return id;
    }

    /** @return ステートインデックス（0..31） */
    public int stateIndex() {
        return stateIndex;
    }

    /** @return ランダムティックハンドラ。未設定なら null */
    public BiConsumer<Block, CustomBlockInstance> tickHandler() {
        return tickHandler;
    }

    /** @return 破壊時のデフォルトドロップ計算。未設定なら null */
    public Function<CustomBlockInstance, List<ItemStack>> dropSupplier() {
        return dropSupplier;
    }

    @Override
    public String toString() {
        return "CustomBlockType{id=" + id + ", stateIndex=" + stateIndex + "}";
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CustomBlockType type && type.id.equals(this.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    /** {@link CustomBlockType} のビルダー。 */
    public static final class Builder {

        private final String id;
        private final int stateIndex;
        private BiConsumer<Block, CustomBlockInstance> tickHandler;
        private Function<CustomBlockInstance, List<ItemStack>> dropSupplier;

        private Builder(String id, int stateIndex) {
            if (id == null || id.isEmpty()) {
                throw new IllegalArgumentException("id must not be null or empty");
            }
            if (id.indexOf(':') <= 0) {
                throw new IllegalArgumentException("id must be namespaced (e.g. \"plugin:name\"): " + id);
            }
            if (stateIndex < 0 || stateIndex >= STATE_COUNT) {
                throw new IllegalArgumentException("stateIndex out of range 0..31: " + stateIndex);
            }
            this.id = id;
            this.stateIndex = stateIndex;
        }

        /**
         * ランダムティックハンドラを設定する。
         *
         * @param tickHandler ハンドラ（null可）
         * @return このビルダー
         */
        public Builder tickHandler(BiConsumer<Block, CustomBlockInstance> tickHandler) {
            this.tickHandler = tickHandler;
            return this;
        }

        /**
         * 破壊時のデフォルトドロップ計算を設定する。
         *
         * @param dropSupplier ドロップ計算（null可＝ドロップなし）
         * @return このビルダー
         */
        public Builder dropSupplier(Function<CustomBlockInstance, List<ItemStack>> dropSupplier) {
            this.dropSupplier = dropSupplier;
            return this;
        }

        /** @return 生成された定義 */
        public CustomBlockType build() {
            return new CustomBlockType(this);
        }
    }
}
