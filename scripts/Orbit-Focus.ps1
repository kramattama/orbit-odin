# Orbit 2.0 — Odin 2 Focus Companion Script
# Syncs EXCLUDE_KEY_FOCUS_LIST via ADB so handheld controllers never lose focus.
param(
    [string]$Adb = 'adb',
    [int]$IntervalSec = 15,
    [switch]$Once
)

$Known = @(
    'id.orbit.odin',
    'come.nanodata.armsx2',
    'com.armsx2.nightly',
    'xyz.aethersx2.android',
    'org.ppsspp.ppsspp',
    'org.ppsspp.ppssppgold',
    'dev.eden.eden_emulator.nightly',
    'dev.eden.eden_emulator',
    'org.yuzu.yuzu_emu',
    'io.github.lime3ds.android',
    'org.azahar_emu.azahar',
    'io.github.azahar_emu.azahar',
    'org.citra.citra_emu',
    'org.dolphinemu.dolphinemu',
    'info.cemu.cemu',
    'com.github.stenzek.duckstation',
    'com.flycast.emulator',
    'org.drasticds.drastic',
    'me.magnum.melonds',
    'com.rfandango.haku_x',
    'dev.nxnative.android.peanuts',
    'app.getemuhub.android',
    'com.botwrecomp.android',
    'io.github.acnhrecomp',
    'com.dsrnative.app',
    'com.pdg3android.xgowther2102',
    'org.gt4revisited.gt4r',
    'dev.twilitrealm.dusk',
    'dev.ess.witcher3native',
    'com.xerenge.burnout',
    'io.github.nfsmwrecomp',
    'com.mhgu.recomp',
    'io.github.morerokk.mhgurecomp'
)

function Sync-Focus {
    $cur = (& $Adb shell settings get system EXCLUDE_KEY_FOCUS_LIST).Trim()
    if (-not $cur -or $cur -eq 'null') {
        Write-Warning 'EXCLUDE_KEY_FOCUS_LIST is not available on this device.'
        return
    }
    $set = [System.Collections.Generic.HashSet[string]]::new()
    foreach ($p in ($cur -split ',')) {
        if ($p.Trim()) { [void]$set.Add($p.Trim()) }
    }
    foreach ($p in $Known) {
        [void]$set.Add($p)
    }
    $merged = ($set -join ',')
    if ($merged -ne $cur) {
        & $Adb shell settings put system EXCLUDE_KEY_FOCUS_LIST "$merged"
        Write-Host "Updated EXCLUDE_KEY_FOCUS_LIST ($($set.Count) packages)"
    }
    & $Adb shell "mkdir -p /sdcard/Android/data/id.orbit.odin/files && touch /sdcard/Android/data/id.orbit.odin/files/focus-alive"
}

do {
    Sync-Focus
    if ($Once) { break }
    Start-Sleep -Seconds $IntervalSec
} while ($true)
