param(
    [Parameter(Mandatory)][string]$Msi,
    [Parameter(Mandatory)][ValidatePattern('^[A-Za-z0-9.]+$')][string]$AppId
)
$ErrorActionPreference = 'Stop'

# Build time only. Use Windows Installer's own shortcut properties, never edit users' pins.
$installer = New-Object -ComObject WindowsInstaller.Installer
$db = $installer.OpenDatabase($Msi, 1) # transact
$view = $db.OpenView('SELECT `Shortcut`, `Target`, `Arguments`, `WkDir` FROM `Shortcut` WHERE `Name` = ''Pin''')
$view.Execute()
$keys = @()
while ($row = $view.Fetch()) {
    # A regular link to the installed file, independent of ProductCode and tray startup.
    if ($row.StringData(2) -notmatch '^\[#[a-zA-Z0-9_.]+\]$' -or
        $row.StringData(3) -or $row.StringData(4) -ne 'INSTALLDIR') {
        throw 'Pin must have a direct launcher shortcut with no arguments.'
    }
    $keys += $row.StringData(1)
}
$view.Close()
if ($keys.Count -ne 2) { throw 'Expected desktop and Start menu shortcuts for Pin.' }

$create = $db.OpenView('CREATE TABLE `MsiShortcutProperty` (`MsiShortcutProperty` CHAR(72) NOT NULL, `Shortcut_` CHAR(72) NOT NULL, `PropertyKey` CHAR(0) NOT NULL, `PropVariantValue` CHAR(0) NOT NULL PRIMARY KEY `MsiShortcutProperty`)')
$create.Execute()
$create.Close()
$insert = $db.OpenView('INSERT INTO `MsiShortcutProperty` (`MsiShortcutProperty`, `Shortcut_`, `PropertyKey`, `PropVariantValue`) VALUES (?, ?, ?, ?)')
foreach ($key in $keys) {
    $record = $installer.CreateRecord(4)
    $record.StringData(1) = "AppId_$key"
    $record.StringData(2) = $key
    $record.StringData(3) = 'System.AppUserModel.ID'
    $record.StringData(4) = $AppId
    $insert.Execute($record)
    $insert.Close()
}
$db.Commit()
