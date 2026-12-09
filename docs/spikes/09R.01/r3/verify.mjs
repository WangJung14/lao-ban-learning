import assert from 'node:assert/strict';
import {writeFileSync} from 'node:fs';
import {canonical} from '../../09S.02/cf03/model.mjs';
import {exportHistory,importHistory} from './backup.mjs';
const id=n=>'10000000-0000-4000-8000-'+String(n).padStart(12,'0');
const pass='research-only phrase 123',owner=id(1),snap=n=>({dueMs:1796688000000+n*60000,state:n===0?'NEW':'LEARNING',reps:n,lapses:0,stabilityMicros:n*1000,difficultyMicros:5000000});
const events=Array.from({length:1000},(_,i)=>({eventId:id(i+1000),sequence:i+1,cardId:id(i%504+10),semanticVersion:1,policyDigest:'a'.repeat(64),occurredAt:1796688000000+i*60000,rating:'GOOD',before:snap(Math.floor(i/504)),after:snap(Math.floor(i/504)+1)}));
const header={schemaVersion:1,ownerId:owner,sequence:3,eventCount:events.length};
const file=exportHistory(header,events,pass),read=(f=file,p=pass,o=owner,s=3,a=true)=>importHistory(f,p,o,s,a);
let checks=0;const ok=f=>{f();checks++},bad=(f,message)=>{assert.throws(f,{message});checks++};
const restored=read();ok(()=>assert.equal(canonical(restored.events),canonical(events)));ok(()=>assert.equal(restored.locked,true));ok(()=>assert.equal(restored.grant,null));ok(()=>assert.notDeepEqual(exportHistory(header,events,pass),file));
bad(()=>read(file,'incorrect passphrase'),'AUTHENTICATION');bad(()=>read(file,pass,id(2)),'OWNER_OR_STALE');bad(()=>read(file,pass,owner,4),'OWNER_OR_STALE');bad(()=>read(file,pass,owner,3,false),'AUTH');
for(const p of [8,24,36,file.length-1]){const tampered=Buffer.from(file);tampered[p]^=1;bad(()=>read(tampered),'AUTHENTICATION')}
bad(()=>read(file.subarray(0,-1)),'AUTHENTICATION');bad(()=>read(Buffer.alloc(8*1024*1024+1)),'FILE_BOUND');
bad(()=>exportHistory(header,events,'short'),'PASSPHRASE');
bad(()=>exportHistory({...header,grant:'forbidden'},events,pass),'HEADER');
bad(()=>exportHistory(header,[{...events[0],token:'forbidden'},...events.slice(1)],pass),'EVENT');
bad(()=>exportHistory(header,[events[0],{...events[1],eventId:events[0].eventId},...events.slice(2)],pass),'EVENT');
const changed=structuredClone(events);changed[504].before.reps=99;bad(()=>exportHistory(header,changed,pass),'HISTORY_CHAIN');
writeFileSync(process.argv[2],JSON.stringify({header:restored.header,events:restored.events})); // synthetic fixture only, never real decrypted history artifact
console.log(JSON.stringify({status:'PASS',checks,events:events.length,encryptedBytes:file.length,scope:'host candidate format, no actual FSRS or native recovery'}));
