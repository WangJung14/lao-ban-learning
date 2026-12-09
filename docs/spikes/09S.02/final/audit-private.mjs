import {readFileSync,writeFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
import {contextualReading} from './reading.mjs';
const raw=readFileSync(process.argv[2]),sha=createHash('sha256').update(raw).digest('hex');
if(sha!=='f705da5498e09444630e06ba059c6aa4731b74adcd818e657c45a6865bda4db2')throw Error('SOURCE_SHA');
const data=JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(raw)),inventory=JSON.parse(readFileSync(new URL('../cf03/inventory.json',import.meta.url),'utf8')).bases;
let ok=0,erhua=0,positions=0,syllables=0;const errors=[],queue=[];
for(const x of data){try{const z=contextualReading(x.hanzi,x.pinyin,inventory);ok++;erhua+=z.syllables.filter(s=>s.erhua).length;positions+=z.alignment.flatMap(a=>a.positions).length;syllables+=z.syllables.length;if(z.syllables.some(s=>s.erhua))queue.push({sourceId:x.id,reason:'ERHUA_LANGUAGE_REVIEW',candidate:z});}catch(e){errors.push({sourceId:x.id,reason:e.message})}if(x.meaning_vi!==x.meaning_vi.normalize('NFC'))queue.push({sourceId:x.id,reason:'VI_NFC_REVIEW'});}
if(process.argv[3])writeFileSync(process.argv[3],JSON.stringify(queue,null,2),{flag:'wx'});
console.log(JSON.stringify({sha,ok,erhua,positions,syllables,errors,review:'REQUIRED',scope:'private source syntax only'}));
if(ok!==504||positions!==828||errors.length)process.exitCode=2;
