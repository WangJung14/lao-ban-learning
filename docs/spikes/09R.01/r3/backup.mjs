// Research format only: no native, runtime or production compatibility claim.
// Binary file: magic(8) + salt(16) + IV(12) + ciphertext + GCM tag(16).
// Fixed KDF parameters; no attacker-controlled work factor or compression.
import {scryptSync,randomBytes,createCipheriv,createDecipheriv} from 'node:crypto';
import {canonical} from '../../09S.02/cf03/model.mjs';
import {parseRaw} from '../../09S.02/cf03/boundary.mjs';
const MAGIC=Buffer.from('LBLR3V01'), CAP=8*1024*1024, RECORD=262144;
const fail=x=>{throw Error(x)}, exact=(x,ks)=>x&&typeof x==='object'&&!Array.isArray(x)&&Object.keys(x).length===ks.length&&ks.every(k=>Object.hasOwn(x,k));
const id=x=>typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(x);
const hex=x=>typeof x==='string'&&/^[0-9a-f]{64}$/.test(x);
const uint=x=>Number.isSafeInteger(x)&&x>=0;
const encode=x=>{const s=canonical(x);if(Buffer.byteLength(s)>RECORD)fail('RECORD_BOUND');return s};
function derive(pass,salt){
 if(typeof pass!=='string'||pass.length<12||Buffer.byteLength(pass)>1024||pass.normalize('NFC')!==pass)fail('PASSPHRASE');
 return scryptSync(pass,salt,32,{N:32768,r:8,p:1,maxmem:64*1024*1024});
}
function snapshot(s){
 if(!exact(s,['dueMs','state','reps','lapses','stabilityMicros','difficultyMicros'])||!['dueMs','reps','lapses','stabilityMicros','difficultyMicros'].every(k=>uint(s[k]))||!['NEW','LEARNING','REVIEW','RELEARNING'].includes(s.state))fail('SNAPSHOT');
}
function check(header,events){
 if(!exact(header,['schemaVersion','ownerId','sequence','eventCount'])||header.schemaVersion!==1||!id(header.ownerId)||!uint(header.sequence)||header.sequence===0||!uint(header.eventCount)||header.eventCount!==events.length||events.length>20000)fail('HEADER');
 const ids=new Set(),tails=new Map();
 for(let i=0;i<events.length;i++){
  const e=events[i];
  if(!exact(e,['eventId','sequence','cardId','semanticVersion','policyDigest','occurredAt','rating','before','after'])||!id(e.eventId)||ids.has(e.eventId)||e.sequence!==i+1||!id(e.cardId)||!uint(e.semanticVersion)||e.semanticVersion===0||!hex(e.policyDigest)||!uint(e.occurredAt)||!['AGAIN','HARD','GOOD','EASY'].includes(e.rating))fail('EVENT');
  snapshot(e.before);snapshot(e.after);
  const key=e.cardId+':'+e.semanticVersion;
  if(tails.has(key)&&(canonical(tails.get(key).after)!==canonical(e.before)||e.occurredAt<tails.get(key).occurredAt))fail('HISTORY_CHAIN');
  tails.set(key,e);ids.add(e.eventId);
 }
 return {header,events};
}
function decode(raw){
 if(raw.length>CAP||raw.at(-1)!==10)fail('FILE_BOUND');
 let s;try{s=new TextDecoder('utf-8',{fatal:true,ignoreBOM:true}).decode(raw)}catch{fail('UTF8')}
 const lines=s.slice(0,-1).split('\n');if(lines.length>20001)fail('FILE_BOUND');
 const rows=lines.map(line=>{if(Buffer.byteLength(line)>RECORD)fail('RECORD_BOUND');const x=parseRaw(line);if(encode(x)!==line)fail('CANONICAL');return x});
 return check(rows[0],rows.slice(1));
}
export function exportHistory(header,events,pass){
 check(header,events);
 const raw=Buffer.from([header,...events].map(encode).join('\n')+'\n');
 if(raw.length+52>CAP)fail('FILE_BOUND');
 const salt=randomBytes(16),iv=randomBytes(12),prefix=Buffer.concat([MAGIC,salt,iv]),key=derive(pass,salt);
 try{const c=createCipheriv('aes-256-gcm',key,iv);c.setAAD(prefix);return Buffer.concat([prefix,c.update(raw),c.final(),c.getAuthTag()])}
 finally{key.fill(0)}
}
export function importHistory(file,pass,verifiedOwner,minSequence,onlineVerified){
 if(!onlineVerified||!id(verifiedOwner)||!uint(minSequence))fail('AUTH');
 if(!Buffer.isBuffer(file)||file.length<=52||file.length>CAP||!file.subarray(0,8).equals(MAGIC))fail('FILE_BOUND');
 const prefix=file.subarray(0,36),key=derive(pass,file.subarray(8,24));let raw;
 try{const d=createDecipheriv('aes-256-gcm',key,file.subarray(24,36));d.setAAD(prefix);d.setAuthTag(file.subarray(-16));raw=Buffer.concat([d.update(file.subarray(36,-16)),d.final()])}
 catch{fail('AUTHENTICATION')}finally{key.fill(0)}
 const x=decode(raw);
 if(x.header.ownerId!==verifiedOwner||x.header.sequence<minSequence)fail('OWNER_OR_STALE');
 // Caller must atomically install into verified owner namespace; no grants restored.
 return {...x,locked:true,recoveryRequired:true,grant:null,anchor:null};
}
