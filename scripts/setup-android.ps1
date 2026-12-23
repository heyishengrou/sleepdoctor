[CmdletBinding(SupportsShouldProcess)]
param([switch]$WithEmulator)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\env.ps1"
$root = $env:ANDROID_HOME
$tools = Join-Path $root 'cmdline-tools\latest'
$manager = Join-Path $tools 'bin\android.exe'
$packages = @('platform-tools', 'platforms;android-36', 'build-tools;36.0.0')
$image = 'system-images;android-34;default;x86_64'
if ($WithEmulator) {
    $packages += @('emulator', $image)
}

Write-Output "SDK target: $root"
Write-Output "Packages: $($packages -join ', ')"
if (-not $PSCmdlet.ShouldProcess($root, 'Install Android SDK packages')) { return }
if (-not (Test-Path -LiteralPath $manager)) {
    if (Test-Path -LiteralPath $tools) {
        throw "Incomplete tools directory. Check existing files before continuing: $tools"
    }
    $terms = 'https://developer.android.com/studio/terms'
    if ((Read-Host "Review $terms and type AGREE if you accept the SDK terms") -cne 'AGREE') {
        throw 'The SDK terms have not been accepted. Installation cancelled.'
    }
    $archive = 'commandlinetools-win-17093898_latest.zip'
    $zip = Join-Path $env:TEMP $archive
    # Windows package, revision 24.0, pinned from Google's repository2-3.xml.
    $checksum = '967ec3b35648fec8bb5720e2745b04073767a1ce'
    & curl.exe --fail --location --retry 3 -o $zip "https://dl.google.com/android/repository/$archive"
    if ($LASTEXITCODE -ne 0 -or (Get-FileHash -LiteralPath $zip -Algorithm SHA1).Hash -ne $checksum) {
        throw 'Download failed or command-line tools checksum mismatch.'
    }
    $staging = Join-Path $env:TEMP ([Guid]::NewGuid().ToString())
    New-Item -ItemType Directory -Path $staging | Out-Null
    & tar.exe -xf $zip -C $staging
    if ($LASTEXITCODE -ne 0) { throw 'Extraction failed.' }
    New-Item -ItemType Directory -Path (Split-Path -Parent $tools) -Force | Out-Null
    Move-Item -LiteralPath (Join-Path $staging 'cmdline-tools') -Destination $tools
}
# Pass semicolon-delimited package IDs directly to the CLI, not through a batch file.
& $manager "--sdk=$root" sdk install @packages
if ($LASTEXITCODE -ne 0) { throw 'SDK installation failed.' }
foreach ($file in @('platform-tools\adb.exe','platforms\android-36\android.jar','build-tools\36.0.0\aapt2.exe')) {
    if (-not (Test-Path -LiteralPath (Join-Path $root $file))) { throw "Missing $file" }
}
if ($WithEmulator) {
    $avd = 'sleepDoctor_API_34'
    if (-not (Test-Path -LiteralPath (Join-Path $env:ANDROID_AVD_HOME "$avd.ini"))) {
        'no' | & (Join-Path $tools 'bin\avdmanager.bat') create avd -n $avd -k $image -d pixel_6
        if ($LASTEXITCODE -ne 0) { throw 'Cannot create the API 34 AVD.' }
    }
    & (Join-Path $root 'emulator\emulator.exe') -accel-check
    if ($LASTEXITCODE -ne 0) { throw 'Check Windows Hypervisor Platform support.' }
}
