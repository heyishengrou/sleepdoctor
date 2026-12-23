param([switch]$Offline)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$dir=New-Item -Force -ItemType Directory (Join-Path $root '.local\audio-ab')
$cache=New-Item -Force -ItemType Directory (Join-Path $dir 'sources')
$assets=New-Item -Force -ItemType Directory (Join-Path $dir 'fixtures\ab')
$rows=Import-Csv -LiteralPath "$PSScriptRoot\sources.csv"
$baseline=@{
    'assets\yamnet.tflite'='4D8B4A53282DC83EF04E3E7DBC4FBC98082E34E44ED798E16C3A0CDD4C584FAF'
    'res\raw\rain.ogg'='4FCD4C51DB08CE8499C42EA0B2788D1E91167CB876FD3CD8A15D5AAA9EEB2699'
    'res\raw\waves.ogg'='CE8A51C20D6C6ABF08351DA170D152ABB000A1E51602079B4F805B4B6372B8A0'
}
foreach($file in $baseline.Keys) {
    if ((Get-FileHash -LiteralPath "$root\app\src\main\$file").Hash -ne $baseline[$file]) {
        throw "Changed local baseline: $file"
    }
}
$ids=@()
foreach($row in $rows){
    if ($row.group -eq 'model'){
        $model=Join-Path $root 'app\src\cedLab\assets\ced-tiny.onnx'
        if ((Get-FileHash -LiteralPath $model).Hash -ne $row.sha256) {throw 'Changed CED model'}
        continue
    }
    $path=Join-Path $cache $row.file
    if (-not (Test-Path -LiteralPath $path)){
        if ($Offline) {throw "Missing $path"}
        & curl.exe -fsSL --retry 3 --max-time 100 $row.url -o "$path.part"
        if ($LASTEXITCODE) {throw "Download failed: $($row.id)"}
        if ((Get-FileHash "$path.part").Hash -ne $row.sha256) {throw "Changed source $($row.id)"}
        Move-Item -LiteralPath "$path.part" -Destination $path
    }
    if ((Get-FileHash $path).Hash -ne $row.sha256) {throw "Checksum mismatch $path"}
    $ids += $row.id
    $output=Join-Path $assets "$($row.id).pcm"
    & ffmpeg.exe -nostdin -v error -y -i $path -map 0:a:0 -vn -ac 1 -ar 16000 -f s16le $output
    if ($LASTEXITCODE -or (Get-Item $output).Length -lt 96000) {throw "Decode failed: $path"}
}
foreach ($id in 'waves','rain') {
    $source=Join-Path $root "app\src\main\res\raw\$id.ogg"
    $ids += "app_$id"
    & ffmpeg.exe -nostdin -v error -y -i $source -ac 1 -ar 16000 -f s16le (Join-Path $assets "app_$id.pcm")
    if ($LASTEXITCODE) {throw "Decode failed: $source"}
}
[System.IO.File]::WriteAllBytes((Join-Path $assets 'silence.pcm'),[byte[]]::new(320000))
$ids += 'silence'
$ids | Set-Content -LiteralPath (Join-Path $assets 'cases.txt') -Encoding ascii
Write-Output "Prepared $($ids.Count) paired PCM inputs. The source files and PCM stay under .local."
