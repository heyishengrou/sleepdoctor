// Normalize GitHub connector and REST results before a research shortlist is made.
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export function repositories(response) {
  const body = response?.structuredContent ?? response;
  const rows = body?.repositories ?? body?.items;
  if (response?.isError || !Array.isArray(rows)) throw new Error('Unrecognized GitHub result or API error');
  const unique = new Map();
  for (const row of rows) {
    const name = [row?.repository_full_name,row?.full_name,
      row?.owner?.login && row?.name && row.owner.login+'/'+row.name]
      .find(x=>typeof x==='string' && /^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(x));
    if (!name) throw new Error('Missing owner/repository. Inspect the response schema before proceeding.');
    unique.set(name.toLowerCase(),{name,url:'https://github.com/'+name,description:row.description||null});
  }
  return {received:rows.length, entries:[...unique.values()]};
}

if (process.argv[1] && resolve(process.argv[1])===fileURLToPath(import.meta.url)) {
  const result=repositories(JSON.parse(readFileSync(process.argv[2] || 0,'utf8').replace(/^\uFEFF/,'')));
  if (!result.received) console.error('No results on this page. Retry a different query or channel.');
  console.log(JSON.stringify(result,null,2));
}
