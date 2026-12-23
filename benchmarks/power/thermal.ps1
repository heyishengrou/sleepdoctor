param(
    [Parameter(Mandatory=$true)][string]$Serial
)
# Dedicated emulator only. Device independently rejects real phones.
$ErrorActionPreference='Stop'
$root=Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
. "$root\scripts\env.ps1"
Push-Location $root
$original=$OutputEncoding
try {
    if ((& adb.exe -s $Serial shell getprop ro.kernel.qemu) -ne '1') { throw 'Emulator required' }
    $OutputEncoding=[System.Text.UTF8Encoding]::new($false)
    @'
import sys
sys.path.insert(0, 'scripts')
from device import Device, PKG, time, Path, re
d=Device(sys.argv[1])
if not __debug__: raise RuntimeError('Enable Python assertions')
assert d.sdk>=29 and not d.service('NightService') and not d.service('Ambience')
assert 'UPDATES STOPPED' not in d.shell('dumpsys battery')
assert d.shell('settings get global low_power')=='0'
assert 'IsStatusOverride: false' in d.shell('dumpsys thermalservice')
assert 'android.permission.RECORD_AUDIO: granted=true' in d.shell('dumpsys package '+PKG)
def model(name):
    d.launch()
    d.find('设置',True)
    assert d.find('记录监测期间的整机电量')['checked']=='true'
    if name not in d.find('识别模型')['text']:
        d.find('识别模型',True)
        d.find(name,True)
        assert name in d.find('识别模型')['text']
    d.find('今晚',True)
    d.top()
def texts():
    return [n['text'] for n in d.ui() if n.get('text')]
d.launch()
d.find('设置',True)
old='YAMNet' if 'YAMNet' in d.find('识别模型')['text'] else 'CED-tiny'
started=False
try:
    model('CED-tiny')
    d.shell('dumpsys battery unplug')
    d.shell('dumpsys battery set status 3')
    d.shell('dumpsys battery set level 68')
    d.find('开始监测',True)
    assert d.find('仅本次保存')['checked']=='false'
    d.find('id/button1',True)
    started=True
    time.sleep(5)
    assert d.service('NightService')
    d.shell('input keyevent KEYCODE_SLEEP')
    d.shell('cmd power set-mode 1')
    d.shell('cmd thermalservice override-status 2')
    time.sleep(3)
    assert d.shell('settings get global low_power')=='1'
    assert 'Thermal Status: 2' in d.shell('dumpsys thermalservice')
    print('Simulated moderate thermal state and power saver')
    time.sleep(8)
    d.shell('cmd thermalservice reset')
    d.shell('cmd power set-mode 0')
    time.sleep(20)
    assert d.service('NightService')
    d.launch()
    d.find('结束监测',True)
    time.sleep(3)
    assert not d.service('NightService')
    started=False
    d.find('夜间报告')
    d.find('CED-tiny')
    d.bottom()
    d.find('电量详情',True)
    time.sleep(1)
    d.screen('v6-thermal')
    display=texts()
    print(display[-13:])
    assert any('曾开启省电模式' in t for t in display)
    assert any('中度' in t for t in display)
    d.find('查看采集情况',True)
    time.sleep(1)
    details=texts()
    d.screen('v6-ced')
    inferred=next(t for t in details if '模型推理' in t)
    assert any('CED-tiny' in t for t in details)
    assert re.search(r'模型推理 [1-9]',inferred),inferred
    print('PASS retained transient thermal and saver status',inferred)
finally:
    d.shell('cmd thermalservice reset')
    d.shell('cmd power set-mode 0')
    d.shell('dumpsys battery reset')
    if started and d.service('NightService'):
        d.launch()
        d.find('结束监测',True)
        time.sleep(3)
    model(old)
    assert 'IsStatusOverride: false' in d.shell('dumpsys thermalservice')
    assert 'UPDATES STOPPED' not in d.shell('dumpsys battery')
    assert d.shell('settings get global low_power')=='0'
    print('Restored original model, battery and thermal controls')
'@ | python -u -X utf8 - $Serial
    if ($LASTEXITCODE) { throw 'Power UI test failed' }
} finally {
    $OutputEncoding=$original
    Pop-Location
}
