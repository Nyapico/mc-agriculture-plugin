# resourcepack/ の中身を Agriculture-ResourcePack.zip へ固める。
# エントリ名は必ず '/' 区切りにする（Compress-Archive は環境によって '\' を書き込み、
# Minecraft がパックを読めなくなるため使わない）。
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$src = 'C:\work\agriculture-plugin\resourcepack'
$dest = 'C:\work\Agriculture-ResourcePack.zip'

if (Test-Path $dest) { Remove-Item $dest -Force }
$zip = [System.IO.Compression.ZipFile]::Open($dest, 'Create')
try {
    foreach ($f in Get-ChildItem $src -Recurse -File | Sort-Object FullName) {
        $name = $f.FullName.Substring($src.Length + 1).Replace('\', '/')
        [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $zip, $f.FullName, $name, [System.IO.Compression.CompressionLevel]::Optimal)
    }
} finally {
    $zip.Dispose()
}

$check = [System.IO.Compression.ZipFile]::OpenRead($dest)
Write-Output "packed $($check.Entries.Count) entries -> $dest"
$check.Dispose()
