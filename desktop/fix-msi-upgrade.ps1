# Removes jpackage's JpFindRelatedProducts custom action from a built MSI, so upgrades replace every older version.
#
# Why: jpackage adds JpFindRelatedProducts right after Windows Installer's own FindRelatedProducts. For this app's
# per-user install its MsiEnumRelatedProducts call fails (error 87) and it then deletes JP_UPGRADABLE_FOUND and MIGRATE,
# so RemoveExistingProducts removes nothing (or only one old version) and Add/Remove Programs keeps old entries.
# Without it, the standard FindRelatedProducts finds all older versions and RemoveExistingProducts removes them.
#
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File fix-msi-upgrade.ps1 <path to .msi>
# Fails (exit 1) if the action isn't in both sequence tables, so a jpackage change can't skip this unnoticed.
param([Parameter(Mandatory = $true)][string]$Msi)
$ErrorActionPreference = 'Stop'

$installer = New-Object -ComObject WindowsInstaller.Installer
$db = $installer.OpenDatabase($Msi, 1) # msiOpenDatabaseModeTransact

function Remove-Action([string]$table) {
    $query = "SELECT ``Action`` FROM ``$table`` WHERE ``Action``='JpFindRelatedProducts'"
    $view = $db.OpenView($query); $view.Execute()
    $found = $view.Fetch() -ne $null
    $view.Close()
    if (-not $found) { throw "JpFindRelatedProducts not found in $table of $Msi" }
    $view = $db.OpenView("DELETE FROM ``$table`` WHERE ``Action``='JpFindRelatedProducts'"); $view.Execute(); $view.Close()
    Write-Output "Removed JpFindRelatedProducts from $table"
}

try {
    Remove-Action 'InstallExecuteSequence'
    Remove-Action 'InstallUISequence'
    $db.Commit()
} catch {
    Write-Error $_
    exit 1
} finally {
    [void][System.Runtime.InteropServices.Marshal]::ReleaseComObject($db)
}
