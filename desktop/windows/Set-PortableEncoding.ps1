param(
    [Parameter(Mandatory)] [string] $Source,
    [Parameter(Mandatory)] [string] $Destination
)
$ErrorActionPreference = 'Stop'
# jpackage must resolve the JVM and class path before Java reads -Dfile.encoding.
# Enable UTF-8 for this process only. Leave the MSI image and the system locale alone.
$mt = Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\mt.exe" |
    Sort-Object FullName -Descending | Select-Object -First 1
if (!$mt) { throw 'Install Windows SDK (x64 mt.exe) to build the portable launcher.' }
New-Item -ItemType Directory -Force -Path (Split-Path $Destination) | Out-Null
Copy-Item -LiteralPath $Source -Destination $Destination -Force
$manifest = "$Destination.manifest"
& $mt.FullName -nologo "-inputresource:$Source;#1" "-out:$manifest"
if ($LASTEXITCODE -ne 0) { throw 'Cannot read launcher manifest.' }

$xml = New-Object System.Xml.XmlDocument
$xml.Load($manifest)
function Get-ChildElement($parent, [string] $tag, [string] $ns) {
    $child = $parent.SelectSingleNode("./*[local-name()='$tag' and namespace-uri()='$ns']")
    if ($null -eq $child) {
        $child = $xml.CreateElement($tag, $ns)
        [void] $parent.AppendChild($child)
    }
    return $child
}
$v3 = 'urn:schemas-microsoft-com:asm.v3'
$app = Get-ChildElement $xml.DocumentElement 'application' $v3
$settings = Get-ChildElement $app 'windowsSettings' $v3
$page = Get-ChildElement $settings 'activeCodePage' 'http://schemas.microsoft.com/SMI/2019/WindowsSettings'
$page.InnerText = 'UTF-8'
$xml.Save($manifest)
& $mt.FullName -nologo -manifest $manifest "-outputresource:$Destination;#1"
if ($LASTEXITCODE -ne 0) { throw 'Cannot set UTF-8 for Pin Portable.' }
