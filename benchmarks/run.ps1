param(
    [Parameter(Mandatory=$true)][string]$Serial,
    [switch]$Offline
)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
. "$root\scripts\env.ps1"
Push-Location $root
$testInstalled=$false
try {
    if ((& adb.exe -s $Serial shell getprop ro.kernel.qemu) -ne '1') {throw 'Requires a dedicated emulator'}
    & "$PSScriptRoot\prepare.ps1" -Offline:$Offline
    $argsForGradle=@('-PcedLab',':core:test',':app:assembleDebug',':app:assembleDebugAndroidTest',':app:lintDebug')
    if ($Offline) { $argsForGradle+='--offline' }
    & .\gradlew.bat @argsForGradle
    if ($LASTEXITCODE) { throw 'Build, unit tests or lint failed' }
    $lab='app\build\outputs\apk\debug\app-debug.apk'
    $test='app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk'
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $z=[IO.Compression.ZipFile]::OpenRead((Resolve-Path $lab).Path)
    try {
        if ($z.Entries.FullName -match '^assets/(ab/|.*\.pcm$)') {throw 'Test audio in lab package'}
        foreach($model in 'ced-tiny.onnx','yamnet.tflite'){
            if (-not $z.GetEntry("assets/$model")) {throw "Missing model $model"}
        }
    } finally { $z.Dispose() }
    $out=New-Item -ItemType Directory -Path '.local\audio-ab\results' -Force
    Copy-Item -LiteralPath $lab -Destination "$out\sleepDoctor-CED-lab.apk"
    foreach ($apk in $lab,$test) {
        & adb.exe -s $Serial install -r $apk
        if ($LASTEXITCODE) {throw "Cannot install $apk"}
        if ($apk -eq $test) { $testInstalled=$true }
    }
    $header = 'order,id,engine,samples,snore,voice,cough,inferences,windows,cpu_us,wall_us'
    $lines = @($header)
    $baseline=@{}
    $cases=Get-Content -LiteralPath '.local\audio-ab\fixtures\ab\cases.txt'
    $cases+=@('oldman_low','talk_low')
    foreach ($order in 'AB','BA') {
        $raw=& adb.exe -s $Serial shell am instrument -w -r -e order $order dev.sleepdoctor.app.lab.ced.test/dev.sleepdoctor.app.AudioComparison
        $rc=$LASTEXITCODE
        $raw | Set-Content -LiteralPath "$out\$order.log" -Encoding utf8
        if ($rc -or -not ($raw -match 'comparison=PASS') -or -not ($raw -match 'history=PASS') -or
            -not ($raw -match 'playback=PASS') -or -not ($raw -match 'INSTRUMENTATION_CODE: -1')) {
            $raw | Select-Object -Last 16
            throw "Paired replay failed: $order"
        }
        $seen=@{}
        foreach ($line in $raw) {
            if ($line -notmatch '^INSTRUMENTATION_STATUS: pair=(.+)$') { continue }
            $record=$Matches[1].Trim()
            $v=$record.Split(',')
            $key=$v[0]+':'+$v[1]
            if ($v.Count -ne 10 -or $v[0] -notin $cases -or $v[1] -notin @('A','B') -or $seen.ContainsKey($key)) {
                throw "Invalid result $record"
            }
            $seen[$key]=$true
            $fixed=$v[0..7] -join ','
            if ($order -eq 'AB') {$baseline[$key]=$fixed}
            elseif ($baseline[$key] -ne $fixed) {throw "Inconsistent counts $key"}
            $lines+="$order,$record"
        }
        if ($seen.Count -ne 2*$cases.Count) {throw 'Incomplete A/B pairs'}
        Write-Output "$order replay passed: $($seen.Count) rows"
    }
    $lines | Set-Content -LiteralPath "$out\pairs.csv" -Encoding ascii
    $data = $lines | ConvertFrom-Csv
    foreach($row in $data) {
        if ($row.id -in @('oldman','tongue','human','mixed') -and [int]$row.snore -lt 1) {throw "Snore regression: $($row.id) $($row.engine)"}
        if ($row.id -eq 'talk' -and [int]$row.voice -lt 1) {throw "Speech regression: $($row.engine)"}
        if ($row.id -in @('rain','rooster','gasp','app_rain','app_waves','silence') -and
            ([int]$row.snore + [int]$row.voice) -ne 0) {throw "Control regression: $($row.id)"}
    }
    $data | Where-Object order -eq AB | Format-Table id,engine,snore,voice,cough,inferences,windows
    Write-Output "Results: $out\pairs.csv"
} finally {
    if ($testInstalled) {
        & adb.exe -s $Serial uninstall dev.sleepdoctor.app.lab.ced.test
        if ($LASTEXITCODE) { Write-Warning 'Could not remove the test package containing the replay audio.' }
    }
    Pop-Location
}
