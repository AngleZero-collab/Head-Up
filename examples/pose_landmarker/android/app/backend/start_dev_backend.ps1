$ErrorActionPreference = "Stop"

Push-Location $PSScriptRoot
try {
    $python = Join-Path $PSScriptRoot '.venv\Scripts\python.exe'
    if (-not (Test-Path -LiteralPath $python)) {
        $python311 = Join-Path $env:LOCALAPPDATA 'Programs\Python\Python311\python.exe'
        if (Test-Path -LiteralPath $python311) {
            & $python311 -m venv .venv
        } else {
            py -3.11 -m venv .venv
        }
        if ($LASTEXITCODE -ne 0) { throw 'Python 3.11 is required.' }
    }
    $stamp = '.venv\headup-requirements.sha256'
    $deps = (Get-FileHash -LiteralPath 'requirements.txt').Hash
    if (-not (Test-Path -LiteralPath $stamp) -or (Get-Content -LiteralPath $stamp) -ne $deps) {
        & $python -m pip install -r requirements.txt
        if ($LASTEXITCODE -ne 0) { throw 'Unable to install the backend dependencies.' }
        Set-Content -LiteralPath $stamp -Value $deps
    }
    & $python run_local.py
} finally {
    Pop-Location
}
