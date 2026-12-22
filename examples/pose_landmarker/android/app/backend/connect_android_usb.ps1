$ErrorActionPreference = 'Stop'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
if (-not (Test-Path -LiteralPath $adb)) {
    $adb = (Get-Command adb.exe).Source
}
$healthUrl = 'http://127.0.0.1:8000/health'
try {
    $health = Invoke-RestMethod -Uri $healthUrl -TimeoutSec 3 -ErrorAction Stop
} catch {
    $python = Join-Path $PSScriptRoot '.venv\Scripts\python.exe'
    if (-not (Test-Path -LiteralPath $python)) {
        throw 'Run start_dev_backend.ps1 once to prepare this computer.'
    }
    $server = Start-Process -FilePath $python -ArgumentList 'run_local.py' -WorkingDirectory $PSScriptRoot -WindowStyle Hidden -PassThru
    for ($attempt = 0; $attempt -lt 20; $attempt++) {
        Start-Sleep -Milliseconds 500
        if ($server.HasExited) { throw 'Head Up server did not start.' }
        try {
            $health = Invoke-RestMethod -Uri $healthUrl -TimeoutSec 2 -ErrorAction Stop
            break
        } catch { continue }
    }
}
if ($health.status -ne 'ok') { throw 'Start the Head Up backend first.' }
& $adb -d reverse tcp:8000 tcp:8000
if ($LASTEXITCODE -ne 0) { throw 'Connect one phone and approve USB debugging.' }
Write-Output 'Head Up is connected over USB. Reconnect after unplugging your phone.'
