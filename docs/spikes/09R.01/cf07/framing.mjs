// Research-only local framing. Not an approved public API/manifest version.
import {readFileSync,lstatSync} from 'node:fs';
import {join} from 'node:path';
import {createHash} from 'node:crypto';
import {parseRaw} from '../../09S.02/cf03/boundary.mjs';
import {canonical} from '../../09S.02/cf03/model.mjs';
const MAX=32*1024*1024, RECORD=262144, sha=b=>createHash('sha256').update(b).digest('hex');
const fail=x=>{throw Error(x)};
const exact=(o,keys)=>o&&typeof o==='object'&&!Array.isArray(o)&&Object.keys(o).length===keys.length&&keys.every(k=>Object.hasOwn(o,k));
const arrays=['targets','readings','rubrics','templates','cards','policies','compatibility','words','occurrences','assets','attestations'];
const names=['header.json',...arrays.map(k=>k+'.ndjson')];
const maxRows={targets:504,readings:4096,rubrics:8192,templates:8192,cards:504,policies:64,compatibility:4096,words:504,occurrences:828,assets:8192,attestations:8192};
const read=(dir,name,max)=>{const p=join(dir,name),st=lstatSync(p);if(!st.isFile()||st.isSymbolicLink()||st.size>max)fail('FILE_BOUND');const b=readFileSync(p);if(b.length!==st.size||b.length>max)fail('FILE_BOUND');return b};
const decode=b=>new TextDecoder('utf-8',{fatal:true,ignoreBOM:true}).decode(b);
export function loadFramed(dir,manifestSha){
 if(!/^[0-9a-f]{64}$/.test(manifestSha))fail('MANIFEST_PIN');
 const raw=read(dir,'manifest.json',RECORD);if(sha(raw)!==manifestSha)fail('MANIFEST_PIN');
 const m=parseRaw(decode(raw));if(!exact(m,['schemaVersion','entries'])||m.schemaVersion!==1||!Array.isArray(m.entries)||m.entries.length!==names.length)fail('MANIFEST');
 let total=raw.length;const result={};
 for(let i=0;i<names.length;i++){
  const e=m.entries[i],name=names[i];if(!exact(e,['path','sha256','sizeBytes','count'])||e.path!==name||!/^[0-9a-f]{64}$/.test(e.sha256)||!Number.isSafeInteger(e.sizeBytes)||e.sizeBytes<0||!Number.isSafeInteger(e.count)||e.count<0)fail('ENTRY');
  total+=e.sizeBytes;if(total>MAX)fail('TOTAL');
  const b=read(dir,name,e.sizeBytes);if(b.length!==e.sizeBytes||sha(b)!==e.sha256)fail('ENTRY_HASH');
  if(i===0){if(e.count!==1||b.length>RECORD)fail('HEADER');const h=parseRaw(decode(b));if(!exact(h,['schemaVersion','dependency','contextDependency','kinds']))fail('HEADER');result.header=h;continue}
  const key=arrays[i-1];if(e.count>maxRows[key])fail('ROW_COUNT');
  const rows=[];if(b.length){if(b.at(-1)!==10)fail('LINE_END');let start=0;for(let pos=0;pos<b.length;pos++)if(b[pos]===10){const line=b.subarray(start,pos);if(!line.length||line.length>RECORD||rows.length>=e.count)fail('RECORD_BOUND');const s=decode(line),v=parseRaw(s);if(canonical(v)!==s||!v||typeof v!=='object'||Array.isArray(v))fail('RECORD_CANONICAL');rows.push(v);start=pos+1;}}
  if(rows.length!==e.count)fail('ROW_COUNT');result[key]=rows;
 }
 const h=result.header,c={schemaVersion:h.schemaVersion,dependency:h.dependency},ctx={dependency:h.contextDependency,kinds:h.kinds};
 for(const k of arrays.slice(0,7))c[k]=result[k];
 for(const k of arrays.slice(7))ctx[k]=result[k];
 return {input:c,ctx,totalBytes:total};
}
export const framingNames=names;
