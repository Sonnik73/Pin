param([Parameter(Mandatory)] [string] $Archive, [switch] $Compare)
$ErrorActionPreference = 'Stop'
if ($env:RUNNER_ENVIRONMENT -ne 'github-hosted') {
    throw 'Requires a disposable GitHub-hosted Windows runner.'
}

$testRoot = Join-Path $env:RUNNER_TEMP ("Pin Portable " + [guid]::NewGuid())
$first = Join-Path $testRoot 'Pin-Portable'
$second = Join-Path $testRoot ('New folder ' + [char]0x0416)
$reg = 'HKCU\Software\JavaSoft\Prefs\com\sonnik\pin'
function Read-InstalledPrefs {
    if (Test-Path 'HKCU:\Software\JavaSoft\Prefs\com\sonnik\pin') {
        return (& reg.exe query $reg /s | Out-String)
    }
    return ''
}
$before = Read-InstalledPrefs
Expand-Archive -LiteralPath $Archive -DestinationPath $testRoot
$settings = Join-Path $first 'data\settings.properties'
if (Test-Path (Join-Path $first 'data')) { throw 'User data in the distribution.' }
if (!(Test-Path (Join-Path $first 'runtime\bin\server\jvm.dll'))) { throw 'Missing runtime.' }
& "$PSScriptRoot\Test-RussianLocale.ps1" -Root $first
if (!(Select-String -LiteralPath (Join-Path $first 'app\Pin.cfg') -SimpleMatch 'java-options=-Dpin.portable=true' -Quiet)) {
    throw 'Missing portable flag.'
}

function Test-Launch([string] $root, [switch] $Timed) {
    $exe = Join-Path $root 'Pin.exe'
    $profileFile = Join-Path $root 'data\settings.properties'
    $lock = Join-Path $root 'data\local\instance.lock'
    function Get-TestPin {
        Get-Process -Name Pin -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $exe }
    }
    try {
        # The profile must follow the EXE, not the current directory.
        $watch = [Diagnostics.Stopwatch]::StartNew()
        $launcher = Start-Process -FilePath $exe -WorkingDirectory $testRoot -PassThru
        $deadline = (Get-Date).AddSeconds(65)
        do {
            Start-Sleep -Milliseconds 50
            $shown = Get-TestPin | Where-Object { $_.MainWindowTitle -eq 'Pin Portable' -and $_.MainWindowHandle -ne 0 } | Select-Object -First 1
            if ($shown -and (Test-Path $lock) -and (Test-Path $profileFile) -and
                (Select-String -LiteralPath $profileFile -Pattern '^window=' -Quiet)) { break }
            if ((Get-Date) -ge $deadline -or ($launcher.HasExited -and !(Get-TestPin))) {
                Get-Process -Name Pin -ErrorAction SilentlyContinue | Format-List Id,Path,MainWindowTitle,MainWindowHandle
                Write-Host "Launcher exit code $($launcher.ExitCode), profile $profileFile, lock $(Test-Path $lock)"
                Get-ChildItem -LiteralPath (Split-Path $profileFile) | Select-Object Name,LastWriteTime | Out-Host
                throw "No working Pin Portable window or profile in $root"
            }
        } while ($true)
        if (!(Select-String -LiteralPath $profileFile -Pattern '^portable_test=kept$' -Quiet)) { throw 'Settings lost.' }
        $watch.Stop()
        if ($Timed) { $watch.ElapsedMilliseconds }
        if ($root -eq $first) {
            @{ start_ms = $watch.ElapsedMilliseconds; working_set_kib = [long]($shown.WorkingSet64 / 1KB) } |
                ConvertTo-Json -Compress | Set-Content -Encoding ascii -LiteralPath 'desktop/build/windows.json'
        }
        Write-Host "Pin Portable window and settings OK: $root"
        if (!$shown.CloseMainWindow() -or !$shown.WaitForExit(20000)) { throw 'Pin did not honor tray_on_close=false.' }
    } finally {
        Get-TestPin | Stop-Process -Force -ErrorAction SilentlyContinue
    }
}

New-Item -ItemType Directory -Path (Split-Path $settings) | Out-Null
Set-Content -LiteralPath $settings -Encoding ascii -Value @('portable_test=kept', 'tray_on_close=false', 'updates_enabled=false')
Test-Launch $first
Move-Item -LiteralPath $first -Destination $second
Test-Launch $second
if ((Test-Path $first) -or (Test-Path (Join-Path $testRoot 'data')) -or
    (Test-Path (Join-Path $env:LOCALAPPDATA 'Pin-data')) -or ((Read-InstalledPrefs) -cne $before)) {
    throw 'Portable touched another profile.'
}
Write-Host 'Moved portable folder OK. Installed profile unchanged.'

if ($Compare) {
    $out = 'desktop/build/visual'
    Copy-Item 'build/startup-input/revisions.txt' "$out/startup-revisions.txt"
    $report = "$out/startup.tsv"
    "round`trevision`tms" | Set-Content -Encoding ascii $report
    $roots = @{}
    foreach ($rev in 2,1,0) {
        $package = if ($rev -eq 0) { $Archive } else { (Get-Item "build/startup-input/$rev/*-Portable.zip").FullName }
        $folder = Join-Path $testRoot "sample-$rev"
        Expand-Archive -LiteralPath $package -DestinationPath $folder
        $roots[$rev] = Join-Path $folder 'Pin-Portable'
        New-Item -ItemType Directory -Path (Join-Path $roots[$rev] 'data') | Out-Null
    }
    # Each version runs twice in each position. The first round also measures runtime extraction.
    $round = 0
    foreach ($order in '210','102','021','201','012','120') {
        $round++
        foreach ($digit in $order.ToCharArray()) {
            $rev = [int]::Parse($digit.ToString())
            $root = $roots[$rev]
            # Require a fresh window record on every run, even after the first launch.
            Set-Content -LiteralPath (Join-Path $root 'data\settings.properties') -Encoding ascii -Value @('portable_test=kept', 'tray_on_close=false', 'updates_enabled=false')
            $ms = Test-Launch $root -Timed
            "$round`t$rev`t$ms" | Add-Content -Encoding ascii $report
        }
    }
}
