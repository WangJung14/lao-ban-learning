// Uses the actual current CF03 candidate, not a new phonology algorithm.
import {readFileSync,writeFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
import {normalize} from '../../09S.02/cf03/model.mjs';
const raw=readFileSync(process.argv[2]),sha=createHash('sha256').update(raw).digest('hex');
if(sha!=='f705da5498e09444630e06ba059c6aa4731b74adcd818e657c45a6865bda4db2')throw Error('SOURCE_SHA');
const data=JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(raw));
const inventory=JSON.parse(readFileSync(new URL('../../09S.02/cf03/inventory.json',import.meta.url),'utf8'));
const counts={OK:0,INVALID:0,AMBIGUOUS:0},queue=[];let mismatch=0;
for(const x of data){
 try{const p=normalize(x.pinyin,'MARKED',inventory.bases);counts.OK++;if(p.length!==[...x.hanzi].length){mismatch++;queue.push({sourceId:x.id,reason:'POSITION_ALIGNMENT_REVIEW'});}}
 catch(e){if(!['INVALID','AMBIGUOUS'].includes(e.message))throw e;counts[e.message]++;queue.push({sourceId:x.id,reason:e.message,erhuaCandidate:x.hanzi.endsWith('儿')});}
 if(x.meaning_vi!==x.meaning_vi.normalize('NFC'))queue.push({sourceId:x.id,reason:'VI_NFC_REVIEW'});
}
if(process.argv[3])writeFileSync(process.argv[3],JSON.stringify(queue,null,2),{flag:'wx'});
console.log(JSON.stringify({sourceSha256:sha,counts,positionCountMismatchAmongParsed:mismatch,erhuaCandidatesRejected:queue.filter(x=>x.erhuaCandidate).length,inventoryStatus:inventory.status,reviewQueueItems:queue.length,status:'REVIEW_REQUIRED',scope:'syntax only; no approved readings or rubrics'}));
