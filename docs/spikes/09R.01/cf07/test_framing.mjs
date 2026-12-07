import assert from 'node:assert/strict';
import {mkdtempSync,writeFileSync,rmSync,readFileSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createHash} from 'node:crypto';
import {canonical} from '../../09S.02/cf03/model.mjs';
import {loadFramed,framingNames} from './framing.mjs';
const dir=mkdtempSync(join(tmpdir(),'cf07-frame-')),hash=b=>createHash('sha256').update(b).digest('hex');
let passed=0;
try{
 const entries=[];
 for(const name of framingNames){
  const raw=name==='header.json'?canonical({schemaVersion:1,dependency:{},contextDependency:{},kinds:[]}):name==='templates.ndjson'?Array.from({length:2016},(_,i)=>canonical({i,ref:'00000000-0000-4000-8000-000000000001',target:'00000000-0000-4000-8000-000000000002',reading:'00000000-0000-4000-8000-000000000003',rubric:'00000000-0000-4000-8000-000000000004'})+'\n').join(''):'';
  const b=Buffer.from(raw);writeFileSync(join(dir,name),b);entries.push({path:name,sha256:hash(b),sizeBytes:b.length,count:name==='header.json'?1:name==='templates.ndjson'?2016:0});
 }
 const manifest=()=>{const b=Buffer.from(canonical({schemaVersion:1,entries}));writeFileSync(join(dir,'manifest.json'),b);return hash(b)};
 const sha=manifest(),loaded=loadFramed(dir,sha);assert.equal(loaded.input.templates.length,2016);assert.ok(loaded.totalBytes>262144);passed++;
 assert.throws(()=>loadFramed(dir,'0'.repeat(64)),{message:'MANIFEST_PIN'});passed++;
 const p=join(dir,'templates.ndjson'),original=readFileSync(p);writeFileSync(p,Buffer.concat([original,Buffer.from('x')]));assert.throws(()=>loadFramed(dir,sha),{message:'FILE_BOUND'});passed++;writeFileSync(p,original);
 const e=entries.find(x=>x.path==='templates.ndjson');e.count=2015;assert.throws(()=>loadFramed(dir,manifest()),{message:'RECORD_BOUND'});passed++;e.count=2016;
 const bad=Buffer.from('{"x":1,"x":2}\n');writeFileSync(p,bad);Object.assign(e,{count:1,sizeBytes:bad.length,sha256:hash(bad)});assert.throws(()=>loadFramed(dir,manifest()),{message:'DUPLICATE'});passed++;
 console.log(JSON.stringify({status:'PASS',cases:passed,minimumUuidBytes:504*4*4*36,wholeJsonCap:262144,framedProbeBytes:loaded.totalBytes,scope:'framing only, synthetic records not valid learning definitions'}));
}finally{rmSync(dir,{recursive:true,force:true})}
