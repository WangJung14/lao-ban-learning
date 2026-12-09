// Research only. Test keys generated in memory. No production issuer, native proof or deployed API.
import {createHash,sign,verify,randomBytes,createCipheriv,createDecipheriv} from 'node:crypto';
import {canonical} from '../../09S.02/cf03/model.mjs';
import {parseRaw} from '../../09S.02/cf03/boundary.mjs';
const fail=x=>{throw Error(x)};
const equal=(a,b)=>canonical(a)===canonical(b);
const exact=(o,keys)=>o&&typeof o==='object'&&!Array.isArray(o)&&Object.keys(o).length===keys.length&&keys.every(k=>Object.hasOwn(o,k));
const id=x=>typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(x);
const hex=x=>typeof x==='string'&&/^[0-9a-f]{64}$/.test(x);
const version=x=>typeof x==='string'&&/^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$/.test(x);
const instant=x=>Number.isSafeInteger(x)&&x>=0;
const seq=x=>instant(x)&&x>0;
export const PILOT_LEASE_MS=259200000, PACKAGE_CAP=33554432;
export function combinedBudget(catalog,companion){if(!seq(catalog)||!seq(companion)||catalog>PACKAGE_CAP||companion>PACKAGE_CAP||catalog+companion>PACKAGE_CAP)fail('BUDGET');return catalog+companion;}
const bytes=(s,max)=>{if(typeof s!=='string'||s.length>Math.ceil(max*4/3)||!s.length||!/^[A-Za-z0-9_-]+$/.test(s))fail('ENCODING');const b=Buffer.from(s,'base64url');if(b.length>max||b.toString('base64url')!==s)fail('ENCODING');return b};
const sha=b=>createHash('sha256').update(b).digest('hex');
export const digest=x=>sha(Buffer.from(canonical(x),'utf8'));
export const thumbprint=k=>{if(k.asymmetricKeyType!=='ec'||k.asymmetricKeyDetails?.namedCurve!=='prime256v1')fail('DEVICE_KEY');return sha(k.export({type:'spki',format:'der'}));};
const domain=p=>Buffer.from('LAOBAN-CF05-RESEARCH/v1/'+p+'\0','ascii');
const message=(p,b)=>Buffer.concat([domain(p),b]);
const common=['schemaVersion','purpose','issuer','audience','environment','keyId','issuedAt','expiresAt'];
const scopeKeys=['levelId','catalogReleaseId','catalogContentDigest','learningReleaseId','learningContentDigest','descriptorDigest','activationSequence','rightsDigest'];
const artifactKeys=['packageId','contentDigest','rightsDigest','manifestSha256','archiveSha256','archiveBytes','expandedBytes'];
const artifact=a=>exact(a,artifactKeys)&&id(a.packageId)&&['contentDigest','rightsDigest','manifestSha256','archiveSha256'].every(k=>hex(a[k]))&&['archiveBytes','expandedBytes'].every(k=>seq(a[k])&&a[k]<=33554432);
export function validateClaims(p,purpose){
 const tail=purpose==='LEARNING_DISTRIBUTION'?['levelId','learningReleaseId','dependency','activationSequence','catalog','companion']:purpose==='OFFLINE_LEARNING'?['grantId','ownerId','sessionFamilyId','installId','deviceKeyThumbprint','scope','policyVersion','notBefore','permittedActions','grantSequence']:null;
 if(!tail||!exact(p,[...common,...tail])||p.schemaVersion!==1||p.purpose!==purpose||p.issuer!=='laoban-test'||p.audience!=='laoban-mobile-test'||p.environment!=='test'||!version(p.keyId)||!instant(p.issuedAt)||!instant(p.expiresAt)||p.expiresAt<=p.issuedAt)fail('CLAIMS');
 if(purpose==='LEARNING_DISTRIBUTION'){
  if(!id(p.levelId)||!id(p.learningReleaseId)||!seq(p.activationSequence)||!exact(p.dependency,['levelId','releaseId','contentDigest'])||p.levelId!==p.dependency.levelId||!id(p.dependency.releaseId)||!hex(p.dependency.contentDigest)||!artifact(p.catalog)||!artifact(p.companion)||p.catalog.contentDigest!==p.dependency.contentDigest||p.catalog.packageId===p.companion.packageId)fail('DESCRIPTOR');
  combinedBudget(p.catalog.expandedBytes,p.companion.expandedBytes);
 }else{
  const s=p.scope;if(!['grantId','ownerId','sessionFamilyId','installId'].every(k=>id(p[k]))||!hex(p.deviceKeyThumbprint)||!version(p.policyVersion)||!instant(p.notBefore)||p.notBefore<p.issuedAt||p.notBefore>=p.expiresAt||!seq(p.grantSequence)||!equal(p.permittedActions,['CORE_LEARNING'])||!exact(s,scopeKeys)||!['levelId','catalogReleaseId','learningReleaseId'].every(k=>id(s[k]))||!['catalogContentDigest','learningContentDigest','descriptorDigest','rightsDigest'].every(k=>hex(s[k]))||!seq(s.activationSequence))fail('GRANT');
  if(p.expiresAt-p.issuedAt>PILOT_LEASE_MS)fail('LEASE_CAP');
 }
 return p;
}
export function signBytes(raw,purpose,keyId,key){
 if(key.asymmetricKeyType!=='ed25519')fail('KEY_TYPE');
 const b=Buffer.from(raw,'utf8');return {payloadBase64url:b.toString('base64url'),signatureBase64url:sign(null,message(purpose,b),key).toString('base64url'),algorithm:'Ed25519',keyId};
}
export const envelope=(p,key)=>signBytes(canonical(p),p.purpose,p.keyId,key);
export function openEnvelope(raw,purpose,ring){
 const e=typeof raw==='string'?parseRaw(raw):fail('RAW_REQUIRED');
 if(!exact(e,['payloadBase64url','signatureBase64url','algorithm','keyId'])||e.algorithm!=='Ed25519'||!version(e.keyId))fail('ENVELOPE');
 const key=ring.get(e.keyId);
 if(!key||key.purpose!==purpose||key.status!=='ACTIVE'||key.publicKey.asymmetricKeyType!=='ed25519')fail('KEY');
 const payload=bytes(e.payloadBase64url,12288),sig=bytes(e.signatureBase64url,64);
 if(sig.length!==64||!verify(null,message(purpose,payload),key.publicKey,sig))fail('SIGNATURE');
 let rawPayload;try{rawPayload=new TextDecoder('utf-8',{fatal:true,ignoreBOM:true}).decode(payload)}catch{fail('UTF8')}
 const p=parseRaw(rawPayload);
 if(canonical(p)!==rawPayload)fail('CANONICAL');
 validateClaims(p,purpose);
 if(p.keyId!==e.keyId||p.issuedAt<key.notBefore||p.expiresAt>key.expiresAt)fail('KEY_BINDING');
 return p;
}
export function scopeFor(d){return {levelId:d.levelId,catalogReleaseId:d.dependency.releaseId,catalogContentDigest:d.catalog.contentDigest,learningReleaseId:d.learningReleaseId,learningContentDigest:d.companion.contentDigest,descriptorDigest:digest(d),activationSequence:d.activationSequence,rightsDigest:digest({catalog:d.catalog.rightsDigest,companion:d.companion.rightsDigest})};}
export function leaseEnd(now,limits){if(!instant(now)||!Array.isArray(limits)||limits.length!==4||limits.some(x=>!instant(x)))fail('LIMIT');if(!instant(now+PILOT_LEASE_MS))fail('LIMIT');const end=Math.min(now+PILOT_LEASE_MS,...limits);if(end<=now)fail('LIMIT');return end;}
const challengeFields=['challengeId','nonce','ownerId','sessionFamilyId','installId','deviceKeyThumbprint','descriptorDigest','policyVersion','issuedAt','expiresAt'];
export function newChallenge(binding,now,expiresAt){const c={...binding,nonce:randomBytes(32).toString('hex'),issuedAt:now,expiresAt};if(!exact(c,challengeFields)||!['challengeId','ownerId','sessionFamilyId','installId'].every(k=>id(c[k]))||!['nonce','deviceKeyThumbprint','descriptorDigest'].every(k=>hex(c[k]))||!version(c.policyVersion)||!instant(now)||!instant(expiresAt)||expiresAt<=now)fail('CHALLENGE');return c;}
export function deviceProof(challenge,privateKey){return sign('sha256',message('DEVICE_PROOF',Buffer.from(canonical(challenge))),privateKey).toString('base64url');}
export function consumeChallenge(state,request,live,publicKey,now){
 if(!exact(request,['challengeId','proof','descriptorDigest','installId','deviceKeyThumbprint','policyVersion']))fail('REQUEST');
 const c=state.challenge;
 if(state.consumed)fail('REPLAY');
 if(!live.active||!live.rightsAllowed||!live.deviceRegistered)fail('AUTH');
 if(!instant(now)||now<c.issuedAt||now>=c.expiresAt)fail('CHALLENGE_TIME');
 for(const k of ['challengeId','descriptorDigest','installId','deviceKeyThumbprint','policyVersion'])if(request[k]!==c[k])fail('CHALLENGE_BINDING');
 for(const k of ['ownerId','sessionFamilyId','installId','deviceKeyThumbprint','descriptorDigest','policyVersion'])if(live[k]!==c[k])fail('LIVE_BINDING');
 if(thumbprint(publicKey)!==c.deviceKeyThumbprint)fail('DEVICE_KEY');
 const sig=bytes(request.proof,80);
 if(!verify('sha256',message('DEVICE_PROOF',Buffer.from(canonical(c))),publicKey,sig))fail('PROOF');
 return {...state,consumed:true};
}
export function trustedBounds(anchor,observation,policy){
 if(!anchor||!observation||!policy||!seq(policy.maxRtt)||!instant(policy.wallTolerance)||!instant(policy.maxAge)||!instant(anchor.serverAt)||!instant(anchor.monoAt)||!instant(anchor.rtt)||anchor.rtt>policy.maxRtt||!instant(anchor.lastMono)||!instant(anchor.lastAccepted)||anchor.lastMono<anchor.monoAt||!instant(observation.mono)||!instant(observation.wall)||!anchor.continuity||observation.continuity!==anchor.continuity||observation.keyPossessed!==true||observation.continuityVerified!==true||observation.mono<anchor.lastMono)fail('RECONNECT');
 const elapsed=observation.mono-anchor.monoAt,lower=anchor.serverAt+elapsed,upper=lower+anchor.rtt;
 if(!instant(lower)||!instant(upper)||elapsed>policy.maxAge||lower<anchor.lastAccepted||observation.wall<lower-policy.wallTolerance||observation.wall>upper+policy.wallTolerance)fail('RECONNECT');
 return {lower,upper};
}
export function authorize({grantRaw,descriptorRaw,ring,registry,observation,policy,expectedAction}){
 const d=openEnvelope(descriptorRaw,'LEARNING_DISTRIBUTION',ring),g=openEnvelope(grantRaw,'OFFLINE_LEARNING',ring);
 if(registry.locked||registry.revoked||registry.recoveryRequired)fail('LOCKED');
 if(expectedAction!=='CORE_LEARNING'||!g.permittedActions.includes(expectedAction))fail('ACTION');
 for(const k of ['ownerId','sessionFamilyId','installId','deviceKeyThumbprint','policyVersion'])if(g[k]!==registry[k])fail('BINDING');
 if(!equal(g.scope,scopeFor(d))||!equal(g.scope,registry.scope)||g.grantSequence!==registry.grantSequence||g.scope.activationSequence!==registry.activationSequence||digest(g)!==registry.grantDigest||!registry.packageVerified)fail('SCOPE');
 if(g.expiresAt>d.expiresAt||g.issuedAt<d.issuedAt)fail('VALIDITY');
 const {lower,upper}=trustedBounds(registry.anchor,observation,policy);
 if(lower<Math.max(g.notBefore,d.issuedAt)||upper>=Math.min(g.expiresAt,d.expiresAt))fail('EXPIRED');
 return {ownerId:g.ownerId,epoch:registry.epoch,grantDigest:digest(g),lower,upper};
}
export function lockOwner(registry){return {...registry,locked:true,epoch:registry.epoch+1,anchor:null};}
export function commitFence(before,current){if(before.ownerId!==current.ownerId||before.epoch!==current.epoch||before.grantDigest!==current.grantDigest)fail('FENCE');return true;}
// Research encrypted export only, explicitly excludes entitlement/trust and credentials.
const backupFields=['schemaVersion','ownerId','sequence','progress'];
function backupShape(p){if(!exact(p,backupFields)||p.schemaVersion!==1||!id(p.ownerId)||!seq(p.sequence)||!Array.isArray(p.progress)||p.progress.length>10000||p.progress.some(x=>!exact(x,['cardId','semanticVersion','eventDigest'])||!id(x.cardId)||!seq(x.semanticVersion)||!hex(x.eventDigest)))fail('BACKUP_SHAPE');return p;}
export function exportBackup(p,key){backupShape(p);if(!Buffer.isBuffer(key)||key.length!==32)fail('BACKUP_KEY');const iv=randomBytes(12),aad=Buffer.from('LAOBAN-CF05-PROGRESS/v1/'+p.ownerId),cipher=createCipheriv('aes-256-gcm',key,iv);cipher.setAAD(aad);const raw=Buffer.from(canonical(p));if(raw.length>262144)fail('BACKUP_SIZE');const data=Buffer.concat([cipher.update(raw),cipher.final()]);return {iv:iv.toString('base64url'),data:data.toString('base64url'),tag:cipher.getAuthTag().toString('base64url')};}
export function importBackup(e,key,ownerId,onlineVerified,minSequence){if(!onlineVerified||!id(ownerId)||!instant(minSequence))fail('RECOVERY_AUTH');if(!exact(e,['iv','data','tag'])||!Buffer.isBuffer(key)||key.length!==32)fail('BACKUP_KEY');const iv=bytes(e.iv,12),tag=bytes(e.tag,16),data=bytes(e.data,262144);if(iv.length!==12||tag.length!==16)fail('BACKUP_ENCODING');let raw;try{const d=createDecipheriv('aes-256-gcm',key,iv);d.setAAD(Buffer.from('LAOBAN-CF05-PROGRESS/v1/'+ownerId));d.setAuthTag(tag);raw=Buffer.concat([d.update(data),d.final()]).toString('utf8')}catch{fail('BACKUP_AUTH')};const p=backupShape(parseRaw(raw));if(p.ownerId!==ownerId||p.sequence<minSequence)fail('BACKUP_STALE');return {progress:p.progress,sequence:p.sequence,locked:true,recoveryRequired:true,grant:null,anchor:null};}

