[CmdletBinding()]
param(
    [string]$HostName = 'localhost',
    [int]$Port = 9527,
    [string]$Script = '',
    [string]$Command = ''
)

$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$Jar = Join-Path $Root 'dist\MyNoSQL-1.0.0.jar'
if (-not (Test-Path -LiteralPath $Jar)) { & (Join-Path $Root 'build.ps1') -SkipTests }
$arguments = @('-cp', $Jar, 'com.mynosql.client.Client', '--host', $HostName, '--port', [string]$Port)
if ($Script) {
    if (-not [IO.Path]::IsPathRooted($Script)) { $Script = Join-Path $Root $Script }
    $arguments += @('--file', $Script)
}
if ($Command) { $arguments += @('--command', $Command) }
& java @arguments
