import test from 'node:test';
import assert from 'node:assert/strict';
import {summarizeRun,crossover} from './compare.mjs';

function fixture(runId='A1',powerReport=true,perInterval=120) {
  const shared={runId,powerReport,api:34,version:'test',syntheticBattery:true};
  const rows=[{model:'YAMNet',clockHz:100}];
  for(let i=0;i<=12;i++)rows.push({elapsed:300*i+1,androidElapsed:300*i,ticks:perInterval*i,
    pssKiB:48000+i*10,locked:true,service:true});
  if(powerReport)rows.push({diagnostics:['synthetic test']});
  rows.push({passed:true,hours:1});
  return rows.map(r=>({...shared,...r}));
}
const summarize=rows=>summarizeRun(rows.map(r=>JSON.stringify(r)).join('\r\n'));

test('extract process CPU and PSS from a complete simulation without a battery estimate',()=>{
  const result=summarize(fixture());
  assert.equal(result.samples,13);
  assert.equal(result.cpuSeconds,14.4);
  assert.equal(result.cpuPercent,.4);
  assert.equal(result.peakPssKiB,48120);
  assert.equal(result.deviceDropPointsPerHour,undefined);
});

test('reject partial, inconsistent or unstable lock-screen runs',()=>{
  for(const edit of [
    r=>r.pop(),r=>r.splice(4,1),r=>r.splice(14,1),
    r=>{r[0].clockHz=null;},r=>{r[4].ticks=0;},r=>{r[5].locked=false;},
    r=>{r[9].service=false;},r=>{r[2].version='other';},r=>{r[1].syntheticBattery=false;},
    r=>{r[6].androidElapsed+=40;},r=>{r[3].elapsed+=120;}
  ]) {
    const rows=fixture();
    edit(rows);
    assert.throws(()=>summarize(rows));
  }
});

test('paired comparison fixes the order and checks the experimental conditions',()=>{
  const runs=[fixture(),fixture('B1',false,150),fixture('A2',false,90),fixture('B2',true,120)].map(summarize);
  assert.ok(Math.abs(crossover(...runs).meanCpuDifferencePoints)<1e-9);
  assert.throws(()=>crossover(...runs.slice().reverse()));
  for(const key of ['model','api','hours','version','enabled']) {
    const copy=structuredClone(runs);
    copy[1][key]=key==='enabled'?true:'other';
    assert.throws(()=>crossover(...copy));
  }
});