export function verifyArtifactBytes(artifact,archive,manifest){
 if(!Buffer.isBuffer(archive)||!Buffer.isBuffer(manifest)||archive.length!==artifact.archiveBytes||sha(archive)!==artifact.archiveSha256||sha(manifest)!==artifact.manifestSha256)fail('ARTIFACT_BYTES');
 return true;
}
// Separate test-only signed time response. Real TLS/server authentication and native monotonic measurements are not implemented.
const timeFields=['purpose','ownerId','installId','grantDigest','requestNonce','serverAt'];
export function signTimeResponse(p,key){
 if(key.asymmetricKeyType!=='ed25519'||!exact(p,timeFields)||p.purpose!=='TIME_ANCHOR')fail('TIME_RESPONSE');
 return {payload:p,signature:sign(null,message('TIME_ANCHOR',Buffer.from(canonical(p))),key).toString('base64url')};
}
export function acceptTimeResponse(response,expected,key,measurement,policy){
 if(!exact(response,['payload','signature'])||key.asymmetricKeyType!=='ed25519')fail('TIME_RESPONSE');
 const p=response.payload;
 if(!exact(p,timeFields)||p.purpose!=='TIME_ANCHOR'||!id(p.ownerId)||!id(p.installId)||!hex(p.grantDigest)||!hex(p.requestNonce)||!instant(p.serverAt))fail('TIME_RESPONSE');
 for(const k of ['ownerId','installId','grantDigest','requestNonce'])if(p[k]!==expected[k])fail('TIME_BINDING');
 const sig=bytes(response.signature,64);if(sig.length!==64||!verify(null,message('TIME_ANCHOR',Buffer.from(canonical(p))),key,sig))fail('TIME_SIGNATURE');
 if(!measurement||!instant(measurement.sentMono)||!instant(measurement.receivedMono)||measurement.receivedMono<measurement.sentMono||!measurement.continuity||!seq(policy.maxRtt)||measurement.receivedMono-measurement.sentMono>policy.maxRtt)fail('RECONNECT');
 return {serverAt:p.serverAt,monoAt:measurement.receivedMono,rtt:measurement.receivedMono-measurement.sentMono,lastMono:measurement.receivedMono,lastAccepted:p.serverAt,continuity:measurement.continuity};
}
