#!/usr/bin/env bash
# BlockForge / Agriculture のビルド（Gradle 不使用。Paper API に対して直接コンパイルする）
#
# 使い方:
#   bash build.sh               両方ビルドする
#   bash build.sh blockforge    BlockForge だけ
#   bash build.sh agriculture   Agriculture だけ
#                               （Agriculture は BlockForge のクラスを参照するので、
#                                 jar にはしないが BlockForge のコンパイルは内部で走る）
#
# 出力:
#   dist/BlockForge-<version>.jar
#   dist/Agriculture-<version>.jar
#   version はそれぞれの <module>/resources/plugin.yml から読む。
#   2つは独立したプラグインなのでバージョンは揃っていなくてよい。
#   jar に入るのはそのモジュール自身のクラスと resources だけ（互いを混ぜない）。
#
# 必要なもの:
#   - JDK 21 以上（javac / jar / javap）
#   - paper-api の jar と、その依存（adventure / guava）
#
# paper-api の jar には adventure も guava も同梱されていない。paper-api 単体では
# net.kyori.adventure.key.Namespaced が解決できずコンパイルが落ちるので、
# 依存の入ったディレクトリもまとめてクラスパスに入れる。
#
# クラスパスは次の順で集める。設定されているものは全部足す:
#   1. 環境変数 PAPER_API   jar のフルパス（同じディレクトリの jar もまとめて拾う）
#                           またはディレクトリ（配下の jar を全部拾う）
#   2. 環境変数 PAPER_SERVER  Paper/Purpur サーバーのディレクトリ
#                             （その中の libraries/ 以下。一度起動して展開済みであること）
#   3. このリポジトリ直下の libs/
# これで足りなければ既定の探索先（下の DEFAULT_LIB_DIRS）を足してもう一度見る。
#
# paper-api が手元に無い場合は Maven リポジトリから取得できる:
#   https://repo.papermc.io/repository/maven-public/io/papermc/paper/paper-api/1.21.8-R0.1-SNAPSHOT/

set -e

API_VERSION="1.21.8-R0.1-SNAPSHOT"

cd "$(dirname "$0")"
ROOT="$(pwd)"
DIST="$ROOT/dist"

# 環境変数も libs/ も用意されていないときに見に行く場所。
# 前者に paper-api と adventure、後者に guava などの推移依存が入っている。
DEFAULT_LIB_DIRS="$(dirname "$ROOT")/NationSystem/libs /opt/minecraft/libraries"

# --- 引数でモジュールを選ぶ（無指定は両方）---
case "${1:-all}" in
    all)         DO_BF=1; DO_AG=1 ;;
    blockforge)  DO_BF=1; DO_AG=0 ;;
    agriculture) DO_BF=0; DO_AG=1 ;;
    *)
        echo "ERROR: 不明なモジュール: $1（指定できるのは all / blockforge / agriculture）" >&2
        exit 1
        ;;
esac

# --- クラスパス区切り文字（Windows は ; / それ以外は :）---
case "$(uname -s 2>/dev/null)" in
    CYGWIN*|MINGW*|MSYS*) SEP=';' ;;
    *)                    SEP=':' ;;
esac

# --- JDK の解決 ---
if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
    JAVAC="$JAVA_HOME/bin/javac"
    JARCMD="$JAVA_HOME/bin/jar"
    JAVAP="$JAVA_HOME/bin/javap"
