param(
    [ValidateRange(1,2100000000)][int]$Code = 3,
    [ValidatePattern('^[A-Za-z0-9.-]{1,48}$')][string]$Name = '0.2.0-gray.1',
    [switch]$StageOnly
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\env.ps1"
Push-Location (Split-Path -Parent $PSScriptRoot)
$keys = 'D:\Appdata\sleepDoctor\signing'
$secret = Join-Path $keys 'gray.dpapi'
$env:SD_KEYSTORE = Join-Path $keys 'gray.p12'
try {
    New-Item -Path $keys -ItemType Directory -Force | Out-Null
    if (-not (Test-Path $secret) -and -not (Test-Path $env:SD_KEYSTORE)) {
        $bytes = New-Object byte[] 32
        $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
        $rng.GetBytes($bytes)
        $rng.Dispose()
        $env:SD_SIGN_PASS = [Convert]::ToBase64String($bytes)
        $protected = ConvertTo-SecureString -String $env:SD_SIGN_PASS -AsPlainText -Force
        $protected | ConvertFrom-SecureString | Set-Content -LiteralPath $secret -Encoding ascii
        & keytool.exe -genkeypair -alias sleepdoctor-gray -keystore $env:SD_KEYSTORE -storetype PKCS12 -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=sleepDoctor Gray' -storepass:env SD_SIGN_PASS
        if ($LASTEXITCODE -ne 0) { throw 'Key creation failed. Inspect the signing directory.' }
    } elseif ((Test-Path $secret) -and (Test-Path $env:SD_KEYSTORE)) {
        $protected = Get-Content -LiteralPath $secret | ConvertTo-SecureString
        $env:SD_SIGN_PASS = [System.Net.NetworkCredential]::new('', $protected).Password
    } else { throw 'Restore the original key and matching DPAPI file.' }

    & .\gradlew.bat :core:test :app:assembleGray :app:lintGray "-PgrayCode=$Code" "-PgrayName=$Name"
    if ($LASTEXITCODE -ne 0) { throw 'Build or lint failed' }
    $apk = 'app\build\outputs\apk\gray\app-gray.apk'
    & "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --print-certs $apk
    if ($LASTEXITCODE -ne 0) { throw 'Signature failed' }
    $package = & "$env:ANDROID_HOME\build-tools\36.0.0\aapt.exe" dump badging $apk | Select-String '^package:' | Select-Object -First 1
    if (-not $package.Line.Contains("name='dev.sleepdoctor.app.gray' versionCode='$Code' versionName='$Name'")) { throw 'Unexpected APK metadata' }
    $dir = if ($StageOnly) {'dist\staged'} else {'dist\gray'}
    New-Item -Path $dir -ItemType Directory -Force | Out-Null
    $target = Join-Path $dir "sleepDoctor-$Name.apk"
    Copy-Item -LiteralPath $apk -Destination $target
    $metadata = [ordered]@{
        packageName = 'dev.sleepdoctor.app.gray'
        versionName = $Name
        versionCode = $Code
        bytes = (Get-Item $target).Length
        sha256 = (Get-FileHash $target -Algorithm SHA256).Hash.ToLowerInvariant()
    }
    $metadata | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $dir 'version.json') -Encoding ascii
    $metadata
} finally {
    Remove-Item Env:SD_SIGN_PASS,Env:SD_KEYSTORE -ErrorAction SilentlyContinue
    Pop-Location
}
