import {readFileSync} from 'node:fs';
import {resolve} from 'node:path';
import {fileURLToPath} from 'node:url';

function requireField(valid, message) {
  if (!valid) throw new Error(message);
}

/** Only reads the synthetic-battery results of soak.ps1. No real battery estimates here. */
export function summarizeRun(data) {
  const rows=data.trim().split(/\r?\n/).map(line=>JSON.parse(line));
  const first=rows[0], end=rows.at(-1);
  const points=rows.filter(r=>Object.hasOwn(r,'elapsed'));
  requireField(end.passed===true && Number.isInteger(end.hours) && end.hours>=1 && end.hours<=12,'Missing completed test');
  requireField(points.length===12*end.hours+1,'Missing samples');
  requireField(typeof first.model==='string' && /^[\w-]+$/.test(first.runId),'Missing model or run ID');
  requireField(typeof first.powerReport==='boolean' && Number.isFinite(first.clockHz) && first.clockHz>0,'Missing device clock rate');
  for(const row of rows) {
    requireField(row.syntheticBattery===true && ['api','version','runId','powerReport'].every(k=>row[k]===first[k]),
        'Mixed test conditions');
  }
  let prev=null;
  for(const p of points) {
    requireField(p.locked===true && p.service===true && Number.isInteger(p.pssKiB) && p.pssKiB>0,
        'Service, screen or memory check failed');
    requireField(Number.isInteger(p.ticks) && p.ticks>=0 && Number.isFinite(p.androidElapsed)
        && Number.isFinite(p.elapsed),'Invalid process or device clock');
    if(prev) {
      for(const key of ['androidElapsed','elapsed']) {
        const delta=p[key]-prev[key];
        requireField(delta>=265 && delta<=335,'Sampling interval out of range');
      }
      requireField(p.ticks>=prev.ticks,'Process counter reset');
    }
    prev=p;
  }
  const start=points[0], finish=points.at(-1);
  const seconds=finish.androidElapsed-start.androidElapsed;
  requireField(Math.abs(seconds-3600*end.hours)<=35,'Elapsed time differs from requested duration');
  const cpuSeconds=(finish.ticks-start.ticks)/first.clockHz;
  const diagnostics=rows.find(r=>r.diagnostics)?.diagnostics;
  requireField(Array.isArray(diagnostics)===first.powerReport,'Missing or unexpected diagnostics');
  const pss=points.map(p=>p.pssKiB);
  return {
    run:first.runId,api:first.api,version:first.version,model:first.model,enabled:first.powerReport,
    hours:end.hours,samples:points.length,seconds,cpuSeconds,cpuPercent:100*cpuSeconds/seconds,
    startPssKiB:start.pssKiB,endPssKiB:finish.pssKiB,peakPssKiB:Math.max(...pss),diagnostics
  };
}

export function crossover(a1,b1,a2,b2) {
  const cases=[a1,b1,a2,b2];
  requireField(cases.every(r=>r.api===a1.api && r.version===a1.version && r.model===a1.model && r.hours===a1.hours),
      'Different version, device API, model or duration');
  requireField(cases.map(r=>r.run).join(',')==='A1,B1,A2,B2' &&
    a1.enabled && b2.enabled && !b1.enabled && !a2.enabled,
    'Expected A1 enabled, B1 disabled, A2 disabled and B2 enabled');
  const deviceA=a1.cpuPercent-a2.cpuPercent,deviceB=b2.cpuPercent-b1.cpuPercent;
  return {deviceA,deviceB,meanCpuDifferencePoints:(deviceA+deviceB)/2};
}

if (process.argv[1] && resolve(process.argv[1])===fileURLToPath(import.meta.url)) {
  const paths=process.argv.slice(2);
  if (![1,4].includes(paths.length)) throw Error('Pass a single completed JSONL or A1 B1 A2 B2 in order');
  const runs=paths.map(path=>summarizeRun(readFileSync(path,'utf8')));
  console.log(JSON.stringify({runs,processCpuOnly:runs.length===4?crossover(...runs):null},null,2));
}
