$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$Jar = Join-Path $Root 'dist\MyNoSQL-1.0.0.jar'
$Config = Join-Path $Root 'config\cluster-demo.conf'
$Runtime = Join-Path $Root '.runtime'
if (-not (Test-Path -LiteralPath $Jar)) { & (Join-Path $Root 'build.ps1') -SkipTests }
New-Item -ItemType Directory -Force -Path $Runtime | Out-Null

$nodes = @(
    @{ Role = 'slave'; Port = 9528; Data = 'cluster-data\slave1' },
    @{ Role = 'slave'; Port = 9529; Data = 'cluster-data\slave2' },
    @{ Role = 'master'; Port = 9527; Data = 'cluster-data\master' }
)
$processes = @()
foreach ($node in $nodes) {
    $dataDir = Join-Path $Root $node.Data
    $arguments = @("-Dmynosql.data.dir=$dataDir", '-jar', $Jar,
        '--role', $node.Role, '--port', [string]$node.Port)
    if ($node.Role -eq 'master') { $arguments += @('--config', $Config) }
    $processes += Start-Process -FilePath (Get-Command java).Source -ArgumentList $arguments `
        -WorkingDirectory $Root -PassThru
    Start-Sleep -Milliseconds 350
}
$processes.Id | Set-Content -LiteralPath (Join-Path $Runtime 'cluster-pids.txt') -Encoding ASCII
Write-Host 'Cluster started: Master 9527, Slave 9528, Slave 9529' -ForegroundColor Green
Write-Host 'Run .\stop-cluster.ps1 to stop all nodes.'
