# Dot-source to set paths only for the current PowerShell process.
$env:ANDROID_HOME = if ($env:SLEEPDOCTOR_SDK) { $env:SLEEPDOCTOR_SDK } else { 'D:\ProgramFiles\Android\Sdk' }
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
if (-not $env:ANDROID_ADB_SERVER_PORT) { $env:ANDROID_ADB_SERVER_PORT = '5041' }
$env:ANDROID_USER_HOME = 'D:\Appdata\sleepDoctor\android'
$env:ANDROID_AVD_HOME = Join-Path $env:ANDROID_USER_HOME 'avd'
$env:GRADLE_USER_HOME = 'D:\Appdata\sleepDoctor\gradle'
$env:TEMP = 'D:\temp\sleepDoctor-init'
$env:TMP = $env:TEMP
foreach ($directory in @($env:ANDROID_AVD_HOME, $env:GRADLE_USER_HOME, $env:TEMP)) {
    New-Item -ItemType Directory -Force -Path $directory | Out-Null
}
$env:Path = "$env:ANDROID_HOME\platform-tools;$env:ANDROID_HOME\cmdline-tools\latest\bin;$env:ANDROID_HOME\emulator;$env:Path"
