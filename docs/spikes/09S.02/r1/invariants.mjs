// Research semantic checks after raw/profile schema validation.
import {canonical} from '../cf03/model.mjs';
const fail=x=>{throw Error(x)},eq=(a,b)=>canonical(a)===canonical(b);
export function validationDiagnostics(r){
 if(!Array.isArray(r.issues)||r.issues.length>100||!Number.isSafeInteger(r.totalIssues)||r.totalIssues<r.issues.length||r.truncated!==(r.totalIssues>r.issues.length)||r.valid!==(r.totalIssues===0)||(!r.valid&&r.issues.length===0)||(!r.valid&&r.validationReportDigest!==null))fail('DIAGNOSTICS');
 return true;
}
export function verifyReviewProjection(view,expected){
 // expected is server-derived from persisted, exact item/bundle body and latest review ledger,
 // not computed from client author payload. It includes bodyDigest and currentReview.
 if(!Array.isArray(view.reviewSubjects)||view.reviewSubjects.length!==expected.length)fail('REVIEW_PROJECTION');
 const m=new Map(expected.map(x=>[canonical(x.item),x]));
 if(m.size!==expected.length)fail('REVIEW_PROJECTION');
 for(const v of view.reviewSubjects){
  const k=canonical(v.item),e=m.get(k);
  if(!e||!eq(v,e))fail('REVIEW_PROJECTION');m.delete(k);
 }
 if(m.size)fail('REVIEW_PROJECTION');return true;
}
