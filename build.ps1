[CmdletBinding()]
param(
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$Out = Join-Path $Root 'out'
$TestOut = Join-Path $Root 'out-test'
$Dist = Join-Path $Root 'dist'

$javac = Get-Command javac -ErrorAction Stop
$jarTool = Get-Command jar -ErrorAction Stop
$java = Get-Command java -ErrorAction Stop

foreach ($path in @($Out, $TestOut, $Dist)) {
    $full = [IO.Path]::GetFullPath($path)
    if (-not $full.StartsWith($Root + [IO.Path]::DirectorySeparatorChar,
            [StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to clean a path outside the project: $full"
    }
    if (Test-Path -LiteralPath $full) {
        Remove-Item -LiteralPath $full -Recurse -Force
    }
    New-Item -ItemType Directory -Path $full | Out-Null
}

$sources = @(Get-ChildItem -LiteralPath (Join-Path $Root 'src\main\java') -Recurse -Filter '*.java' |
    ForEach-Object FullName)
& $javac.Source --release 17 -encoding UTF-8 -d $Out $sources
if ($LASTEXITCODE -ne 0) { throw 'Main compilation failed' }

Copy-Item -Path (Join-Path $Root 'src\main\resources\*') -Destination $Out -Recurse -Force
$jarPath = Join-Path $Dist 'MyNoSQL-1.0.0.jar'
& $jarTool.Source --create --file $jarPath --main-class com.mynosql.server.Server -C $Out .
if ($LASTEXITCODE -ne 0) { throw 'Jar packaging failed' }

$standaloneTests = @(
    Join-Path $Root 'src\test\java\com\mynosql\AcceptanceSmokeTest.java'
    Join-Path $Root 'src\test\java\com\mynosql\ClusterAcceptanceTest.java'
    Join-Path $Root 'src\test\java\com\mynosql\PerformanceBenchmark.java'
)
$existingTests = @($standaloneTests | Where-Object { Test-Path -LiteralPath $_ })
if ($existingTests.Count -gt 0) {
    & $javac.Source --release 17 -encoding UTF-8 -cp $Out -d $TestOut $existingTests
    if ($LASTEXITCODE -ne 0) { throw 'Standalone test compilation failed' }
}

Write-Host "Build complete: $jarPath" -ForegroundColor Green
if (-not $SkipTests) {
    & $java.Source -cp "$TestOut;$Out" com.mynosql.AcceptanceSmokeTest $jarPath
    if ($LASTEXITCODE -ne 0) { throw 'Standalone acceptance test failed' }
    if (Test-Path (Join-Path $TestOut 'com\mynosql\ClusterAcceptanceTest.class')) {
        & $java.Source -cp "$TestOut;$Out" com.mynosql.ClusterAcceptanceTest $jarPath
        if ($LASTEXITCODE -ne 0) { throw 'Cluster acceptance test failed' }
    }
}
