param([Parameter(Mandatory)][string]$Before, [Parameter(Mandatory)][string]$After)
$ErrorActionPreference = 'Stop'

# Only on the disposable Windows build host. Never touch an existing installation or planner.
$exe = Join-Path $env:LOCALAPPDATA 'Pin\Pin.exe'
$data = Join-Path $env:LOCALAPPDATA 'Pin-data'
$desktop = Join-Path ([Environment]::GetFolderPath('DesktopDirectory')) 'Pin.lnk'
$menu = Join-Path ([Environment]::GetFolderPath('Programs')) 'Pin\Pin.lnk'
if ($env:RUNNER_ENVIRONMENT -ne 'github-hosted' -or
    (Test-Path @((Split-Path $exe), $data, $desktop, $menu) | Where-Object { $_ })) {
    throw 'Requires a clean GitHub-hosted Windows runner.'
}

function Install-Pin($package) {
    Write-Host "Installing $package"
    $p = Start-Process msiexec.exe -ArgumentList "/i `"$package`" /qn /norestart" -PassThru -Wait
    if ($p.ExitCode -ne 0) { throw "Installing $package failed: $($p.ExitCode)" }
    Write-Host "Installed $exe $((Get-Item $exe).VersionInfo.FileVersion)"
}

function Assert-Shortcut($path, $legacy = $false) {
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw "Missing $path" }
    $link = (New-Object -ComObject WScript.Shell).CreateShortcut($path)
    if ($link.TargetPath -ne $exe -or $link.Arguments) { throw "Wrong launch command in $path" }
    $folder = (New-Object -ComObject Shell.Application).NameSpace((Split-Path $path))
    $item = $folder.ParseName((Split-Path -Leaf $path))
    $appId = $item.ExtendedProperty('System.AppUserModel.ID')
    Write-Host "$path -> $($link.TargetPath), AppUserModelID = '$appId'"
    if (!$legacy -and $appId -cne 'Sonnik.Pin') {
        throw "Missing or changed AppUserModelID in $path"
    }
}

Install-Pin $Before
$version = (Get-Item $exe).VersionInfo.FileBuildPart # Pin.exe uses 1.0.<appVersionCode>.0
$legacy = $version -eq 136 # The last release without an explicit AppUserModelID.
Assert-Shortcut $desktop $legacy
Assert-Shortcut $menu $legacy
$copy = Join-Path $env:RUNNER_TEMP 'Pin preserved.lnk'
Copy-Item -LiteralPath $menu -Destination $copy
Install-Pin $After
& "$PSScriptRoot\Test-RussianLocale.ps1" -Root (Split-Path $exe)
if ((Get-Item $exe).VersionInfo.FileBuildPart -le $version) { throw 'Pin.exe was not upgraded.' }
Assert-Shortcut $desktop
Assert-Shortcut $menu
Assert-Shortcut $copy $legacy

# Simulate a background restart by update.ps1. The preserved shortcut must show that same instance.
function Get-InstalledPin {
    Get-Process -Name Pin -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $exe }
}
try {
    Start-Process $exe -ArgumentList '--tray'
    $deadline = (Get-Date).AddSeconds(45)
    while (!(Test-Path -LiteralPath "$data\instance.lock")) {
        if ((Get-Date) -ge $deadline) { throw 'Pin did not start in the tray.' }
        Start-Sleep -Milliseconds 250
    }
    $original = @(Get-InstalledPin).Id
    Start-Process -FilePath $copy
    $deadline = (Get-Date).AddSeconds(45)
    do {
        Start-Sleep -Milliseconds 500
        $shown = Get-InstalledPin | Where-Object { $_.Id -in $original -and $_.MainWindowHandle -ne 0 }
        if ($shown) {
            Write-Host "Preserved shortcut opened the existing Pin window (PID $($shown.Id))."
            return
        }
    } while ((Get-Date) -lt $deadline)
    throw 'The preserved shortcut did not show the running copy of Pin.'
} finally {
    Get-InstalledPin | Stop-Process -Force -ErrorAction SilentlyContinue
}
