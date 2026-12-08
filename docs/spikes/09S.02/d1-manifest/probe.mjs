import assert from 'node:assert/strict';
import {readFileSync,writeFileSync,mkdirSync,unlinkSync} from 'node:fs';
import {join} from 'node:path';
import {generateKeyPairSync} from 'node:crypto';
import {canonical} from '../cf03/model.mjs';
import {validationReportPayload,hash} from '../r1/bindings.mjs';
import {framingNames} from '../../09R.01/cf07/framing.mjs';
import {envelope} from '../../09R.05/cf05/security.mjs';
import {CAP,sha,digest,contextDigest,reviewPayload,validateReviews,validatePublication,draftContentDigest,manifestShape,negotiate,combinedBudget,verifyDistribution,capability} from './contract.mjs';
const [mode,fixture,dir,zip]=process.argv.slice(2),copy=x=>JSON.parse(JSON.stringify(x));
const inv=JSON.parse(readFileSync(new URL('../cf03/inventory.json',import.meta.url),'utf8')).bases;
const id=n=>'10000000-0000-4000-8000-'+String(n).padStart(12,'0');
const {input:c,ctx}=JSON.parse(readFileSync(fixture,'utf8'));
const editorId=id(1),reviewerId=id(2),binding={draftId:id(3),draftVersion:7,dependency:c.dependency,contextDigest:contextDigest(ctx)};
const policyVersions={normalization:c.readings[0].normalizationVersion,quiz:'test-quiz-1',generator:c.templates[0].generatorVersion,scheduler:c.policies[0].policyVersion};
const ledger=new Map(),bodyRows=[];let n=100;
function approve(kind,subject,row){
 const reviewId=id(n++),record={reviewId,reviewerId,decision:'APPROVED',active:true,payload:reviewPayload(binding,kind,subject,row)};
 const {review:ignored,...body}=row;
 bodyRows.push({body:JSON.parse(JSON.stringify(body)),record});
 ledger.set(reviewId,record);row.review={reviewId,reviewDigest:digest(record)};
}
for(const k of ['targets','readings','rubrics','templates','cards','policies','compatibility'])for(const row of c[k]){
 if(k==='templates')for(const b of row.bundles)approve('bundles',{template:row.ref,bundle:b.ref},b);
 approve(k,k==='compatibility'?row.card:row.ref,row);
}
const reviews=validateReviews(c,ctx,binding,ledger,editorId);
const cd=draftContentDigest(c,ctx);
const rights={learningReleaseId:id(11),catalogRightsDigest:'b'.repeat(64),learningRights:{learningReleaseId:id(11),contentDigest:cd,decisionId:id(13),status:'CLEARED',offlineAllowed:true}};
const report=validationReportPayload(binding,{...rights,contentDigest:cd,reviewSetDigest:reviews.digest,policyVersions});
const approval={decisionId:id(14),reviewerId,result:'APPROVED',active:true,validationReportDigest:hash(report)};
const pub=validatePublication(c,ctx,binding,ledger,editorId,inv,policyVersions,approval,rights);
let cases=0;
function reject(name,fn,code){assert.throws(fn,e=>e.message===code,name);cases++}
const rv=c.targets[0].review.reviewId;
if(mode==='prepare'){
 mkdirSync(dir,{recursive:true});
 const entries=[];
 for(const name of framingNames){
  const key=name.slice(0,-7);
  const raw=Buffer.from(name==='header.json'?canonical({schemaVersion:2,dependency:c.dependency,contextDependency:ctx.dependency,kinds:ctx.kinds}):(c[key]??ctx[key]).map(x=>canonical(x)+'\n').join(''));
  writeFileSync(join(dir,name),raw);entries.push({path:name,sha256:sha(raw),sizeBytes:raw.length,count:name==='header.json'?1:(c[key]??ctx[key]).length});
 }
 const inner=Buffer.from(canonical({schemaVersion:1,entries}));writeFileSync(join(dir,'manifest.json'),inner);
 const m={kind:'LEARNING',schemaVersion:2,packageId:id(10),learningReleaseId:id(11),contentVersion:'test-v2',dependency:c.dependency,contextDigest:binding.contextDigest,...Object.fromEntries(['contentDigest','reviewSetDigest','validationDigest'].map(k=>[k,pub[k]])),capabilities:[capability],minAppVersion:{android:{major:1,minor:2,patch:0},ios:{major:1,minor:3,patch:0}},policyVersions,createdAt:'2026-12-07T00:00:00.000Z',frameManifestSha256:sha(inner),entries:[{path:'manifest.json',sha256:sha(inner),sizeBytes:inner.length},...entries.map(({count,...e})=>e)]};
 manifestShape(m);writeFileSync(join(dir,'learning-manifest.json'),canonical(m));
 // Optional research-only sidecar OUTSIDE the distributable ZIP.
 if(zip)writeFileSync(zip,JSON.stringify({binding,editorId,reviewerId,rights,report,approval,publication:pub,rows:bodyRows}));
 console.log(JSON.stringify({prepared:true,reviewRecords:pub.reviewCount,targets:c.targets.length,templates:c.templates.length,contentDigest:pub.contentDigest}));
}else{
 const m=JSON.parse(readFileSync(join(dir,'learning-manifest.json'),'utf8')),raw=readFileSync(join(dir,'learning-manifest.json')),archive=readFileSync(zip);
 const bytes=manifestShape(m)+raw.length,request={platform:'android',appVersion:{major:1,minor:2,patch:0},supportedFormats:[2],capabilities:[capability],policyVersions};
 const kp=generateKeyPairSync('ed25519'),other=generateKeyPairSync('ed25519'),keyId='test-d1-descriptor';
 const ring=new Map([[keyId,{purpose:'LEARNING_DISTRIBUTION',status:'ACTIVE',publicKey:kp.publicKey,notBefore:1,expiresAt:10000}]]);
 const catalog={packageId:id(12),contentDigest:c.dependency.contentDigest,rightsDigest:'b'.repeat(64),manifestSha256:'c'.repeat(64),archiveSha256:'d'.repeat(64),archiveBytes:1000,expandedBytes:1000000};
 const companion={packageId:m.packageId,contentDigest:m.contentDigest,rightsDigest:pub.learningRightsDigest,manifestSha256:sha(raw),archiveSha256:sha(archive),archiveBytes:archive.length,expandedBytes:bytes};
 const d={schemaVersion:1,purpose:'LEARNING_DISTRIBUTION',issuer:'laoban-test',audience:'laoban-mobile-test',environment:'test',keyId,issuedAt:10,expiresAt:1000,levelId:c.dependency.levelId,learningReleaseId:m.learningReleaseId,dependency:c.dependency,activationSequence:1,catalog,companion};
 const trustedCatalog={dependency:c.dependency,artifact:catalog,context:ctx,rightsAllowed:true};
 const trustedPublication={learningReleaseId:m.learningReleaseId,activationSequence:1,rightsAllowed:true,...pub};
 const input={rawDescriptor:canonical(envelope(d,kp.privateKey)),ring,now:11,request,dir,archive,trustedCatalog,trustedPublication,inventory:inv};
 const check=over=>verifyDistribution({...input,...over}),resign=z=>canonical(envelope(z,kp.privateKey));
 const result=check({});assert.equal(result.contentDigest,pub.contentDigest);
 // Review tests use trusted ledger, never caller-declared approvals.
 let changed=copy(c);changed.targets[0].primaryGlossVi+=' revised';
 reject('post-review edit',()=>validateReviews(changed,ctx,binding,ledger,editorId),'REVIEW_STALE');
 changed=copy(c);changed.templates[0].bundles[0].options[0].display+=' revised';
 reject('nested option edit',()=>validateReviews(changed,ctx,binding,ledger,editorId),'REVIEW_STALE');
 reject('draft version',()=>validateReviews(c,ctx,{...binding,draftVersion:8},ledger,editorId),'REVIEW_STALE');
 reject('draft id',()=>validateReviews(c,ctx,{...binding,draftId:id(4)},ledger,editorId),'REVIEW_STALE');
 let l=new Map(ledger);l.delete(rv);reject('missing review',()=>validateReviews(c,ctx,binding,l,editorId),'REVIEW_AUTH');
 for(const patch of [{active:false},{decision:'REJECTED'},{reviewerId:editorId}]){
  l=new Map(ledger);l.set(rv,{...l.get(rv),...patch});reject('revoked/rejected/self review',()=>validateReviews(c,ctx,binding,l,editorId),'REVIEW_AUTH');
 }
 changed=copy(c);changed.targets[1].review=changed.targets[0].review;
 reject('replayed review',()=>validateReviews(changed,ctx,binding,ledger,editorId),'REVIEW_ID');
 reject('stale validation',()=>validatePublication(c,ctx,binding,ledger,editorId,inv,policyVersions,{...approval,validationReportDigest:'f'.repeat(64)},rights),'VALIDATION_STALE');
 reject('policy change',()=>validatePublication(c,ctx,binding,ledger,editorId,inv,{...policyVersions,scheduler:'other'},approval,rights),'POLICY_PIN');
 // Negotiation uses exact declared capabilities/policies and bounded integer triples.
 for(const patch of [{supportedFormats:[1]},{capabilities:['CORE_DEFINITIONS']},{platform:'ios'},{appVersion:{major:1,minor:1,patch:9999}},{policyVersions:{...policyVersions,quiz:'old'}}])reject('incompatible',()=>negotiate({...request,...patch},m),'INCOMPATIBLE');
 for(const patch of [{platform:'web'},{supportedFormats:[2,2]},{capabilities:[capability,capability]},{appVersion:{major:1,minor:-1,patch:0}}])reject('bad negotiation',()=>negotiate({...request,...patch},m),'NEGOTIATION');
 assert.equal(negotiate({...request,platform:'ios',appVersion:{major:1,minor:3,patch:0}},m),true);
 assert.equal(combinedBudget(CAP-1,1),CAP);reject('combined over',()=>combinedBudget(CAP,1),'BUDGET');reject('zero',()=>combinedBudget(0,1),'BUDGET');
 reject('wrong signing key',()=>check({rawDescriptor:canonical(envelope(d,other.privateKey))}),'SIGNATURE');
 reject('expired',()=>check({now:1000}),'DESCRIPTOR_TIME');
 reject('catalog revoked',()=>check({trustedCatalog:{...trustedCatalog,rightsAllowed:false}}),'CATALOG_PIN');
 reject('catalog wrong release',()=>check({trustedCatalog:{...trustedCatalog,dependency:{...c.dependency,releaseId:id(20)}}}),'CATALOG_PIN');
 reject('publication revoked',()=>check({trustedPublication:{...trustedPublication,rightsAllowed:false}}),'PUBLICATION_PIN');
 reject('activation mismatch',()=>check({trustedPublication:{...trustedPublication,activationSequence:2}}),'PUBLICATION_PIN');
 reject('stale review set',()=>check({trustedPublication:{...trustedPublication,reviewSetDigest:'f'.repeat(64)}}),'MANIFEST_BINDING');
 reject('stale validation digest',()=>check({trustedPublication:{...trustedPublication,validationDigest:'f'.repeat(64)}}),'MANIFEST_BINDING');
 reject('wrong publication policy',()=>check({trustedPublication:{...trustedPublication,policyVersions:{...policyVersions,quiz:'other'}}}),'MANIFEST_BINDING');
 reject('wrong publication content',()=>check({trustedPublication:{...trustedPublication,contentDigest:'f'.repeat(64)}}),'MANIFEST_BINDING');
 const revoked=new Map(ring);revoked.set(keyId,{...ring.get(keyId),status:'REVOKED'});reject('revoked key',()=>check({ring:revoked}),'KEY');
 reject('not yet valid',()=>check({now:9}),'DESCRIPTOR_TIME');
 reject('archive tamper',()=>check({archive:Buffer.concat([archive,Buffer.from('x')])}),'ARTIFACT_BYTES');
 reject('manifest size lie',()=>check({rawDescriptor:resign({...d,companion:{...companion,expandedBytes:bytes+1}})}),'EXPANDED_SIZE');
 const badCatalog={...catalog,expandedBytes:CAP};
 reject('signed combined over',()=>check({rawDescriptor:resign({...d,catalog:badCatalog}),trustedCatalog:{...trustedCatalog,artifact:badCatalog}}),'BUDGET');
 const target=join(dir,'targets.ndjson'),original=readFileSync(target);
 try{writeFileSync(target,Buffer.concat([original,Buffer.from('x')]));reject('changed entry',()=>check({}),'FILE_BOUND')}finally{writeFileSync(target,original)}
 const extra=join(dir,'extra.txt');try{writeFileSync(extra,'x');reject('extra entry',()=>check({}),'ENTRY_SET')}finally{unlinkSync(extra)}
 try{writeFileSync(join(dir,'learning-manifest.json'),Buffer.concat([raw,Buffer.from(' ')]));reject('manifest tamper',()=>check({}),'ARTIFACT_BYTES')}finally{writeFileSync(join(dir,'learning-manifest.json'),raw)}
 console.log(JSON.stringify({status:'PASS',negativeCases:cases,reviewRecords:pub.reviewCount,targets:c.targets.length,templates:c.templates.length,archiveBytes:archive.length,companionExpandedBytes:bytes,combinedBytes:result.combinedBytes,contentDigest:pub.contentDigest,scope:'synthetic companion ZIP; catalog artifact and trusted ledger injected, no actual issuer/rights/native proof'}));
}
