// Reproduce candidate gaps, not a deployed vulnerability or production exploit.
// Expected observations are fail-open behavior in isolated research helpers.
import assert from 'node:assert/strict';
import {generateKeyPairSync} from 'node:crypto';
import {canonical} from '../cf03/model.mjs';
import {authorize,scopeFor,envelope,digest,thumbprint,leaseEnd} from '../../09R.05/cf05/security.mjs';
const day=86400000,now=1796688000000,cap=33554432;
const id=n=>'00000000-0000-4000-8000-'+String(n).padStart(12,'0'),h=c=>c.repeat(64);
const dk=generateKeyPairSync('ed25519'),gk=generateKeyPairSync('ed25519'),device=generateKeyPairSync('ec',{namedCurve:'prime256v1'});
const ring=new Map([['desc',{purpose:'LEARNING_DISTRIBUTION',status:'ACTIVE',publicKey:dk.publicKey,notBefore:now-1,expiresAt:now+10*day}],['grant',{purpose:'OFFLINE_LEARNING',status:'ACTIVE',publicKey:gk.publicKey,notBefore:now-1,expiresAt:now+10*day}]]);
const art=(n,c,size)=>({packageId:id(n),contentDigest:h(c),rightsDigest:h('b'),manifestSha256:h('c'),archiveSha256:h('d'),archiveBytes:10,expandedBytes:size});
const common={schemaVersion:1,issuer:'laoban-test',audience:'laoban-mobile-test',environment:'test',issuedAt:now,expiresAt:now+5*day};
const d={...common,purpose:'LEARNING_DISTRIBUTION',keyId:'desc',levelId:id(1),learningReleaseId:id(2),dependency:{levelId:id(1),releaseId:id(3),contentDigest:h('a')},activationSequence:2,catalog:art(4,'a',100),companion:art(5,'e',100)};
const policy={maxRtt:50,wallTolerance:100,maxAge:10000};
function attempt(desc,days){
 const g={...common,purpose:'OFFLINE_LEARNING',keyId:'grant',grantId:id(6),ownerId:id(7),sessionFamilyId:id(8),installId:id(9),deviceKeyThumbprint:thumbprint(device.publicKey),scope:scopeFor(desc),policyVersion:'synthetic-only',notBefore:now,permittedActions:['CORE_LEARNING'],grantSequence:2,expiresAt:now+days*day};
 const anchor={serverAt:now,monoAt:100,rtt:20,lastMono:100,lastAccepted:now,continuity:'audit-process'};
 const registry={ownerId:g.ownerId,sessionFamilyId:g.sessionFamilyId,installId:g.installId,deviceKeyThumbprint:g.deviceKeyThumbprint,policyVersion:g.policyVersion,scope:g.scope,grantSequence:g.grantSequence,activationSequence:desc.activationSequence,grantDigest:digest(g),epoch:1,packageVerified:true,locked:false,revoked:false,recoveryRequired:false,anchor};
 return authorize({grantRaw:canonical(envelope(g,gk.privateKey)),descriptorRaw:canonical(envelope(desc,dk.privateKey)),ring,registry,observation:{mono:110,wall:now+10,continuity:anchor.continuity,keyPossessed:true,continuityVerified:true},policy,expectedAction:'CORE_LEARNING'});
}
assert.equal(attempt(d,3).epoch,1); // control
assert.equal(attempt(d,4).epoch,1); // signed but exceeds approved pilot duration
assert.equal(leaseEnd(now,[now+4*day,now+5*day,now+6*day,now+7*day]),now+4*day); // caller-dependent limit
assert.equal(attempt({...d,catalog:art(4,'a',cap),companion:art(5,'e',cap)},3).epoch,1); // packageVerified injected, not actual install
console.log(JSON.stringify({status:'FINDINGS_REPRODUCED',control:'3-day grant accepted',observations:[{id:'QA09-01',actual:'4-day signed grant accepted; leaseEnd caller-supplied cap',expected:'enforce explicit approved pilot ceiling at issuer and acceptance boundary'},{id:'QA09-02',actual:'64 MiB aggregate claims accepted by CF05 authorize with injected packageVerified=true',expected:'combined cap invariant or explicit verified registry contract; D1 distribution separately checks cap'}],scope:'host research only; trusted test keys and injected registry; no real user data'}));
