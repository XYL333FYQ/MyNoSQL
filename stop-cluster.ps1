$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$PidFile = Join-Path $Root '.runtime\cluster-pids.txt'
if (-not (Test-Path -LiteralPath $PidFile)) {
    Write-Host 'No cluster process record was found.'
    exit 0
}
try {
    & (Join-Path $Root 'run-cli.ps1') -Command 'checkpoint' | Out-Null
} catch {
    Write-Warning 'Master checkpoint failed; WAL recovery will be used.'
}
foreach ($processId in Get-Content -LiteralPath $PidFile) {
    Stop-Process -Id ([int]$processId) -Force -ErrorAction SilentlyContinue
}
Remove-Item -LiteralPath $PidFile -Force
Write-Host 'Cluster processes stopped.' -ForegroundColor Green
