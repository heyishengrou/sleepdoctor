param(
    [Parameter(Mandatory=$true)][string]$Serial,
    [switch]$Offline,
    [switch]$SkipBuild
)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
. "$root\scripts\env.ps1"
Push-Location $root
$testInstalled=$false
try {
    if ((& adb.exe -s $Serial shell getprop ro.kernel.qemu) -ne '1') {throw 'Use a dedicated test emulator.'}
    $api=(& adb.exe -s $Serial shell getprop ro.build.version.sdk).Trim()
    if (!$SkipBuild) {
        $tasks=@('-PpowerProbe',':core:test',':app:assembleDebug',':app:assembleDebugAndroidTest',':app:lintDebug')
        if ($Offline) {$tasks+='--offline'}
        & .\gradlew.bat @tasks
        if ($LASTEXITCODE) { throw 'Power test build failed' }
    }
    $out=New-Item -ItemType Directory -Force -Path ".local\power\api$api"
    $aapt="$env:ANDROID_HOME\build-tools\36.0.0\aapt.exe"
    $apk='app\build\outputs\apk\debug\app-debug.apk'
    $test='app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk'
    foreach($file in $apk,$test) {
        $pkg=(& $aapt dump badging $file | Select-String '^package:').Line
        $name=if ($file -eq $apk) {'dev.sleepdoctor.app.lab.power'} else {'dev.sleepdoctor.app.lab.power.test'}
        if (!$pkg.Contains("name='$name'")) {throw 'Wrong test variant. Rebuild without -SkipBuild.'}
        & adb.exe -s $Serial install -r $file
        if($LASTEXITCODE) {throw "Cannot install $name"}
        if ($file -eq $test) {$testInstalled=$true}
    }
    & adb.exe -s $Serial shell input keyevent KEYCODE_WAKEUP
    & adb.exe -s $Serial shell wm dismiss-keyguard
    $raw=& adb.exe -s $Serial shell am instrument -w -r dev.sleepdoctor.app.lab.power.test/dev.sleepdoctor.app.PowerProbe
    $exit=$LASTEXITCODE
    $raw | Set-Content -LiteralPath "$out\integration.log" -Encoding utf8
    $raw | Select-Object -Last 18
    if ($exit -or !($raw -match 'INSTRUMENTATION_CODE: -1')) {throw 'Power instrumentation failed'}
    foreach ($name in 'supply','migration','curve','recovery','energy') {
        if(!($raw -match "$name=PASS")) {throw "Power check failed: $name"}
    }
    & adb.exe -s $Serial shell 'run-as dev.sleepdoctor.app.lab.power cat files/energy-sample.png > /data/local/tmp/sd-power-probe.png'
    if(!$LASTEXITCODE) { & adb.exe -s $Serial pull /data/local/tmp/sd-power-probe.png "$out\energy-sample.png" }
    Write-Output "Power checks passed on Android API $api"
} finally {
    if ($testInstalled) { & adb.exe -s $Serial uninstall dev.sleepdoctor.app.lab.power.test }
    Pop-Location
}
