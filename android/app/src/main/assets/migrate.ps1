# Migrate "我在地府打麻将" saves into the Steam version.
# Run from the extracted zip directory:
#   powershell -ExecutionPolicy Bypass -File .\migrate.ps1

param(
    [string]$SteamPath = "",
    [switch]$Yes
)

$ErrorActionPreference = "Stop"
$AppId = "3444020"
$Here = Split-Path -Parent $MyInvocation.MyCommand.Path

function Find-SteamPath {
    $p = (Get-ItemProperty -Path "HKCU:\Software\Valve\Steam" -Name SteamPath -ErrorAction SilentlyContinue).SteamPath
    if ($p) { return $p }
    $p = (Get-ItemProperty -Path "HKLM:\SOFTWARE\WOW6432Node\Valve\Steam" -Name InstallPath -ErrorAction SilentlyContinue).InstallPath
    if ($p) { return $p }
    $p = (Get-ItemProperty -Path "HKLM:\SOFTWARE\Valve\Steam" -Name InstallPath -ErrorAction SilentlyContinue).InstallPath
    if ($p) { return $p }
    return $null
}

$steam = $SteamPath
if (-not $steam) { $steam = Find-SteamPath }
if (-not $steam) {
    $steam = Read-Host "未找到 Steam 安装路径，请手动输入（例如 D:\Steam）"
}
if (-not $steam) { throw "未提供 Steam 路径" }

$userdata = Join-Path $steam "userdata"
$remotes = @()
if (Test-Path $userdata) {
    Get-ChildItem $userdata -Directory | Where-Object { $_.Name -match '^\d+$' } | ForEach-Object {
        $r = Join-Path $_.FullName (Join-Path $AppId "remote")
        if (Test-Path $r) { $remotes += $r }
    }
}

if ($remotes.Count -eq 0) {
    $manual = Read-Host "未自动找到存档目录，请粘贴 remote 目录路径（...\userdata\<id>\$AppId\remote）"
    if ($manual) { $remotes = @($manual.Trim('"')) }
}
if ($remotes.Count -eq 0) { throw "未找到 Steam 存档目录" }

$remote = $remotes[0]
if ($remotes.Count -gt 1) {
    Write-Host "发现多个 Steam 账号："
    for ($i = 0; $i -lt $remotes.Count; $i++) { Write-Host "  [$i] $($remotes[$i])" }
    $pick = Read-Host "请选择序号（直接回车选 0）"
    if ($pick -match '^\d+$') {
        $index = [int]$pick
        if ($index -lt $remotes.Count) { $remote = $remotes[$index] }
    }
}

Write-Host "目标目录：$remote"
if ((Get-Process -Name "steam" -ErrorAction SilentlyContinue) -and -not $Yes) {
    Write-Host "提示：建议先退出 Steam，避免云存档覆盖。"
    $ok = Read-Host "仍然继续？(y/N)"
    if ($ok -notmatch '^[yY]') { exit 1 }
}

$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
$count = 0
Get-ChildItem $Here -Filter "Slot*.json" | ForEach-Object {
    $target = Join-Path $remote $_.Name
    if (Test-Path $target) {
        $backup = "$target.$stamp.bak"
        $i = 1
        while (Test-Path $backup) { $backup = "$target.$stamp.$i.bak"; $i++ }
        Move-Item $target $backup
        Write-Host "已备份：$backup"
    }
    Copy-Item $_.FullName $target
    Write-Host "已写入：$target"
    $count++
}
if ($count -eq 0) { throw "当前目录没有 Slot*.json" }
Write-Host "完成，共迁移 $count 个档位。"
if (-not $Yes) { Read-Host "按回车退出" }
