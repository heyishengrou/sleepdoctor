import assert from 'node:assert/strict';
import test from 'node:test';
import {parseBattery,parseService,summarize} from './measure.mjs';

const snapshot = [
  'Current Battery Service state:', '  AC powered: false', ' USB powered: false',
  ' Wireless powered: false', ' status: 3', ' present: true',
  ' level: 42', ' scale: 50', ' temperature: 307'
].join('\r\n');

function session(mode='active') {
  return {mode,interval:300,emulator:false,points:Array.from({length:13},(_,i)=>({
    ...parseBattery(snapshot), uptime:100+i*300, percent:85-Math.floor(i/6), screen:'Asleep',
    ambience:false,recording:mode==='active',foreground:mode==='active',pid:mode==='active'?301:null
  }))};
}

test('extract validated readings and distinguish mocked power',()=>{
  assert.deepEqual(parseBattery(snapshot),{unplugged:true,mocked:false,percent:84,temperatureC:30.7});
  for (const raw of [snapshot.replace('USB powered: false','USB powered: true'),
      snapshot.replace('status: 3','status: 2'),snapshot.replace('AC powered','other'),
      snapshot+'\n Dock powered: true','unavailable']) assert.equal(parseBattery(raw).unplugged,false);
  assert.equal(parseBattery(snapshot.replace('42','0')).percent,0);
  assert.equal(parseBattery(snapshot.replace('42','55')).percent,null);
  assert.equal(parseBattery(snapshot.replace('present: true','present: false')).percent,null);
  assert.equal(parseBattery(snapshot.replace('307','-2147483648')).temperatureC,null);
  assert.equal(parseBattery(' (UPDATES STOPPED -- use reset)\n'+snapshot).mocked,true);
});

test('recognizes foreground recording and rejects permission failures',()=>{
  const header='ACTIVITY MANAGER SERVICES (dumpsys activity services)\n';
  const raw=header+'dev.sleepdoctor.app.gray/dev.sleepdoctor.app.NightService\n'+
    'app=ProcessRecord{abc 8124:dev.sleepdoctor.app.gray/u0a32}\n'+
    'isForeground=true foregroundId=1\ncreateTime=-3s startingBgTimeout=--';
  assert.deepEqual(parseService(raw),{recording:true,ambience:false,foreground:true,pid:8124});
  assert.equal(parseService(header+'(nothing)').recording,false);
  assert.equal(parseService(raw.replace('NightService','Ambience')).ambience,true);
  assert.throws(()=>parseService('Permission Denial'));
  assert.throws(()=>parseService(header+'TIMEOUT'));
});

test('only consistent physical unplugged observations yield a device discharge rate',()=>{
  for (const mode of ['idle','active']) {
    const r=summarize(session(mode));
    assert.deepEqual(r.excluded,[]);
    assert.equal(r.samples,13);
    assert.equal(r.seconds,3600);
    assert.equal(r.deviceDropPointsPerHour,2);
    assert.equal(r.peakTemperatureC,30.7);
  }
});

test('invalid conditions suppress hourly estimates, retaining exclusion reasons',()=>{
  const cases=[
    r=>{r.emulator=true;},r=>r.points.pop(),r=>r.points.splice(4,1),
    r=>{r.points[0].uptime=110;},r=>{r.points.forEach(p=>p.percent=90);},
    ...[{pid:306},{percent:null},{percent:86},{screen:'Awake'},{unplugged:false},
       {mocked:true},{foreground:false},{recording:false},{ambience:true},{uptime:0}]
      .map(change=>r=>Object.assign(r.points[4],change))
  ];
  for (const edit of cases) {
    const sample=session();
    edit(sample);
    const result=summarize(sample);
    assert.equal(result.deviceDropPointsPerHour,null);
    assert.ok(result.excluded.length>0);
  }
  const idle=session('idle');
  idle.points.at(-1).recording=true;
  assert.equal(summarize(idle).deviceDropPointsPerHour,null);
});