elif [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/javac.exe" ]; then
    JAVAC="$JAVA_HOME/bin/javac.exe"
    JARCMD="$JAVA_HOME/bin/jar.exe"
    JAVAP="$JAVA_HOME/bin/javap.exe"
elif command -v javac >/dev/null 2>&1; then
    JAVAC="javac"
    JARCMD="jar"
    JAVAP="javap"
else
    echo "ERROR: javac が見つからない。JDK 21 以上を入れるか JAVA_HOME を設定すること" >&2
    exit 1
fi

JAVAC_VER=$("$JAVAC" -version 2>&1 | grep -oE '[0-9]+' | head -1)
if [ -n "$JAVAC_VER" ] && [ "$JAVAC_VER" -lt 21 ]; then
    echo "ERROR: javac が Java $JAVAC_VER。21 以上が必要（Paper 1.21.8 の要件）" >&2
    exit 1
fi

# --- クラスパスの組み立て ---
CP=""

# 指定されたディレクトリ配下の jar を全部クラスパスに足す
add_jars() {
    jars=$(find "$1" -name '*.jar' 2>/dev/null | tr '\n' "$SEP")
    if [ -n "$jars" ]; then
        CP="$CP$jars"
    fi
    return 0
}

# コンパイルに要るクラスがクラスパス上に本当にあるか javap で確かめる。
# 揃っていなければ $MISSING に不足分が入る。
MISSING=""
check_deps() {
    MISSING=""
    for c in org.bukkit.Bukkit \
             net.kyori.adventure.key.Namespaced \
             com.google.common.collect.Multimap; do
        if ! "$JAVAP" -classpath "$CP" "$c" >/dev/null 2>&1; then
            MISSING="$MISSING $c"
        fi
    done
    [ -z "$MISSING" ]
}

if [ -n "$PAPER_API" ]; then
    if [ -f "$PAPER_API" ]; then
        CP="$CP$PAPER_API$SEP"
        add_jars "$(dirname "$PAPER_API")"   # 同じディレクトリに置かれた依存 jar も拾う
    elif [ -d "$PAPER_API" ]; then
        add_jars "$PAPER_API"
    else
        echo "ERROR: PAPER_API のパスが無い: $PAPER_API" >&2
        exit 1
    fi
    echo "== libs: \$PAPER_API ($PAPER_API)"
fi

if [ -n "$PAPER_SERVER" ] && [ -d "$PAPER_SERVER/libraries" ]; then
    add_jars "$PAPER_SERVER/libraries"
    echo "== libs: \$PAPER_SERVER/libraries"
fi

if [ -d "$ROOT/libs" ]; then
    add_jars "$ROOT/libs"
    echo "== libs: ./libs"
fi

# ここまでで足りなければ既定の探索先を足す
if ! check_deps; then
    for d in $DEFAULT_LIB_DIRS; do
        if [ -d "$d" ]; then
            add_jars "$d"
            echo "== libs: $d （既定の探索先）"
        fi
    done
fi

if ! check_deps; then
    cat >&2 <<MSG
ERROR: コンパイルに必要なクラスがクラスパス上に無い:$MISSING

次のいずれかを用意すること:

  1) export PAPER_API=/path/to/paper-api-$API_VERSION.jar
     （adventure / guava が同じディレクトリに無い場合は 2) も併せて指定する）
  2) export PAPER_SERVER=/path/to/paper-server      # libraries/ を展開済みのサーバー
  3) mkdir libs && cp paper-api-$API_VERSION.jar libs/

この開発サーバーには次が置いてある。何も設定しなければこの2つを使う:
  paper-api / adventure : $(dirname "$ROOT")/NationSystem/libs
                          （paper-api-1.21.8-R0.1-20250906.215025-55.jar）
  guava などの推移依存  : /opt/minecraft/libraries

paper-api は下記から取得できる:
  https://repo.papermc.io/repository/maven-public/io/papermc/paper/paper-api/$API_VERSION/
MSG
    exit 1
fi

# --- モジュールのコンパイル ---
# $1: モジュール名  $2: 追加のクラスパス（先頭に区切り文字を付けて渡す。無ければ空）
compile_module() {
    mod="$1"
    extra="$2"
    src="$ROOT/$mod/src"
    out="$ROOT/$mod/out"

    [ -d "$src" ] || { echo "ERROR: $mod/src が無い" >&2; exit 1; }

    # 消してよいのは自分が作った <module>/out だけ。念のため形を確かめてから消す
    case "$out" in
        "$ROOT"/*/out) ;;
        *) echo "ERROR: out のパスがおかしい: $out" >&2; exit 1 ;;
    esac
    rm -rf "$out"
    mkdir -p "$out"

    echo "== compile: $mod/src"
    "$JAVAC" -encoding UTF-8 --release 21 -cp "$CP$extra" -d "$out" \
        $(find "$src" -name '*.java')
}

# --- jar 化（名前は そのモジュールの plugin.yml の name/version から）---
jar_module() {
    mod="$1"
    out="$ROOT/$mod/out"
    res="$ROOT/$mod/resources"

    # resources は jar のルート直下に入れる（plugin.yml / config.yml / crops.yml / items.yml）
    if [ -d "$res" ]; then
        cp -r "$res/." "$out/"
        # 手で取った退避ファイル（*.bak-YYYYMMDD など）は本番 jar に無いので同梱しない。
        # 消すのは out/ にコピーした方だけで、resources/ 側には触らない
        find "$out" -type f -name '*.bak-*' -print -delete
    fi

    yml="$res/plugin.yml"
    [ -f "$yml" ] || { echo "ERROR: $mod/resources/plugin.yml が無い" >&2; exit 1; }

    NAME=$(grep -E '^name:'    "$yml" | head -1 | awk '{print $2}' | tr -d "'\"\r")
    VER=$( grep -E '^version:' "$yml" | head -1 | awk '{print $2}' | tr -d "'\"\r")
    [ -n "$NAME" ] && [ -n "$VER" ] || { echo "ERROR: $yml から name/version を読めない" >&2; exit 1; }

    JARFILE="$DIST/$NAME-$VER.jar"
    "$JARCMD" cf "$JARFILE" -C "$out" .
    echo "== built: $JARFILE"
}

mkdir -p "$DIST"

# BlockForge が先。Agriculture だけを指定された場合も、参照先として必要なのでコンパイルはする
if [ "$DO_BF" = 1 ] || [ "$DO_AG" = 1 ]; then
    compile_module blockforge ""
fi

if [ "$DO_BF" = 1 ]; then
    jar_module blockforge
fi

if [ "$DO_AG" = 1 ]; then
    compile_module agriculture "$SEP$ROOT/blockforge/out"
    jar_module agriculture
fi

echo "OK"
