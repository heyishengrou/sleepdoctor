param(
    [Parameter(Mandatory=$true)][string]$Serial,
    [ValidateRange(1,12)][int]$Hours=1,
    [ValidateSet('measure','control')][string]$Mode='measure',
    [ValidatePattern('^[a-zA-Z0-9_-]{1,24}$')][string]$RunId='session'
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
import re, json, time
from pathlib import Path
from device import Device, PKG

d=Device(sys.argv[1])
hours=int(sys.argv[2])
control=sys.argv[3]=='control'
run_id=sys.argv[4]
if not __debug__: raise RuntimeError('Python assertions are required')
assert 1 <= hours <= 12
assert not d.service('NightService') and not d.service('Ambience')
assert 'UPDATES STOPPED' not in d.shell('dumpsys battery')
package=d.shell('dumpsys package '+PKG)
version=re.search(r'versionName=([\w.\-]+)',package).group(1)
assert 'android.permission.RECORD_AUDIO: granted=true' in package
out=Path('.local/power/api'+str(d.sdk))
out.mkdir(parents=True,exist_ok=True)
label=run_id+('-control-' if control else '-soak-')+version+'-'+str(hours)+'h'
log=out/(label+'.jsonl')
if log.exists():
    label+='-'+str(int(time.time()))
    log=out/(label+'.jsonl')

def save(**entry):
    line=json.dumps(dict(entry,runId=run_id,api=d.sdk,version=version,syntheticBattery=True,powerReport=not control),ensure_ascii=False)
    print(line,flush=True)
    with log.open('a',encoding='utf8') as file:
        file.write(line+'\n')

def battery(command):
    result=d.shell('dumpsys battery '+command)
    if 'Unknown' in result or 'not allowed' in result:
        raise RuntimeError(result)

def screen(step):
    d.screen(label+'-'+step)

def texts():
    return [n['text'] for n in d.ui() if n.get('text')]

def option(enabled):
    title='记录监测期间的整机电量'
    value=d.find(title)['checked']=='true'
    if value!=enabled:
        d.find(title,True)
        assert (d.find(title)['checked']=='true')==enabled
    return value

d.launch()
d.find('设置',True)
old=None
started=False
try:
    old=option(not control)
    model=d.find('识别模型')['text']
    clock=d.shell('getconf CLK_TCK 2>/dev/null || true')
    save(model=model,clockHz=int(clock) if clock.isdigit() else None)
    d.find('今晚',True)
    d.top()
    d.find('开始监测',True)
    assert d.find('仅本次保存')['checked']=='false'
    battery('unplug')
    battery('set status 3')
    battery('set level 90')
    battery('set temp 296')
    assert re.search(r'level: 90\b',d.shell('dumpsys battery'))
    d.find('id/button1',True)
    started=True
    time.sleep(4)
    assert d.service('NightService')
    pid=d.shell('pidof '+PKG)
    assert pid.isdecimal()
    d.shell('input keyevent KEYCODE_SLEEP')
    time.sleep(3)
    start=time.monotonic()
    base=None
    for step in range(hours*12+1):
        target=step*300
        time.sleep(max(0,start+target-time.monotonic()))
        # Change the synthetic gauge halfway through each hour so the next sample sees it.
        if step%12==6:
            battery('set level '+str(89-step//12))
            battery('set temp '+str(300+step//12))
        assert d.service('NightService'), 'recording stopped'
        assert d.shell('pidof '+PKG)==pid, 'process restarted'
        state=re.search(r'mWakefulness=(\w+)',d.shell('dumpsys power')).group(1)
        assert state=='Asleep', state
        fields=d.shell('cat /proc/'+pid+'/stat').split()
        mem=d.shell('dumpsys meminfo '+PKG)
        pss=int(re.search(r'TOTAL(?: PSS)?:\s+(\d+)',mem).group(1))
        uptime=float(d.shell('cat /proc/uptime').split()[0])
        if base is None: base=uptime
        save(elapsed=round(time.monotonic()-start,2),androidElapsed=round(uptime-base,2),ticks=int(fields[13])+int(fields[14]),pssKiB=pss,locked=True,service=True)
    d.launch()
    d.find('结束监测',True)
    time.sleep(3)
    assert not d.service('NightService')
    started=False
    d.find('夜间报告')
    screen('report')
    title=texts()
    assert not any('中断' in s or '分类异常' in s for s in title)
    save(report=[s for s in title if s.startswith('监测 ') or 'YAMNet' in s or 'CED-tiny' in s])
    d.bottom()
    if control:
        d.find('睡眠感受')
        assert not any('电量' in s for s in texts())
        screen('off')
        save(passed=True,hours=hours)
        sys.exit(0)
    if not any('电量详情' in t for t in texts()):
        d.bottom()
    d.find('电量详情',True)
    time.sleep(1)
    card=texts()
    screen('power')
    if not any('平均每小时下降' in s for s in card):
        d.bottom()
        card+=texts()
    save(power=[s for s in card if any(k in s for k in ['→','未接电','下降','不完整','不连续','电池温度'])])
    assert any('90%' in s and str(90-hours)+'%' in s and '未接电' in s for s in card)
    assert any('平均每小时下降' in s and re.search(r'0\.9[89]|1\.0[01]',s) for s in card)
    if not any('查看采集情况' in t for t in texts()):
        d.bottom()
    d.find('查看采集情况',True)
    time.sleep(1)
    diagnostics=texts()
    screen('technical')
    metrics=[s for s in diagnostics if any(k in s for k in ['设备采样','采集时长占比','CPU 用时','模型推理'])]
    save(diagnostics=metrics)
    count=int(next(re.search(r'设备采样 (\d+)',s)[1] for s in metrics if '设备采样' in s))
    coverage=float(next(re.search(r'占比 ([\d.]+)%',s)[1] for s in metrics if '采集时长占比' in s))
    assert count in [12*hours+1,12*hours+2], count
    assert coverage>=98,coverage
    save(passed=True,hours=hours)
finally:
    try:
        if started and d.service('NightService'):
            d.launch()
            d.find('结束监测',True)
            time.sleep(2)
    finally:
        battery('reset')
        assert 'UPDATES STOPPED' not in d.shell('dumpsys battery')
        print('Emulated battery restored',flush=True)
        if old is not None:
            d.launch()
            d.find('设置',True)
            option(old)
            d.find('今晚',True)
'@ | python -u -X utf8 - $Serial $Hours $Mode $RunId
    if ($LASTEXITCODE) { throw 'Power UI test failed' }
} finally {
    $OutputEncoding=$original
    Pop-Location
}
