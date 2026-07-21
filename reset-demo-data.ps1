[CmdletBinding()]
param([switch]$Force)

$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$targets = @(
    (Join-Path $Root 'demo-data'),
    (Join-Path $Root 'cluster-data')
)
if (-not $Force) {
    $answer = Read-Host 'Back up and reset demo data? Type YES to continue'
    if ($answer -ne 'YES') { exit 0 }
}
$backup = Join-Path $Root ('backups\demo-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
foreach ($target in $targets) {
    $full = [IO.Path]::GetFullPath($target)
    if (-not $full.StartsWith($Root + [IO.Path]::DirectorySeparatorChar,
            [StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to modify a path outside the project: $full"
    }
    if (Test-Path -LiteralPath $full) {
        New-Item -ItemType Directory -Force -Path $backup | Out-Null
        Copy-Item -LiteralPath $full -Destination $backup -Recurse -Force
        Remove-Item -LiteralPath $full -Recurse -Force
    }
}
Write-Host "Demo data reset. Backup: $backup" -ForegroundColor Green
