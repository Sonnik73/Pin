param([int]$AppPid, [string]$Msi, [string]$Exe, [string]$Result, [string]$Log, [int]$InTray, [string]$Digest)
# Pin update helper. Pin starts it just before it closes: wait until the old copy is gone,
# install the new version quietly, save the msiexec exit code, then start Pin again.
# ASCII only: Windows PowerShell reads a script in the system code page.
function Note($text) { Add-Content -Path $Log -Value ((Get-Date -Format "s") + " " + $text) }

Note "waiting for pid $AppPid"
# The Java inside Pin ($AppPid) and anything else started from the same Pin.exe: none of them may hold the folder.
$name = [IO.Path]::GetFileNameWithoutExtension($Exe)
$deadline = (Get-Date).AddSeconds(30)
$mine = $null
$others = @()
while ((Get-Date) -lt $deadline) {
    $mine = Get-Process -Id $AppPid -ErrorAction SilentlyContinue
    $others = @(Get-Process -Name $name -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $Exe })
    if (-not $mine -and $others.Count -eq 0) { break }
    Start-Sleep -Milliseconds 500
}
if ($mine -or $others.Count -gt 0) {
    # The old copy still holds its own files: installing over them would fail.
    Note "Pin is still running ($(@($mine).Count) + $($others.Count)), update cancelled"
    Set-Content -Path $Result -Value -3 -Encoding ASCII
    exit
}

# The installer was verified against the GitHub digest when it was downloaded. Verify it once more right before
# msiexec: nothing may change the file between the two checks (corruption, quarantine, another program).
# $Digest is the lowercase sha256 from GitHub; PowerShell compares text without regard to case.
if ($Digest) {
    $actual = "none"
    try { $actual = (Get-FileHash -LiteralPath $Msi -Algorithm SHA256).Hash } catch { $actual = "none" }
    if ($actual -ne $Digest) {
        Note "installer digest mismatch (expected $Digest, got $actual), update cancelled"
        Set-Content -Path $Result -Value -4 -Encoding ASCII
        if (Test-Path -Path $Exe) { Start-Process -FilePath $Exe }
        Remove-Item -LiteralPath $PSCommandPath -ErrorAction SilentlyContinue
        exit
    }
    Note "installer digest ok"
}

$code = -2
for ($attempt = 1; $attempt -le 3; $attempt++) {
    try {
        $msiexec = Join-Path $env:SystemRoot "System32\msiexec.exe"
        $p = Start-Process -FilePath $msiexec -ArgumentList @("/i", ('"' + $Msi + '"'), "/qn", "/norestart") -Wait -PassThru
        $code = $p.ExitCode
    } catch { $code = -2 }
    Note "msiexec exit code $code (attempt $attempt)"
    # 1618: another installation is running - give it time and try again.
    if ($code -ne 1618) { break }
    Start-Sleep -Seconds 20
}
Set-Content -Path $Result -Value $code -Encoding ASCII

if (Test-Path -Path $Exe) {
    if ($InTray -eq 1) { Start-Process -FilePath $Exe -ArgumentList "--tray" } else { Start-Process -FilePath $Exe }
    Note "started $Exe"
} else {
    Note "not found: $Exe"
}
Remove-Item -LiteralPath $PSCommandPath -ErrorAction SilentlyContinue
