import { test } from 'node:test';
import assert from 'node:assert/strict';
import { repositories } from './repo-results.mjs';

test('connector projects without a description still get links',()=>{
  const {entries}=repositories({structuredContent:{repositories:[{repository_full_name:'lordyhas/SleepLab'}]}});
  assert.equal(entries[0].url,'https://github.com/lordyhas/SleepLab');
});
test('REST and owner fields are normalized and deduplicated',()=>{
  const result=repositories({items:[{full_name:'abc/Music'},{owner:{login:'abc'},name:'music'}]});
  assert.equal(result.received,2);
  assert.equal(result.entries.length,1);
});
test('errors and broken names are distinct from empty pages',()=>{
  assert.throws(()=>repositories({message:'rate limit'}));
  assert.throws(()=>repositories({repositories:[{name:'missing owner'}]}));
  assert.throws(()=>repositories({isError:true,structuredContent:{repositories:[]}}));
  assert.equal(repositories({items:[]}).received,0);
});
