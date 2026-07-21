[CmdletBinding()]
param(
    [ValidateSet('master', 'slave')]
    [string]$Role = 'master',
    [int]$Port = 9527,
    [string]$DataDir = 'demo-data\standalone',
    [string]$Config = ''
)

$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$Jar = Join-Path $Root 'dist\MyNoSQL-1.0.0.jar'
if (-not (Test-Path -LiteralPath $Jar)) {
    & (Join-Path $Root 'build.ps1') -SkipTests
}
if (-not [IO.Path]::IsPathRooted($DataDir)) { $DataDir = Join-Path $Root $DataDir }

$javaArgs = @("-Dmynosql.data.dir=$DataDir", '-jar', $Jar,
    '--role', $Role, '--port', [string]$Port)
if ($Config) {
    if (-not [IO.Path]::IsPathRooted($Config)) { $Config = Join-Path $Root $Config }
    $javaArgs += @('--config', $Config)
}

Write-Host "MyNoSQL $Role is running on port $Port. Press Ctrl+C to stop." -ForegroundColor Cyan
& java @javaArgs
