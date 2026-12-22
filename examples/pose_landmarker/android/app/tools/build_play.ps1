# Build only the Google Play offline edition. Run on Windows as the owner of the upload key.
[CmdletBinding()]
param([switch]$InitializeKey, [switch]$Offline)
$ErrorActionPreference = "Stop"
if ($env:OS -ne 'Windows_NT') { throw "This signing script uses Windows user encryption (DPAPI)." }
$directory = Join-Path $env:USERPROFILE '.android\headup-signing'
$store = Join-Path $directory 'headup-upload.p12'
$protected = Join-Path $directory 'upload.dpapi'
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr' }
$keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
if (-not (Test-Path -LiteralPath $keytool)) { throw 'Set JAVA_HOME to your Android Studio JBR.' }
if ($InitializeKey) {
    if (Test-Path -LiteralPath $directory) { throw 'Key directory already exists. Do not overwrite an existing upload key.' }
    $null = New-Item -ItemType Directory -Path $directory
    $acl = Get-Acl -LiteralPath $directory
    $acl.SetAccessRuleProtection($true, $false)
    $acl.AddAccessRule([System.Security.AccessControl.FileSystemAccessRule]::new(
        [System.Security.Principal.WindowsIdentity]::GetCurrent().User, 'FullControl',
        'ContainerInherit, ObjectInherit', 'None', 'Allow'))
    Set-Acl -LiteralPath $directory -AclObject $acl
    $bytes = New-Object byte[] 36
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    $secure = ConvertTo-SecureString -String ([Convert]::ToBase64String($bytes)) -AsPlainText -Force
    [Array]::Clear($bytes, 0, $bytes.Length)
    ConvertFrom-SecureString $secure | Set-Content -LiteralPath $protected -Encoding ASCII
} elseif (-not ((Test-Path -LiteralPath $protected) -and (Test-Path -LiteralPath $store))) {
    throw 'Missing upload key. Restore the original. Only use -InitializeKey for a new app.'
}
$secure = ConvertTo-SecureString (Get-Content -LiteralPath $protected -Raw).Trim()
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $env:HEADUP_UPLOAD_STORE = $store
    $env:HEADUP_UPLOAD_PASSWORD = [System.Net.NetworkCredential]::new('', $secure).Password
    if ($InitializeKey) {
        & $keytool -genkeypair -storetype PKCS12 -keystore $store -alias headup-upload -keyalg RSA -keysize 3072 -validity 10950 -dname 'CN=Head Up Android Upload' -storepass:env HEADUP_UPLOAD_PASSWORD
        if ($LASTEXITCODE) { throw 'Upload key generation failed.' }
    }
    & $keytool -exportcert -rfc -keystore $store -alias headup-upload -storepass:env HEADUP_UPLOAD_PASSWORD -file (Join-Path $directory 'upload-public.pem')
    if ($LASTEXITCODE) { throw 'Cannot read the upload certificate.' }
    $tasks = @(':app:bundleRelease', ':app:assembleRelease', '-PheadupPlayOffline=true', '--no-configuration-cache', '--console=plain', '--max-workers=3')
    if ($Offline) { $tasks += '--offline' }
    & ..\gradlew.bat @tasks
    if ($LASTEXITCODE) { throw 'Android release build failed.' }
} finally {
    Remove-Item Env:\HEADUP_UPLOAD_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:\HEADUP_UPLOAD_STORE -ErrorAction SilentlyContinue
    $secure.Dispose()
    Pop-Location
}
