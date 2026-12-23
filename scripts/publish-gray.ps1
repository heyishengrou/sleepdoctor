# Promote the exact APK tested on the emulator. No signing secrets required.
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\env.ps1"
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    $current = Get-Content -Raw -LiteralPath dist\gray\version.json | ConvertFrom-Json
    $next = Get-Content -Raw -LiteralPath dist\staged\version.json | ConvertFrom-Json
    if ($next.packageName -cne 'dev.sleepdoctor.app.gray' -or $next.versionName -cnotmatch '^[A-Za-z0-9.-]{1,48}$' -or
        $next.versionCode -le $current.versionCode -or $next.bytes -gt 100000000) {
        throw 'Invalid gray release or non-increasing versionCode.'
    }
    $file = "sleepDoctor-$($next.versionName).apk"
    $apk = "dist\staged\$file"
    $target = "dist\gray\$file"
    if (Test-Path -LiteralPath $target) {throw 'Release name already in use.'}
    if ((Get-Item $apk).Length -ne $next.bytes -or (Get-FileHash $apk).Hash -ne $next.sha256) {
        throw 'Staged release mismatch.'
    }
    $tools = "$env:ANDROID_HOME\build-tools\36.0.0"
    $cert = & "$tools\apksigner.bat" verify --print-certs $apk
    if ($LASTEXITCODE -or -not ($cert -match 'certificate SHA-256 digest: 63c0448e7760a45b44f37994cd9e8c4dca4ffcafdb1e38a159a5eafeab7dae17$')) {
        throw 'Unexpected signing identity.'
    }
    $package = & "$tools\aapt.exe" dump badging $apk | Select-String '^package:' | Select-Object -First 1
    if (!$package.Line.Contains("name='dev.sleepdoctor.app.gray' versionCode='$($next.versionCode)' versionName='$($next.versionName)'")) {
        throw 'Unexpected package metadata.'
    }
    $archive = New-Item -ItemType Directory -Force -Path 'docs\releases'
    foreach ($release in @($current,$next)) {
        $path = Join-Path $archive "$($release.versionCode).json"
        if (Test-Path -LiteralPath $path) {
            $saved = Get-Content -Raw -LiteralPath $path | ConvertFrom-Json
            if ($saved.sha256 -ne $release.sha256 -or $saved.versionName -ne $release.versionName) {
                throw 'Version history conflict.'
            }
        }
    }
    [IO.File]::Copy((Resolve-Path $apk).Path, (Join-Path $PWD $target), $false)
    if ((Get-FileHash $target).Hash -ne $next.sha256) {throw 'Copy failed verification.'}
    foreach ($release in @($current,$next)) {
        $path = Join-Path $archive "$($release.versionCode).json"
        if (!(Test-Path -LiteralPath $path)) { $release | ConvertTo-Json | Set-Content -LiteralPath $path -Encoding ascii }
    }
    $dir = (Resolve-Path 'dist\gray').Path
    $next | ConvertTo-Json | Set-Content -LiteralPath "$dir\version.next" -Encoding ascii
    [IO.File]::Replace("$dir\version.next","$dir\version.json","$dir\version.previous.json")
    Write-Output 'Release promoted. Restart the loopback server to serve the new package.'
    $next
} finally {
    Pop-Location
}
