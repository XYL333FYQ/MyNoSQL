$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$Jar = Join-Path $Root 'dist\MyNoSQL-1.0.0.jar'
if (-not (Test-Path -LiteralPath $Jar)) { & (Join-Path $Root 'build.ps1') -SkipTests }
$DataDir = Join-Path $Root 'demo-data\standalone'
$server = $null
try {
    $server = Start-Process -FilePath (Get-Command java).Source -ArgumentList @(
        "-Dmynosql.data.dir=$DataDir", '-jar', $Jar, '--role', 'master', '--port', '9527'
    ) -WorkingDirectory $Root -WindowStyle Hidden -PassThru
    $ready = $false
    for ($attempt = 0; $attempt -lt 50; $attempt++) {
        try {
            $probe = [Net.Sockets.TcpClient]::new('127.0.0.1', 9527)
            $probe.Dispose()
            $ready = $true
            break
        } catch {
            Start-Sleep -Milliseconds 100
        }
    }
    if (-not $ready) { throw 'Server did not start on port 9527' }
    Start-Process -FilePath (Get-Command javaw).Source -ArgumentList @(
        '-cp', $Jar, 'com.mynosql.gui.DatabaseGUI'
    ) -WorkingDirectory $Root -Wait
} finally {
    if ($server -and -not $server.HasExited) {
        & (Join-Path $Root 'run-cli.ps1') -Command 'checkpoint' | Out-Null
        Stop-Process -Id $server.Id -Force -ErrorAction SilentlyContinue
    }
}
