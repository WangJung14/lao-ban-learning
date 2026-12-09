// Isolated research, not a runtime dependency or production adapter.
const pin=Object.freeze({schemaVersion:1,library:'ts-fsrs',libraryVersion:'5.4.2',model:'FSRS-6',configDigest:'a576ace3ef77920a8ae4b1aa598636fee5f1be56c181f78b3b537cb2b133b660'});
export {pin};
const fail=code=>{throw new Error(code)};
const ints=['elapsed_days','scheduled_days','learning_steps','reps','lapses','state'];
const instant=x=>Number.isSafeInteger(x)&&x>=0&&x<=8640000000000000;
const exact=(x,keys)=>x&&typeof x==='object'&&!Array.isArray(x)&&Object.keys(x).length===keys.length&&keys.every(k=>Object.hasOwn(x,k));
const identity=x=>typeof x==='string'&&/^[A-Za-z0-9._-]{1,128}$/.test(x);
export function validateStored(s){
 if(!exact(s,['pin','cardId','semanticVersion','card'])||!exact(s.pin,Object.keys(pin))||Object.keys(pin).some(k=>s.pin[k]!==pin[k]))fail('POLICY');
 if(!identity(s.cardId)||!Number.isSafeInteger(s.semanticVersion)||s.semanticVersion<1)fail('IDENTITY');
 const c=s.card;
 if(!exact(c,['due','last_review','stability','difficulty',...ints]))fail('SHAPE');
 if(!instant(c.due)||c.last_review!==null&&!instant(c.last_review))fail('TIME');
 if(ints.some(k=>!Number.isSafeInteger(c[k])||c[k]<0)||c.state>3||c.lapses>c.reps||c.scheduled_days>36500)fail('COUNTER');
 if(!Number.isFinite(c.stability)||!Number.isFinite(c.difficulty))fail('MEMORY');
 if(c.state===0){if(c.stability!==0||c.difficulty!==0||c.reps!==0||c.lapses!==0||c.last_review!==null||c.elapsed_days!==0||c.scheduled_days!==0||c.learning_steps!==0)fail('NEW_STATE')}
 else if(c.stability<=0||c.difficulty<1||c.difficulty>10||c.reps===0||c.last_review===null||c.due<c.last_review)fail('REVIEW_STATE');
 return s;
}
export function encode(card,cardId,semanticVersion){
 const c={due:+card.due,last_review:card.last_review==null?null:+card.last_review,stability:card.stability,difficulty:card.difficulty};
 for(const k of ints)c[k]=card[k];
 return validateStored({pin:{...pin},cardId,semanticVersion,card:c});
}
export function decode(stored){const c=validateStored(stored).card;const out={...c,due:new Date(c.due)};if(c.last_review===null)delete out.last_review;else out.last_review=new Date(c.last_review);return out;}
export function migrateV6(stored){const s=validateStored(stored),c=s.card;return {cardId:s.cardId,dueAt:new Date(c.due),lastReviewAt:c.last_review===null?null:new Date(c.last_review),stability:c.stability,difficulty:c.difficulty,state:c.state,scheduleStatus:['new','learning','review','learning'][c.state],scheduledDays:c.scheduled_days,learningStep:c.learning_steps,reps:c.reps,lapses:c.lapses};}
export function planModelUpgrade(stored,history){validateStored(stored);if(stored.card.state!==0&&(!history||history.complete!==true||!Array.isArray(history.events)||history.events.length!==stored.card.reps||history.events.length===0))fail('HISTORY_REQUIRED');if(history?.events?.some((e,i,a)=>!instant(e.at)||![1,2,3,4].includes(e.rating)||i>0&&e.at<=a[i-1].at))fail('HISTORY_INVALID');if(stored.card.state!==0&&history.events.at(-1).at!==stored.card.last_review)fail('HISTORY_INVALID');return {status:'REVIEW_REQUIRED',preserveDue:stored.card.due,sourceModel:'FSRS-6',targetModel:'FSRS-7'};}
export function utcDays(a,b){if(!instant(a)||!instant(b)||b<a)fail('TIME');return Math.floor(b/86400000)-Math.floor(a/86400000);}
