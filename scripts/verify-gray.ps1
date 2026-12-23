# Validate the running loopback page, manifest, served APK and archived identity.
$ErrorActionPreference='Stop'
. "$PSScriptRoot\env.ps1"
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    $base='http://127.0.0.1:18435'
    $local=Get-Content -LiteralPath 'dist\gray\version.json' -Raw | ConvertFrom-Json
    if ($local.versionCode -isnot [int] -and $local.versionCode -isnot [long]) { throw 'Bad versionCode' }
    if ($local.packageName -cne 'dev.sleepdoctor.app.gray' -or $local.versionCode -le 0 -or
        $local.versionName -cnotmatch '^[A-Za-z0-9.-]{1,48}$' -or $local.sha256 -cnotmatch '^[0-9a-f]{64}$' -or
        $local.bytes -lt 1 -or $local.bytes -gt 100000000) { throw 'Unexpected release metadata' }
    $archive=Get-Content -LiteralPath "docs\releases\$($local.versionCode).json" -Raw | ConvertFrom-Json
    $out=New-Item -ItemType Directory -Force -Path '.local\verified'
    $options=@('--fail','--silent','--show-error','--noproxy','*','--max-time','60','--proto','=http')
    foreach ($request in @(@('/','page.html'),@('/version.json','version.json'),@('/sleepDoctor.apk','sleepDoctor.apk'))) {
        $file=Join-Path $out.FullName $request[1]
        $size=if ($request[0] -eq '/sleepDoctor.apk') {$local.bytes} else {65536}
        $code= & curl.exe @options --max-filesize $size --output $file --write-out '%{http_code}' "$base$($request[0])"
        if ($LASTEXITCODE -or $code -ne '200') { throw "Cannot fetch $($request[0])" }
    }
    $html=Get-Content -LiteralPath "$out\page.html" -Encoding UTF8 -Raw
    if (!$html.Contains($local.versionName) -or !$html.Contains(" $($local.versionCode) ") -or
        !$html.Contains($local.sha256) -or !$html.Contains('href="/sleepDoctor.apk"')) { throw 'Landing page mismatch' }
    $served=Get-Content -LiteralPath "$out\version.json" -Raw | ConvertFrom-Json
    foreach ($key in 'packageName','versionName','versionCode','bytes','sha256') {
        if ($archive.$key -cne $local.$key -or $served.$key -cne $local.$key) {throw "Manifest mismatch: $key"}
    }
    $apk=Join-Path $out.FullName 'sleepDoctor.apk'
    foreach($path in $apk,"dist\gray\sleepDoctor-$($local.versionName).apk"){
        if((Get-Item -LiteralPath $path).Length -ne $local.bytes -or (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ne $local.sha256) {
            throw "APK integrity failure: $path"
        }
    }
    $tools="$env:ANDROID_HOME\build-tools\36.0.0"
    $cert=& "$tools\apksigner.bat" verify --print-certs $apk
    if($LASTEXITCODE -or !($cert -match 'certificate SHA-256 digest: 63c0448e7760a45b44f37994cd9e8c4dca4ffcafdb1e38a159a5eafeab7dae17$')){
        throw 'Unexpected signing identity'
    }
    $package=(& "$tools\aapt.exe" dump badging $apk | Select-String '^package:').Line
    if ($LASTEXITCODE -or !$package.Contains("name='$($local.packageName)' versionCode='$($local.versionCode)' versionName='$($local.versionName)'")) {
        throw 'Android package mismatch'
    }
    Write-Output "PASS $base page, manifest, archive, APK and signature"
    $served | Format-List
} finally {
    Pop-Location
}
