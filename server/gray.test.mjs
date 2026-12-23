import test from 'node:test';
import assert from 'node:assert/strict';
import {once} from 'node:events';
import {tmpdir} from 'node:os';
import {mkdtempSync, writeFileSync, unlinkSync, rmdirSync} from 'node:fs';
import {join} from 'node:path';
import {createHash} from 'node:crypto';
import {serve,host} from './gray.mjs';

test('loopback release contract and checksum guard', async t => {
  const dir=mkdtempSync(join(tmpdir(),'sd-check-'));
  const apk=join(dir,'sleepDoctor-0.test.apk'), meta=join(dir,'version.json');
  const data=Buffer.from('local fixture');
  const manifest={packageName:'dev.sleepdoctor.app.gray', versionName:'0.test', versionCode:2,
    sha256:createHash('sha256').update(data).digest('hex'),bytes:data.length};
  writeFileSync(apk,data);
  writeFileSync(meta, JSON.stringify(manifest));
  const s=serve(dir,0);
  t.after(()=>{s.close();unlinkSync(apk);unlinkSync(meta);rmdirSync(dir);});
  await once(s,'listening');
  assert.equal(s.address().address,host);
  const url='http://'+host+':'+s.address().port;
  assert.deepEqual(await (await fetch(url+'/version.json')).json(),manifest);
  assert.deepEqual(Buffer.from(await (await fetch(url+'/sleepDoctor.apk')).arrayBuffer()),data);
  assert.equal((await fetch(url+'/version.json',{method:'POST'})).status,405);
  assert.equal((await fetch(url+'/not-found')).status,404);
  writeFileSync(apk,'changed');
  assert.throws(()=>serve(dir,0), /checksum/);
  for (const bytes of [0, 100000001]) {
    writeFileSync(meta, JSON.stringify({...manifest,bytes}));
    assert.throws(()=>serve(dir,0), /Invalid gray release/);
  }
});
