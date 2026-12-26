param([Parameter(Mandatory)][string]$Root)
$ErrorActionPreference = 'Stop'

# The build JDK used by unit tests has more locales than the runtime shipped with Pin.
$modules = Join-Path $Root 'runtime\lib\modules'
$dates = & "$env:JAVA_HOME\bin\jimage.exe" list --include 'regex:.*FormatData_ru[.]class' $modules
if ($LASTEXITCODE -ne 0 -or !($dates -match 'cldr[/\\]ext[/\\]FormatData_ru\.class')) {
    throw "Russian calendar data missing from $modules"
}
Write-Host "Russian calendar data OK: $modules"
