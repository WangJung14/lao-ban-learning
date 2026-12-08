// Host research only; SPKI proof proves possession, not hardware attestation.
// Persistence, authorization and trusted live registry are server responsibilities.
import {createPublicKey,randomBytes,sign,verify} from 'node:crypto';
import {canonical} from '../../09S.02/cf03/model.mjs';
import {thumbprint} from '../cf05/security.mjs';
const fail=c=>{throw Error(c)}, exact=(x,ks)=>x&&typeof x==='object'&&!Array.isArray(x)&&Object.keys(x).length===ks.length&&ks.every(k=>Object.hasOwn(x,k));
const id=x=>typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(x);
const hex=x=>typeof x==='string'&&/^[0-9a-f]{64}$/.test(x);
const time=x=>Number.isSafeInteger(x)&&x>=0, version=x=>typeof x==='string'&&/^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$/.test(x);
const decode=(s,max)=>{if(typeof s!=='string'||!s.length||s.length>Math.ceil(max*4/3)||!/^[A-Za-z0-9_-]+$/.test(s))fail('ENCODING');const b=Buffer.from(s,'base64url');if(b.length>max||b.toString('base64url')!==s)fail('ENCODING');return b};
const msg=(purpose,p)=>Buffer.concat([Buffer.from('LAOBAN-R2-RESEARCH/v1/'+purpose+'\0','ascii'),Buffer.from(canonical(p))]);
export const ENROLL_TTL=300000,TIME_TTL=60000;
export function publicKey(spki,expected){
 let key;const b=decode(spki,256);
 try{key=createPublicKey({key:b,type:'spki',format:'der'});}catch{fail('DEVICE_KEY')}
 if(!key.export({type:'spki',format:'der'}).equals(b)||thumbprint(key)!==expected)fail('DEVICE_KEY');return key;
}
export function beginEnrollment(req,live,now,challengeId){
 if(!exact(req,['installId','deviceKeyThumbprint','devicePublicKeySpkiBase64url'])||!id(req.installId)||!hex(req.deviceKeyThumbprint)||!id(challengeId)||!time(now)||!time(now+ENROLL_TTL)||!live.active||!id(live.ownerId)||!id(live.sessionFamilyId))fail('ENROLL_AUTH');
 publicKey(req.devicePublicKeySpkiBase64url,req.deviceKeyThumbprint);
 return {purpose:'DEVICE_ENROLLMENT',challengeId,ownerId:live.ownerId,sessionFamilyId:live.sessionFamilyId,installId:req.installId,deviceKeyThumbprint:req.deviceKeyThumbprint,nonce:randomBytes(32).toString('hex'),issuedAt:now,expiresAt:now+ENROLL_TTL};
}
export function enrollmentProof(c,key){return sign('sha256',msg('DEVICE_ENROLLMENT',c),key).toString('base64url')}
export function completeEnrollment(state,proof,spki,live,now,existing){
 const c=state.challenge;
 if(state.consumed)fail('REPLAY');
 if(!live.active||live.ownerId!==c.ownerId||live.sessionFamilyId!==c.sessionFamilyId)fail('ENROLL_AUTH');
 if(!time(now)||now<c.issuedAt||now>=c.expiresAt)fail('ENROLL_TIME');
 if(existing)fail('INSTALL_EXISTS'); // key replacement/recovery is separate, no silent overwrite
 const key=publicKey(spki,c.deviceKeyThumbprint);
 if(!verify('sha256',msg('DEVICE_ENROLLMENT',c),key,decode(proof,80)))fail('PROOF');
 return {consumed:true,device:{ownerId:c.ownerId,installId:c.installId,deviceKeyThumbprint:c.deviceKeyThumbprint,spki,epoch:1,revoked:false,assurance:'POSSESSION_ONLY'}};
}
export function requireRegistered(device,live,requireHardware=true){
 if(!device||device.revoked||device.ownerId!==live.ownerId||device.installId!==live.installId||device.deviceKeyThumbprint!==live.deviceKeyThumbprint||!live.active)fail('DEVICE_BINDING');
 if(requireHardware&&device.assurance!=='VERIFIED_HARDWARE')fail('HARDWARE_UNVERIFIED');
 return publicKey(device.spki,device.deviceKeyThumbprint);
}
const timeKeys=['schemaVersion','purpose','issuer','audience','environment','keyId','ownerId','sessionFamilyId','installId','deviceKeyThumbprint','grantDigest','requestNonce','serverAt','expiresAt'];
function timeShape(p){
 if(!exact(p,timeKeys)||p.schemaVersion!==2||p.purpose!=='TIME_ANCHOR'||p.issuer!=='laoban-test'||p.audience!=='laoban-mobile-test'||p.environment!=='test'||!version(p.keyId)||!['ownerId','sessionFamilyId','installId'].every(k=>id(p[k]))||!['deviceKeyThumbprint','grantDigest','requestNonce'].every(k=>hex(p[k]))||!time(p.serverAt)||!time(p.expiresAt)||p.expiresAt<=p.serverAt||p.expiresAt-p.serverAt>TIME_TTL)fail('TIME_SHAPE');
}
export function signTime(p,key){timeShape(p);if(key.asymmetricKeyType!=='ed25519')fail('KEY_TYPE');return {payload:p,signature:sign(null,msg('TIME_ANCHOR',p),key).toString('base64url')}}
export function acceptTime(response,pending,ring,measurement,policy,previous){
 if(pending.consumed)fail('REPLAY');
 if(!policy||!time(policy.maxRtt)||policy.maxRtt===0||policy.maxRtt>TIME_TTL)fail('TIME_POLICY');
 if(!exact(response,['payload','signature']))fail('TIME_SHAPE');
 const p=response.payload;timeShape(p);
 for(const k of ['ownerId','sessionFamilyId','installId','deviceKeyThumbprint','grantDigest','requestNonce'])if(p[k]!==pending[k])fail('TIME_BINDING');
 const key=ring.get(p.keyId);
 if(!key||key.purpose!=='TIME_ANCHOR'||key.status!=='ACTIVE'||key.publicKey.asymmetricKeyType!=='ed25519'||!time(key.notBefore)||!time(key.expiresAt)||p.serverAt<key.notBefore||p.expiresAt>key.expiresAt)fail('TIME_KEY');
 const sig=decode(response.signature,64);
 if(sig.length!==64||!verify(null,msg('TIME_ANCHOR',p),key.publicKey,sig))fail('TIME_SIGNATURE');
 if(!measurement||!time(pending.sentMono)||!time(measurement.receivedMono)||measurement.receivedMono<pending.sentMono||!pending.continuity||measurement.continuity!==pending.continuity)fail('RECONNECT');
 const rtt=measurement.receivedMono-pending.sentMono;
 if(rtt>policy.maxRtt||rtt>=p.expiresAt-p.serverAt||!time(p.serverAt+rtt))fail('RECONNECT');
 if(previous){
  if(!time(previous.serverAt)||!time(previous.monoAt)||!time(previous.lastAccepted)||!time(previous.lastMono)||pending.sentMono<previous.lastMono||previous.lastMono<previous.monoAt||previous.continuity!==pending.continuity)fail('RECONNECT');
  const lower=previous.serverAt+(pending.sentMono-previous.monoAt);
  if(!time(lower)||p.serverAt<Math.max(previous.lastAccepted,lower))fail('RECONNECT');
 }
 const anchor={serverAt:p.serverAt,monoAt:measurement.receivedMono,rtt,lastMono:measurement.receivedMono,lastAccepted:p.serverAt,continuity:pending.continuity};
 // The request nonce and anchor must be committed together by durable client CAS.
 return {consumed:true,anchor};
}
