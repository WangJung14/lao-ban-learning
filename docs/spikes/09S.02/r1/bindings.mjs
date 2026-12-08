// Versioned candidate binding. Existing Catalog v1 rightsDigest is an opaque
// independently verified pin; do not change its legacy identity algorithm.
import {createHash} from 'node:crypto';
import {canonical} from '../cf03/model.mjs';
const fail=c=>{throw Error(c)};
const exact=(x,keys)=>x&&typeof x==='object'&&!Array.isArray(x)&&Object.keys(x).length===keys.length&&keys.every(k=>Object.hasOwn(x,k));
const id=x=>typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(x);
const hex=x=>typeof x==='string'&&/^[0-9a-f]{64}$/.test(x);
const ver=x=>typeof x==='string'&&/^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$/.test(x);
const pos=x=>Number.isSafeInteger(x)&&x>0;
export const hash=x=>createHash('sha256').update(canonical(x),'utf8').digest('hex');
export function policyPayload(p){
 if(!exact(p,['normalization','quiz','generator','scheduler'])||!Object.values(p).every(ver))fail('POLICY_PIN');
 return {purpose:'LEARNING_POLICY_V2_R1',policyVersions:p};
}
export function learningRightsPayload(r){
 if(!exact(r,['learningReleaseId','contentDigest','decisionId','status','offlineAllowed'])||!id(r.learningReleaseId)||!hex(r.contentDigest)||!id(r.decisionId)||r.status!=='CLEARED'||r.offlineAllowed!==true)fail('RIGHTS_PIN');
 return {purpose:'LEARNING_RIGHTS_V2_R1',...r};
}
export function rightsPair(catalog,companion){
 if(!hex(catalog)||!hex(companion))fail('RIGHTS_PIN');
 return {catalog,companion}; // exactly CF05 scopeFor rightsDigest input
}
export function validationReportPayload(b,pins){
 if(!exact(b,['draftId','draftVersion','dependency','contextDigest'])||!id(b.draftId)||!pos(b.draftVersion)||!hex(b.contextDigest)||!exact(b.dependency,['levelId','releaseId','contentDigest'])||!id(b.dependency.levelId)||!id(b.dependency.releaseId)||!hex(b.dependency.contentDigest))fail('REPORT_BINDING');
 if(!exact(pins,['learningReleaseId','contentDigest','reviewSetDigest','policyVersions','catalogRightsDigest','learningRights'])||!id(pins.learningReleaseId)||!hex(pins.contentDigest)||!hex(pins.reviewSetDigest)||!hex(pins.catalogRightsDigest)||pins.learningRights.learningReleaseId!==pins.learningReleaseId||pins.learningRights.contentDigest!==pins.contentDigest)fail('REPORT_BINDING');
 const companion=hash(learningRightsPayload(pins.learningRights)),policyDigest=hash(policyPayload(pins.policyVersions));
 return {purpose:'LEARNING_VALIDATION_REPORT_V2_R1',...b,learningReleaseId:pins.learningReleaseId,contentDigest:pins.contentDigest,reviewSetDigest:pins.reviewSetDigest,policyVersions:pins.policyVersions,policyDigest,catalogRightsDigest:pins.catalogRightsDigest,learningRightsDigest:companion,rightsDigest:hash(rightsPair(pins.catalogRightsDigest,companion))};
}
export function approvalPayload(reportDigest,decision,editorId){
 if(!hex(reportDigest)||!id(editorId)||!exact(decision,['decisionId','reviewerId','result','active','validationReportDigest'])||!id(decision.decisionId)||!id(decision.reviewerId)||decision.reviewerId===editorId||decision.result!=='APPROVED'||decision.active!==true||decision.validationReportDigest!==reportDigest)fail('VALIDATION_STALE');
 return {purpose:'LEARNING_VALIDATION_APPROVAL_V2_R1',...decision};
}
export function publicationBindings(b,pins,decision,editorId){
 const report=validationReportPayload(b,pins),validationReportDigest=hash(report),approval=approvalPayload(validationReportDigest,decision,editorId);
 return {report,approval,validationReportDigest,validationDigest:hash(approval),rightsDigest:report.rightsDigest,learningRightsDigest:report.learningRightsDigest,policyDigest:report.policyDigest};
}
