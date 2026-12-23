param([Parameter(Mandatory=$true)][string]$Serial)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\env.ps1"
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    if ((& adb.exe -s $Serial shell getprop ro.kernel.qemu) -ne '1') { throw 'Requires an emulator.' }
    Add-Type -AssemblyName System.Speech
    $synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
    $fmt = [System.Speech.AudioFormat.SpeechAudioFormatInfo]::new(16000,
        [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen,
        [System.Speech.AudioFormat.AudioChannel]::Mono)
    $folder = New-Item -ItemType Directory -Force 'app\src\androidTest\assets'
    $file = Join-Path $folder.FullName 'probe.pcm'
    $stream = [System.IO.File]::Create($file)
    try {
        $synth.SelectVoice('Microsoft Zira Desktop')
        $synth.SetOutputToAudioStream($stream,$fmt)
        $synth.Speak('Hello. This is a test of the sleep monitor. The moon is shining over the lake. Please remember to check the weather tomorrow morning.')
    } finally {
        $synth.Dispose()
        $stream.Dispose()
    }
    & .\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
    if ($LASTEXITCODE -ne 0) { throw 'Test build failed' }
    foreach ($apk in @('debug\app-debug.apk','androidTest\debug\app-debug-androidTest.apk')) {
        & adb.exe -s $Serial install -r "app\build\outputs\apk\$apk"
        if ($LASTEXITCODE -ne 0) { throw 'Probe installation failed' }
    }
    $result = & adb.exe -s $Serial shell am instrument -w dev.sleepdoctor.app.lab.test/dev.sleepdoctor.app.ModelProbe
    $result
    if (-not ($result -match 'probe=PASS')) { throw 'Inference failed' }
} finally {
    Pop-Location
}
