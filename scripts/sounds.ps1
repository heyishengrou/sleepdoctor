# Generate original ambience from seeded noise. No external recordings.
$ErrorActionPreference='Stop'
$dir = New-Item -ItemType Directory -Force "$PSScriptRoot\..\app\src\main\res\raw"
& ffmpeg.exe -y -v error -f lavfi -i 'anoisesrc=color=pink:duration=24:sample_rate=24000:seed=732' -af 'highpass=f=100,lowpass=f=1800,tremolo=f=0.125:d=0.8,volume=0.55,afade=t=in:d=0.3,afade=t=out:st=23.7:d=0.3' -c:a libvorbis -q:a 3 "$dir\waves.ogg"
if ($LASTEXITCODE) { throw 'Wave generation failed' }
& ffmpeg.exe -y -v error -f lavfi -i 'anoisesrc=color=pink:duration=20:sample_rate=24000:seed=867' -af 'highpass=f=190,lowpass=f=5300,volume=0.32,afade=t=in:d=0.08,afade=t=out:st=19.92:d=0.08' -c:a libvorbis -q:a 3 "$dir\rain.ogg"
if ($LASTEXITCODE) { throw 'Rain generation failed' }
