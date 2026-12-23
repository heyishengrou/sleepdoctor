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
from device import Device, PKG, time
d=Device(sys.argv[1])
if not __debug__: raise RuntimeError('Python assertions required')
assert 'android.permission.RECORD_AUDIO: granted=true' in d.shell('dumpsys package '+PKG)
assert not d.service('NightService') and not d.service('Ambience')
assert 'UPDATES STOPPED' not in d.shell('dumpsys battery')
d.launch()
d.find('设置',True)
option='记录监测期间的整机电量'
assert d.find(option)['checked']=='true', 'Enable the power report first'
d.find('今晚',True)
assert not d.service('NightService') and not d.service('Ambience')
assert 'UPDATES STOPPED' not in d.shell('dumpsys battery')
active=False
def setBattery(s):
    data=d.shell('dumpsys battery '+s)
    if 'Unknown' in data: raise ValueError(data)
try:
    setBattery('unplug')
    setBattery('set status 3')
    setBattery('set level 84')
    setBattery('set temp 295')
    d.launch()
    d.find('今晚',True)
    d.top()
    d.find('开始监测',True)
    d.find('电池温度记录')
    assert d.find('仅本次保存')['checked']=='false'
    d.find('id/button1',True)
    time.sleep(3)
    assert d.service('NightService')
    active=True
    d.shell('input keyevent KEYCODE_SLEEP')
    print('unplugged and locked',time.ctime())
    time.sleep(7)
    setBattery('set ac 1')
    setBattery('set status 2')
    setBattery('set temp 333')
    setBattery('set level 86')
    time.sleep(29)
    assert d.service('NightService')
    setBattery('unplug')
    setBattery('set status 3')
    setBattery('set level 86')
    setBattery('set temp 306')
    time.sleep(30)
    assert d.service('NightService')
    setBattery('set level 85')
    d.launch()
    d.find('结束监测',True)
    time.sleep(3)
    active=False
    d.find('夜间报告')
    d.bottom()
    d.find('电量详情',True)
    time.sleep(1)
    d.screen('v6-mixed')
    texts=[n['text'] for n in d.ui() if n.get('text')]
    assert any('期间接电' in t for t in texts)
    assert any('33.3' in t for t in texts)
    assert not any('平均每小时下降' in t for t in texts)
    d.find('查看采集情况',True)
    time.sleep(1)
    d.screen('v6-technical')
    print('PASS charging state changes and temperature',time.ctime())
finally:
    setBattery('reset')
    if active and d.service('NightService'):
        d.launch()
        d.find('结束监测',True)

assert not d.service('NightService')
d.launch()
d.find('设置',True)
option='记录监测期间的整机电量'
if d.find(option)['checked']=='true':
    d.find(option,True)
assert d.find(option)['checked']=='false'
d.find('今晚',True)
d.top()
d.find('开始监测',True)
assert d.find('仅本次保存')['checked']=='false'
d.find('id/button1',True)
time.sleep(4)
assert d.service('NightService')
d.find('结束监测',True)
time.sleep(2)
d.find('夜间报告')
d.bottom()
d.find('睡眠感受')
assert not any('电量' in n['text'] for n in d.ui())
d.screen('v6-disabled')
d.shell('input keyevent BACK')
d.launch()
d.find('设置',True)
assert d.find(option)['checked']=='false'
d.find(option,True)
assert d.find(option)['checked']=='true'
d.find('今晚',True)
print('PASS opt-out no power card and settings restored',time.ctime())
d.launch()
assert not d.service('NightService')
d.find('今晚',True)
d.find('开始监测',True)
d.find('id/button1',True)
time.sleep(3)
assert d.service('NightService')
d.shell('input keyevent KEYCODE_SLEEP')
time.sleep(38)
assert d.service('NightService')
d.shell('am force-stop '+PKG)
time.sleep(1)
d.launch()
d.find('今晚',True)
d.bottom()
d.find('监测中断')
latest=next(n for n in d.ui() if n['text'].startswith('监测 '))
d.tap(latest['bounds'])
d.find('夜间报告')
d.bottom()
d.find('电量详情',True)
d.find('仅一次采样')
d.find('记录不完整，仅显示')
assert not any('全程接电' in n['text'] for n in d.ui())
assert not any('平均每小时下降' in n['text'] for n in d.ui())
d.screen('v6-interrupted')
print('PASS interrupted checkpoint retained without rate',time.ctime())
d.shell('input keyevent BACK')
'@ | python -u -X utf8 - $Serial
    if ($LASTEXITCODE) { throw 'Power UI test failed' }
} finally {
    $OutputEncoding=$original
    Pop-Location
}
