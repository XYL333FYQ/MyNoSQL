$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$Jar = Join-Path $Root 'dist\MyNoSQL-1.0.0.jar'
if (-not (Test-Path -LiteralPath $Jar)) { & (Join-Path $Root 'build.ps1') -SkipTests }
& javaw -cp $Jar com.mynosql.gui.DatabaseGUI
