// Research-only V2 candidate. Never trust reviewer or catalog context from a client.
import {createHash} from 'node:crypto';
import {readFileSync,lstatSync,readdirSync} from 'node:fs';
import {join} from 'node:path';
import {canonical} from '../cf03/model.mjs';
import {parseRaw} from '../cf03/boundary.mjs';
import {finalClosure} from '../final/profile.mjs';
import {loadFramed,framingNames} from '../../09R.01/cf07/framing.mjs';
import {openEnvelope,verifyArtifactBytes} from '../../09R.05/cf05/security.mjs';
export const CAP=33554432, RECORD=262144;
export const sha=b=>createHash('sha256').update(b).digest('hex');
export const digest=x=>sha(Buffer.from(canonical(x)));
const fail=c=>{throw Error(c)}, eq=(a,b)=>canonical(a)===canonical(b);
const exact=(x,ks)=>x&&typeof x==='object'&&!Array.isArray(x)&&Object.keys(x).length===ks.length&&ks.every(k=>Object.hasOwn(x,k));
const id=x=>typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(x);
const hex=x=>typeof x==='string'&&/^[0-9a-f]{64}$/.test(x);
const positive=x=>Number.isSafeInteger(x)&&x>0;
const version=x=>typeof x==='string'&&/^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$/.test(x);
const versionKeys=['major','minor','patch'], policyKeys=['normalization','quiz','generator','scheduler'];
const app=v=>exact(v,versionKeys)&&versionKeys.every(k=>Number.isInteger(v[k])&&v[k]>=0&&v[k]<=9999);
const policies=v=>exact(v,policyKeys)&&policyKeys.every(k=>version(v[k]));
const dependency=v=>exact(v,['levelId','releaseId','contentDigest'])&&id(v.levelId)&&id(v.releaseId)&&hex(v.contentDigest);
const timestamp=v=>typeof v==='string'&&/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z$/.test(v)&&Number.isFinite(Date.parse(v))&&new Date(v).toISOString()===v;
const collections=['targets','readings','rubrics','templates','cards','policies','compatibility'];
export const capability='CORE_DEFINITIONS_V2_FRAMED';
export const contextDigest=ctx=>digest({purpose:'CATALOG_CONTEXT_V2_CANDIDATE',context:ctx});
function noReview(row){const {review,...body}=row;return body}
function* subjects(c){
 for(const k of collections)for(const row of c[k]){
  if(k==='templates')for(const bundle of row.bundles)yield {kind:'bundles',subject:{template:row.ref,bundle:bundle.ref},row:bundle};
  yield {kind:k,subject:k==='compatibility'?row.card:row.ref,row};
 }
}
export function reviewPayload(binding,kind,subject,row){
 return {purpose:'LEARNING_ITEM_REVIEW_V2_CANDIDATE',...binding,kind,subject,bodyDigest:digest(noReview(row))};
}
// Test-only fixture producer is elsewhere. Ledger is an independently trusted server input.
export function validateReviews(c,ctx,binding,ledger,editorId){
 if(!exact(binding,['draftId','draftVersion','dependency','contextDigest'])||!id(binding.draftId)||!positive(binding.draftVersion)||!eq(binding.dependency,c.dependency)||binding.contextDigest!==contextDigest(ctx)||!id(editorId))fail('REVIEW_BINDING');
 const seen=new Set(),receipts=[];
 for(const {kind,subject,row} of subjects(c)){
  const rv=row.review;
  if(!exact(rv,['reviewId','reviewDigest'])||!id(rv.reviewId)||!hex(rv.reviewDigest)||seen.has(rv.reviewId))fail('REVIEW_ID');
  seen.add(rv.reviewId);
  const actual=ledger.get(rv.reviewId);
  if(!actual||!exact(actual,['reviewId','reviewerId','decision','active','payload'])||actual.reviewId!==rv.reviewId||!id(actual.reviewerId)||actual.reviewerId===editorId||actual.decision!=='APPROVED'||actual.active!==true)fail('REVIEW_AUTH');
  const expected=reviewPayload(binding,kind,subject,row);
  if(!eq(actual.payload,expected)||digest(actual)!==rv.reviewDigest)fail('REVIEW_STALE');
  receipts.push({reviewId:rv.reviewId,reviewDigest:rv.reviewDigest});
 }
 // Order explicitly fixed by review ID, not DB iteration. Extra old reviews never count.
 receipts.sort((a,b)=>a.reviewId<b.reviewId?-1:a.reviewId>b.reviewId?1:0);
 return {count:receipts.length,digest:digest({purpose:'LEARNING_REVIEW_SET_V2_CANDIDATE',receipts})};
}
export function draftContentDigest(c,ctx){
 return digest({purpose:'LEARNING_DRAFT_V2_CANDIDATE',definitions:c,contextDigest:contextDigest(ctx)});
}
export function validatePublication(c,ctx,binding,ledger,editorId,inventory,policyPins,approval){
 if(finalClosure(c,ctx,inventory)!=='OK')fail('CLOSURE');
 const review=validateReviews(c,ctx,binding,ledger,editorId);
 if(!policies(policyPins)||c.readings.some(r=>r.normalizationVersion!==policyPins.normalization)||c.rubrics.some(r=>r.normalizationVersion!==policyPins.normalization)||c.templates.some(t=>t.generatorVersion!==policyPins.generator)||c.policies.some(p=>p.policyVersion!==policyPins.scheduler))fail('POLICY_PIN');
 const expected={purpose:'LEARNING_VALIDATION_V2_CANDIDATE',...binding,contentDigest:draftContentDigest(c,ctx),reviewSetDigest:review.digest,policyVersions:policyPins};
 if(!approval||!exact(approval,['payload','reviewerId','decision','active'])||!id(approval.reviewerId)||approval.reviewerId===editorId||approval.active!==true||approval.decision!=='APPROVED'||!eq(approval.payload,expected))fail('VALIDATION_STALE');
 return {contentDigest:expected.contentDigest,reviewSetDigest:review.digest,validationDigest:digest(approval),policyVersions:policyPins,reviewCount:review.count};
}
export const manifestKeys=['kind','schemaVersion','packageId','learningReleaseId','contentVersion','dependency','contextDigest','contentDigest','reviewSetDigest','validationDigest','capabilities','minAppVersion','policyVersions','createdAt','frameManifestSha256','entries'];
export const paths=['manifest.json',...framingNames]; // manifest.json is CF07 inner frame
export function manifestShape(m){
 if(!exact(m,manifestKeys)||m.kind!=='LEARNING'||m.schemaVersion!==2||!id(m.packageId)||!id(m.learningReleaseId)||!version(m.contentVersion)||!dependency(m.dependency)||!['contextDigest','contentDigest','reviewSetDigest','validationDigest','frameManifestSha256'].every(k=>hex(m[k]))||!eq(m.capabilities,[capability])||!exact(m.minAppVersion,['android','ios'])||!app(m.minAppVersion.android)||!app(m.minAppVersion.ios)||!policies(m.policyVersions)||!timestamp(m.createdAt)||!Array.isArray(m.entries)||m.entries.length!==paths.length)fail('MANIFEST');
 let total=0;
 for(let i=0;i<paths.length;i++){
  const e=m.entries[i];
  if(!exact(e,['path','sha256','sizeBytes'])||e.path!==paths[i]||!hex(e.sha256)||!Number.isSafeInteger(e.sizeBytes)||e.sizeBytes<0||e.sizeBytes>CAP)fail('ENTRY');
  total+=e.sizeBytes;if(total>CAP)fail('BUDGET');
 }
 if(m.entries[0].sha256!==m.frameManifestSha256)fail('FRAME_PIN');
 return total;
}
export function negotiate(request,m){
 manifestShape(m);
 if(!exact(request,['platform','appVersion','supportedFormats','capabilities','policyVersions'])||!['android','ios'].includes(request.platform)||!app(request.appVersion)||!Array.isArray(request.supportedFormats)||!request.supportedFormats.length||request.supportedFormats.length>2||new Set(request.supportedFormats).size!==request.supportedFormats.length||request.supportedFormats.some(x=>![1,2].includes(x))||!Array.isArray(request.capabilities)||request.capabilities.length>2||new Set(request.capabilities).size!==request.capabilities.length||request.capabilities.some(x=>!['CORE_DEFINITIONS',capability].includes(x))||!policies(request.policyVersions))fail('NEGOTIATION');
 const v=m.minAppVersion[request.platform];let cmp=0;for(const k of versionKeys)if(cmp===0)cmp=Math.sign(request.appVersion[k]-v[k]);
 if(cmp<0||!request.supportedFormats.includes(2)||!request.capabilities.includes(capability)||!eq(request.policyVersions,m.policyVersions))fail('INCOMPATIBLE');
 return true;
}
export function combinedBudget(catalog,companion){
 if(!positive(catalog)||!positive(companion)||catalog>CAP||companion>CAP||catalog+companion>CAP)fail('BUDGET');
 return catalog+companion;
}
export function readCanonical(raw){
 if(!Buffer.isBuffer(raw)||raw.length>RECORD)fail('RAW_BOUND');
 const s=new TextDecoder('utf-8',{fatal:true,ignoreBOM:true}).decode(raw),x=parseRaw(s);
 if(canonical(x)!==s)fail('CANONICAL');return x;
}
function bounded(dir,name,max){
 const p=join(dir,name),s=lstatSync(p);if(!s.isFile()||s.isSymbolicLink()||s.size>max)fail('FILE_BOUND');
 const raw=readFileSync(p);if(raw.length!==s.size||raw.length>max)fail('FILE_BOUND');return raw;
}
// This is a post-extraction, quiescent staging check. ZIP validation is separate.
// trustedCatalog and trustedPublication must come from verified catalog and server ledger,
// not from this companion or a request body.
export function verifyDistribution({rawDescriptor,ring,now,request,dir,archive,trustedCatalog,trustedPublication,inventory}){
 const d=openEnvelope(rawDescriptor,'LEARNING_DISTRIBUTION',ring);
 if(!Number.isSafeInteger(now)||now<d.issuedAt||now>=d.expiresAt)fail('DESCRIPTOR_TIME');
 if(!trustedCatalog||!eq(d.dependency,trustedCatalog.dependency)||!eq(d.catalog,trustedCatalog.artifact)||trustedCatalog.rightsAllowed!==true)fail('CATALOG_PIN');
 if(!trustedPublication||trustedPublication.rightsAllowed!==true||trustedPublication.learningReleaseId!==d.learningReleaseId||trustedPublication.activationSequence!==d.activationSequence||trustedPublication.rightsDigest!==d.companion.rightsDigest)fail('PUBLICATION_PIN');
 const raw=bounded(dir,'learning-manifest.json',RECORD);
 verifyArtifactBytes(d.companion,archive,raw);
 const m=readCanonical(raw),declared=manifestShape(m);
 if(m.packageId!==d.companion.packageId||m.learningReleaseId!==d.learningReleaseId||!eq(m.dependency,d.dependency)||m.contentDigest!==d.companion.contentDigest||m.contextDigest!==contextDigest(trustedCatalog.context)||m.contentDigest!==trustedPublication.contentDigest||m.reviewSetDigest!==trustedPublication.reviewSetDigest||m.validationDigest!==trustedPublication.validationDigest||!eq(m.policyVersions,trustedPublication.policyVersions))fail('MANIFEST_BINDING');
 negotiate(request,m);
 if(!eq(readdirSync(dir).sort(),['learning-manifest.json',...paths].sort()))fail('ENTRY_SET');
 if(declared+raw.length!==d.companion.expandedBytes)fail('EXPANDED_SIZE');
 combinedBudget(d.catalog.expandedBytes,d.companion.expandedBytes);
 for(const e of m.entries){const b=bounded(dir,e.path,e.sizeBytes);if(b.length!==e.sizeBytes||sha(b)!==e.sha256)fail('ENTRY_HASH')}
 const loaded=loadFramed(dir,m.frameManifestSha256);
 if(!eq(loaded.ctx,trustedCatalog.context)||!eq(loaded.input.dependency,m.dependency)||draftContentDigest(loaded.input,loaded.ctx)!==m.contentDigest)fail('CONTENT_PIN');
 if(finalClosure(loaded.input,loaded.ctx,inventory)!=='OK')fail('CLOSURE');
 return {manifest:m,contentDigest:m.contentDigest,expandedBytes:declared+raw.length,combinedBytes:combinedBudget(d.catalog.expandedBytes,d.companion.expandedBytes)};
}
