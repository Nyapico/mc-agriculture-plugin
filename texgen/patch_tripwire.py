#!/usr/bin/env python3
"""assets/minecraft/blockstates/tripwire.json を生成する（Linux 用）。

バニラの tripwire は variants 形式で、attached / east / north / south / west の
32 通りを列挙している。BlockForge はこのうち **attached=true かつ disarmed=true**
の 32 状態をカスタムブロック用に乗っ取っているので、

  1. バニラの variants を multipart に開き直し、attached=true 側には
     disarmed=false を足す（乗っ取った状態でバニラの紐モデルを出さないため）
  2. その後ろに、crops.yml で割り当てられているステートだけカスタムパートを足す

という2段構えで作る。ステートインデックス i のエンコードは設計書 §1 と同じ:

    east=(i&1), north=(i&2), south=(i&4), west=(i&8), powered=(i&16)

**割当ては crops.yml から直接読む。** PatchTripwire.ps1 は作物名の配列を
スクリプト内に持っていて crops.yml と二重管理になっていたが、ここでは
crops.yml が唯一の正になるので、順序がズレて紫黒ブロックになることがない。

使い方:
    python3 texgen/patch_tripwire.py            # 生成して書き込む
    python3 texgen/patch_tripwire.py --check    # 書き込まず差分の有無だけ見る
"""

import json
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent
VANILLA = ROOT / "texgen" / "tripwire_vanilla.json"
CROPS = ROOT / "agriculture" / "resources" / "crops.yml"
DEST = ROOT / "resourcepack" / "assets" / "minecraft" / "blockstates" / "tripwire.json"
MODEL_DIR = ROOT / "resourcepack" / "assets" / "agriculture" / "models" / "block"

POOL_SIZE = 32


def state_conditions(i):
    """ステートインデックス i を tripwire のプロパティ条件に展開する。"""
    return {
        "attached": "true",
        "disarmed": "true",
        "powered": "true" if i & 16 else "false",
        "east": "true" if i & 1 else "false",
        "north": "true" if i & 2 else "false",
        "south": "true" if i & 4 else "false",
        "west": "true" if i & 8 else "false",
    }


def load_assignments():
    """crops.yml から {ステートインデックス: モデル名} を作る。"""
    crops = yaml.safe_load(CROPS.read_text(encoding="utf-8"))["crops"]
    assigned = {}
    for crop_id, spec in crops.items():
        for stage, index in enumerate(spec["stage-state-indices"]):
            if not 0 <= index < POOL_SIZE:
                sys.exit(f"ERROR: {crop_id} stage{stage} の index {index} が 0..{POOL_SIZE - 1} の外")
            if index in assigned:
                sys.exit(f"ERROR: index {index} が {assigned[index]} と {crop_id}_stage{stage} で重複")
            assigned[index] = f"{crop_id}_stage{stage}"
    return assigned


def build(assigned):
    vanilla = json.loads(VANILLA.read_text(encoding="utf-8"))
    parts = []

    for key, value in vanilla["variants"].items():
        when = dict(cond.split("=", 1) for cond in key.split(","))
        if when.get("attached") == "true":
            when["disarmed"] = "false"
        apply = {"model": value["model"]}
        if "y" in value:
            apply["y"] = int(value["y"])
        parts.append({"when": when, "apply": apply})

    vanilla_count = len(parts)

    for i in sorted(assigned):
        parts.append({
            "when": state_conditions(i),
            "apply": {"model": f"agriculture:block/{assigned[i]}"},
        })

    return {"multipart": parts}, vanilla_count


def main():
    check_only = "--check" in sys.argv
    assigned = load_assignments()

    missing = [name for name in assigned.values()
               if not (MODEL_DIR / f"{name}.json").exists()]
    if missing:
        sys.exit("ERROR: crops.yml が参照しているモデルが無い: " + ", ".join(sorted(missing)))

    out, vanilla_count = build(assigned)
    text = json.dumps(out, indent=2, ensure_ascii=False) + "\n"

    free = sorted(set(range(POOL_SIZE)) - set(assigned))
    print(f"バニラ由来 {vanilla_count} パート / カスタム {len(assigned)} パート"
          f" / 合計 {len(out['multipart'])} パート")
    print(f"空きステート {len(free)} 個: {free}")

    if check_only:
        current = DEST.read_text(encoding="utf-8") if DEST.exists() else None
        print("差分なし" if current == text else "差分あり（--check なので書き込んでいない）")
        return

    DEST.write_text(text, encoding="utf-8")
    print(f"書き込み: {DEST}")


if __name__ == "__main__":
    main()
