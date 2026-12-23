/** Read-only ADB sampling. A USB cable can charge a device and invalidate the run. */
import {execFileSync} from 'node:child_process';
import {mkdirSync, writeFileSync} from 'node:fs';
import {join, resolve} from 'node:path';
import {fileURLToPath} from 'node:url';
import {parseArgs} from 'node:util';
import {setTimeout as delay} from 'node:timers/promises';

const pkg = 'dev.sleepdoctor.app.gray';

export function parseBattery(raw) {
  const fields = new Map();
  for (const line of raw.split(/\r?\n/)) {
    const match = line.trim().match(/^([^:]+):\s*(.+)$/);
    if (match) fields.set(match[1].toLowerCase(), match[2].trim().toLowerCase());
  }
  const integer = key => /^-?\d+$/.test(fields.get(key)) ? Number(fields.get(key)) : null;
  const level = integer('level'), scale = integer('scale'), temp = integer('temperature');
  const plugs = [...fields].filter(([k]) => k.endsWith(' powered'));
  const unplugged = ['ac', 'usb', 'wireless'].every(k => fields.has(k+' powered'))
    && plugs.every(([,v]) => v === 'false') && integer('status') === 3;
  return {
    mocked: /UPDATES STOPPED/i.test(raw),
    unplugged,
    percent: fields.get('present') === 'true' && level !== null && level >= 0 && level <= scale && scale > 0
      ? Math.round(level * 100 / scale) : null,
    temperatureC: temp !== null && temp >= -500 && temp <= 1000 ? temp/10 : null
  };
}

export function parseService(raw) {
  if (!raw.includes('ACTIVITY MANAGER SERVICES') || /Permission Denial|Exception|\bTIMEOUT\b/i.test(raw))
    throw Error('No usable dumpsys activity services result');
  const recording = raw.includes('dev.sleepdoctor.app.NightService');
  const ambience = raw.includes('dev.sleepdoctor.app.Ambience');
  const pid = raw.match(/app=ProcessRecord\{[^\n]*?\s(\d+):dev\.sleepdoctor\.app\.gray\//)?.[1];
  return {recording, ambience, foreground: /isForeground=true\b/.test(raw), pid: pid ? Number(pid) : null};
}

// Conditions describe observations at checkpoints only. Short plug cycles can escape ADB samples.
export function summarize({mode, emulator, interval, points}) {
  if (!points.length || !['idle','active'].includes(mode) || !Number.isFinite(interval) || interval <= 0)
    throw Error('Invalid measurement');
  const reasons = new Set();
  const first = points[0], last = points.at(-1);
  const seconds = last.uptime-first.uptime;
  if (emulator !== false) reasons.add('emulator or unknown hardware');
  if (!Number.isFinite(seconds) || seconds < 3600) reasons.add('less than one hour');
  let previous;
  for (const p of points) {
    if (p.mocked) reasons.add('battery simulation');
    if (!p.unplugged) reasons.add('power connected or status unknown');
    if (!Number.isInteger(p.percent) || p.percent < 0 || p.percent > 100) reasons.add('missing battery');
    if (p.screen !== 'Asleep') reasons.add('screen not asleep');
    if (p.ambience || (mode === 'idle' ? p.recording || p.foreground :
        !p.recording || !p.foreground || !p.pid || p.pid !== first.pid)) reasons.add('service changed');
    if (previous) {
      const elapsed = p.uptime-previous.uptime;
      if (!(elapsed > 0 && elapsed <= interval+35)) reasons.add('sample gap');
      if (p.percent > previous.percent) reasons.add('gauge rose');
    }
    previous = p;
  }
  const delta = first.percent-last.percent;
  if (delta === 0) reasons.add('battery gauge unchanged');
  const temperatures = points.map(p=>p.temperatureC).filter(Number.isFinite);
  return {
    seconds: Number(seconds.toFixed(2)),
    samples: points.length,
    peakTemperatureC: temperatures.length ? Math.max(...temperatures) : null,
    deviceDropPointsPerHour: reasons.size ? null : Number((3600*delta/seconds).toFixed(3)),
    excluded: [...reasons]
  };
}

async function main() {
  const {values: args} = parseArgs({options: {
    serial: {type:'string'}, mode: {type:'string'}, seconds: {type:'string',default:'3600'},
    interval: {type:'string',default:'300'}
  }});
  const seconds = Number(args.seconds), interval = Number(args.interval);
  if (!args.serial || !['active','idle'].includes(args.mode) ||
      !Number.isInteger(seconds) || seconds < 30 || seconds > 86400 ||
      !Number.isInteger(interval) || interval < 30 || interval > 300 || seconds < interval)
    throw Error('Usage: node benchmarks/power/measure.mjs --serial DEVICE --mode idle|active --seconds 3600 --interval 300');
  const shell = (...parts) => {
    try {
      return execFileSync('adb',['-s',args.serial,'shell',...parts],
        {encoding:'utf8',stdio:['ignore','pipe','pipe'],timeout:20000,windowsHide:true,maxBuffer:4194304}).trim();
    } catch { throw Error('ADB unavailable or command timed out. Check the selected device.'); }
  };
  const api = Number(shell('getprop','ro.build.version.sdk'));
  const emulator = [shell('getprop','ro.kernel.qemu'),shell('getprop','ro.boot.qemu')].includes('1')
    || args.serial.startsWith('emulator-');
  const version = shell('dumpsys','package',pkg).match(/\bversionName=([\w.-]+)/)?.[1];
  if (!Number.isInteger(api) || api < 26 || !version) throw Error('Requires an Android 8+ device with the gray APK');
  const run = {mode:args.mode, api, version, emulator, interval, points:[]};
  const folder = join('.local','power','api'+api);
  mkdirSync(folder,{recursive:true});
  const path = join(folder,args.mode+'-'+Date.now()+'.jsonl');
  writeFileSync(path, JSON.stringify({...run,points:undefined,seconds})+'\n',{flag:'wx'});
  console.log('Writing sampled device data to',path);
  const write = data => writeFileSync(path,JSON.stringify(data)+'\n',{flag:'a'});
  const start = performance.now();
  for (let target=0; ; target=Math.min(seconds,target+interval)) {
    const slack = target === seconds && seconds >= 3600 ? 2000 : 0;
    await delay(Math.max(0,start+target*1000+slack-performance.now()));
    const uptime = Number(shell('cat','/proc/uptime').split(/\s+/)[0]);
    if (!(uptime > 0)) throw Error('Cannot read Android elapsed time');
    const battery = parseBattery(shell('dumpsys','battery'));
    const screen = shell('dumpsys','power').match(/\bmWakefulness=(\w+)/)?.[1] ?? null;
    const service = parseService(shell('dumpsys','activity','services',pkg));
    const p = {uptime, ...battery, screen, ...service};
    run.points.push(p);
    write(p);
    console.log(target+'s', {screen,recording:p.recording,unplugged:p.unplugged,percent:p.percent});
    if (p.ambience || (args.mode==='active' ? !p.recording || !p.foreground : p.recording || p.foreground))
      throw Error('Service state differs from the selected mode. Partial samples retained.');
    if (target === seconds) break;
  }
  const result = summarize(run);
  write({summary:result});
  console.log('Whole device, including ADB sampling overhead',result);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch(error=>{console.error(error.message); process.exitCode=1;});
}
