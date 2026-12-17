# 【非推奨 2026-08-26】このスクリプトは使わない。`texgen/patch_tripwire.py` を使うこと。
#
# 理由:
#   - パスが C:\work\... 固定で、現在の作業環境（Linux）では動かない
#   - 下の $crops 配列と「4段階固定」の前提を crops.yml と二重管理していて、
#     順序がズレるとモデルが取り違わって紫黒ブロックになる
#   - 2026-08-26 に全作物が2段階になり、作物ごとのステージ数も可変になったため
#     この 8作物×4段階 の決め打ちはもう成り立たない
#
# patch_tripwire.py は crops.yml を直接読んで割当てを決めるので二重管理にならない。
# Windows 環境の記録として残置しているだけ。

$ErrorActionPreference = 'Stop'
$vanilla = Get-Content 'C:\work\agriculture-plugin\texgen\tripwire_vanilla.json' -Raw | ConvertFrom-Json

$parts = New-Object System.Collections.ArrayList

# Convert every vanilla variant into a multipart part (AND of all its properties).
# attached=true parts additionally require disarmed=false so custom (attached+disarmed)
# states render no vanilla string model.
foreach ($p in $vanilla.variants.PSObject.Properties) {
    $when = [ordered]@{}
    foreach ($cond in $p.Name -split ',') {
        $kv = $cond -split '='
        $when[$kv[0]] = $kv[1]
    }
    if ($when['attached'] -eq 'true') { $when['disarmed'] = 'false' }
    $apply = [ordered]@{ model = $p.Value.model }
    if ($null -ne $p.Value.PSObject.Properties['y']) { $apply['y'] = [int]$p.Value.y }
    [void]$parts.Add([ordered]@{ when = $when; apply = $apply })
}
$originalCount = $parts.Count

# Append 32 custom crop parts (8 crops x 4 stages = state index 0..31).
# The order must match crops.yml stage-state-indices exactly.
$crops = @('tomato', 'corn', 'cucumber', 'eggplant',
           'cabbage', 'broccoli', 'sweet_potato', 'onion')
for ($i = 0; $i -lt 32; $i++) {
    $crop = $crops[[math]::Floor($i / 4)]
    $stage = $i % 4
    $when = [ordered]@{
        attached = 'true'
        disarmed = 'true'
        powered  = if (($i -band 16) -ne 0) { 'true' } else { 'false' }
        east     = if (($i -band 1) -ne 0) { 'true' } else { 'false' }
        north    = if (($i -band 2) -ne 0) { 'true' } else { 'false' }
        south    = if (($i -band 4) -ne 0) { 'true' } else { 'false' }
        west     = if (($i -band 8) -ne 0) { 'true' } else { 'false' }
    }
    $apply = [ordered]@{ model = "agriculture:block/${crop}_stage$stage" }
    [void]$parts.Add([ordered]@{ when = $when; apply = $apply })
}

$out = [ordered]@{ multipart = $parts }
$json = $out | ConvertTo-Json -Depth 8
$dest = 'C:\work\agriculture-plugin\resourcepack\assets\minecraft\blockstates\tripwire.json'
[System.IO.File]::WriteAllText($dest, $json, (New-Object System.Text.UTF8Encoding($false)))
Write-Output "original parts: $originalCount, total parts: $($parts.Count)"
