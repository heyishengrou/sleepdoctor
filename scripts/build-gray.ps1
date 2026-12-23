param(
    [Parameter(Mandatory=$true)][ValidateRange(1,2100000000)][int]$Code,
    [Parameter(Mandatory=$true)][ValidatePattern('^[A-Za-z0-9.-]{1,48}$')][string]$Name,
    [switch]$StageOnly
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\env.ps1"
Push-Location (Split-Path -Parent $PSScriptRoot)
$keys = 'D:\Appdata\sleepDoctor\signing'
$secret = Join-Path $keys 'gray.dpapi'
$env:SD_KEYSTORE = Join-Path $keys 'gray.p12'
try {
    $published = 'dist\gray\version.json'
    if (Test-Path -LiteralPath $published) {
        $current = Get-Content -Raw -LiteralPath $published | ConvertFrom-Json
        if ($Code -le $current.versionCode -or (Test-Path -LiteralPath "dist\gray\sleepDoctor-$Name.apk")) {
            throw 'Use an increasing versionCode and an unused release name.'
        }
        if (-not (Test-Path $env:SD_KEYSTORE)) { throw 'Restore the original gray signing key before upgrading.' }
    }
    if ((Test-Path $secret) -and (Test-Path $env:SD_KEYSTORE)) {
        $protected = Get-Content -LiteralPath $secret | ConvertTo-SecureString
        $env:SD_SIGN_PASS = [System.Net.NetworkCredential]::new('', $protected).Password
    } else { throw 'Restore the original key and matching DPAPI file.' }

    & .\gradlew.bat :core:test :app:assembleGray :app:lintGray "-PgrayCode=$Code" "-PgrayName=$Name"
    if ($LASTEXITCODE -ne 0) { throw 'Build or lint failed' }
    $apk = 'app\build\outputs\apk\gray\app-gray.apk'
    $cert = & "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --print-certs $apk
    if ($LASTEXITCODE -ne 0) { throw 'Signature failed' }
    if (-not ($cert -match 'certificate SHA-256 digest: 63c0448e7760a45b44f37994cd9e8c4dca4ffcafdb1e38a159a5eafeab7dae17$')) {
        throw 'Unexpected gray signing identity.'
    }
    if ((Get-Item $apk).Length -gt 100000000) {throw 'APK exceeds the gray updater limit.'}
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path $apk).Path)
    try {
        if ($zip.Entries.FullName -match '^assets/(ab/|.*\.(pcm|wav|oga|ogv)$)') {throw 'Test audio in APK'}
        foreach ($asset in 'yamnet.tflite','ced-tiny.onnx','ONNX-LICENSE.txt','NOTICE-CED.txt','Apache-2.0.txt') {
            if (!$zip.GetEntry("assets/$asset")) {throw "Missing asset $asset"}
        }
    } finally { $zip.Dispose() }
    $package = & "$env:ANDROID_HOME\build-tools\36.0.0\aapt.exe" dump badging $apk | Select-String '^package:' | Select-Object -First 1
    if (-not $package.Line.Contains("name='dev.sleepdoctor.app.gray' versionCode='$Code' versionName='$Name'")) { throw 'Unexpected APK metadata' }
    $dir = 'dist\staged'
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
    if (!$StageOnly) { & "$PSScriptRoot\publish-gray.ps1" }
} finally {
    Remove-Item Env:SD_SIGN_PASS,Env:SD_KEYSTORE -ErrorAction SilentlyContinue
    Pop-Location
}
