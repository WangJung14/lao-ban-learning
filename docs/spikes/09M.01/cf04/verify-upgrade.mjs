// Run in CF04 folder with v6 alias installed in separate disposable copy.
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {fsrs,createEmptyCard,Rating} from 'ts-fsrs';
import {dateChrono,defineScheduler} from 'ts-fsrs-v6';
import {FSRS6Model} from 'ts-fsrs-v6/models/fsrs-6';
import {schedulerDesiredRetentionMiddleware,schedulerFuzzingMiddleware,schedulerStatsMiddleware,schedulerScheduledDaysMiddleware,schedulerLearningStepsMiddleware,schedulerMaximumIntervalMiddleware,schedulerMonotonicIntervalMiddleware} from 'ts-fsrs-v6/middlewares';
import {FSRS7Model,FSRS7_DEFAULT_WEIGHTS} from 'ts-fsrs-v6/models/fsrs-7';
import {Reschedule} from 'ts-fsrs-v6/reschedule';
import {encode,migrateV6,planModelUpgrade} from './state.mjs';
const cfg=JSON.parse(readFileSync(new URL('../../09S.02/cf03/scheduler-config.json',import.meta.url),'utf8')).config;
const w=cfg.weights.map(Number),a=fsrs({w,request_retention:Number(cfg.requestRetention),enable_fuzz:false,enable_short_term:true,learning_steps:cfg.learningSteps,relearning_steps:cfg.relearningSteps,maximum_interval:cfg.maximumInterval});
const definition=defineScheduler({model:FSRS6Model,chrono:dateChrono}).use(schedulerDesiredRetentionMiddleware,schedulerFuzzingMiddleware,schedulerStatsMiddleware,schedulerScheduledDaysMiddleware,schedulerLearningStepsMiddleware,schedulerMaximumIntervalMiddleware,schedulerMonotonicIntervalMiddleware);
const b=definition.create({config:{weights:w,fractionalDays:false,enableShortTerm:true,numRelearningSteps:1,desiredRetention:Number(cfg.requestRetention),learningSteps:cfg.learningSteps,relearningSteps:cfg.relearningSteps,enableFuzz:false,maximumInterval:cfg.maximumInterval,clearStatsOnForget:false}});
const start=new Date('2026-12-07T23:59:30Z'),fresh=createEmptyCard(start),learning=a.next(fresh,start,Rating.Good).card,review=a.next(fresh,start,Rating.Easy).card,relearning=a.next(review,review.due,Rating.Again).card;
const packageMeta=JSON.parse(readFileSync(new URL('./node_modules/ts-fsrs-v6/package.json',import.meta.url),'utf8'));assert.equal(packageMeta.version,'6.0.1');
const cases=[];for(const old of [fresh,learning,review,relearning]){
 const snapshot=encode(old,'card-'+old.state,1), migrated=migrateV6(snapshot),parsed=b.schema.card.parse(migrated);
 assert.equal(+parsed.dueAt,snapshot.card.due);assert.equal(parsed.cardId,snapshot.cardId);assert.equal(parsed.state,old.state);assert.equal(parsed.reps,old.reps);assert.equal(parsed.lapses,old.lapses);assert.equal(parsed.learningStep,old.learning_steps);assert.equal(parsed.stability,old.stability);assert.equal(parsed.difficulty,old.difficulty);assert.equal(parsed.lastReviewAt===null?null:+parsed.lastReviewAt,snapshot.card.last_review);
 for(const grade of [1,2,3,4])for(const delay of [0,86400000]){
 const now=new Date(+old.due+delay), x=a.next(old,now,grade).card, result=b.review({card:parsed,grade,now}), y=result.card;
 const diff=[];for(const [field,v,z] of [['due',+x.due,+y.dueAt],['state',x.state,y.state],['scheduledDays',x.scheduled_days,y.scheduledDays],['learningStep',x.learning_steps,y.learningStep],['reps',x.reps,y.reps],['lapses',x.lapses,y.lapses],['stability',x.stability,y.stability],['difficulty',x.difficulty,y.difficulty]])if(typeof v!=='number'||typeof z!=='number'||Math.abs(v-z)>(field==='stability'||field==='difficulty'?1e-6:0))diff.push({field,v,z});
 assert.equal(+parsed.dueAt,snapshot.card.due);assert.equal(+result.revlog.reviewTime,+now);assert.equal(+result.revlog.dueAt,+old.due);assert.equal(result.revlog.lastReviewAt===null?null:+result.revlog.lastReviewAt,snapshot.card.last_review);
 const preview=[...b.preview({card:parsed,now})].find(p=>p.grade===grade);assert.deepEqual(preview.card,y);
 assert.deepEqual(b.rollback({card:y,revlog:result.revlog}),parsed);
 cases.push({state:old.state,grade,delay,diff});
 }}
const mismatch=cases.filter(x=>x.diff.length);assert.equal(mismatch.length,4,'upgrade difference count changed; investigate');for(const x of mismatch){assert.ok([0,1].includes(x.state)&&x.grade===2);assert.deepEqual(x.diff.map(d=>d.field),['due']);assert.equal(x.diff[0].v-x.diff[0].z,30000);}console.log(JSON.stringify({status:mismatch.length?'HOLD_DIVERGENCE':'PARITY_MATCH',package:packageMeta.version,model:'FSRS-6',cases:cases.length,matching:cases.length-mismatch.length,mismatches:mismatch,scope:'synthetic API migration, no persisted writes; FSRS-7 not executed'}));

const seven=defineScheduler({model:FSRS7Model,chrono:dateChrono}).use(schedulerDesiredRetentionMiddleware,schedulerFuzzingMiddleware,schedulerStatsMiddleware,schedulerScheduledDaysMiddleware,schedulerLearningStepsMiddleware,schedulerMaximumIntervalMiddleware,schedulerMonotonicIntervalMiddleware).create({config:{weights:FSRS7_DEFAULT_WEIGHTS,fractionalDays:true,enableShortTerm:true,desiredRetention:Number(cfg.requestRetention),learningSteps:cfg.learningSteps,relearningSteps:cfg.relearningSteps,enableFuzz:false,maximumInterval:cfg.maximumInterval,clearStatsOnForget:false}});
assert.equal(FSRS7_DEFAULT_WEIGHTS.length,34);
const replayCases=[];let rejected=0;
for(const grades of [[4],[3],[3,3,3,1],[1,3,3,4,2,1,3]]){
 let old=createEmptyCard(start),events=[];
 for(const grade of grades){const at=new Date(+old.due+(events.length?60000:0));events.push({rating:grade,at:+at});old=a.next(old,at,grade).card;}
 const snapshot=encode(old,'replay-'+replayCases.length,1),before=JSON.stringify({snapshot,events}),converted=migrateV6(snapshot);
 planModelUpgrade(snapshot,{complete:true,events});
 const replayHistory=events.map(e=>({rating:e.rating,reviewTime:new Date(e.at)}));
 const {memoryState}=new Reschedule(seven).replay({history:replayHistory});
 assert.ok(memoryState.stability>0&&memoryState.stabilityFast>0&&Number.isFinite(memoryState.difficulty));
 const migrated=seven.schema.card.parse({...converted,...memoryState});
 assert.equal(+migrated.dueAt,snapshot.card.due);assert.equal(+migrated.lastReviewAt,snapshot.card.last_review);
 for(const k of ['cardId','state','scheduleStatus','reps','lapses','learningStep','scheduledDays'])assert.equal(migrated[k],converted[k]);
 const next=seven.review({card:migrated,grade:3,now:new Date(migrated.dueAt)}).card;assert.ok(+next.dueAt>+migrated.dueAt);
 assert.equal(JSON.stringify({snapshot,events}),before);
 for(const history of [{complete:false,events},{complete:true,events:events.slice(1)},{complete:true,events:events.map((e,i)=>i?e:{...e,rating:0})},{complete:true,events:events.map((e,i)=>i===events.length-1?{...e,at:e.at+1}:e)}]){assert.throws(()=>planModelUpgrade(snapshot,history),/HISTORY/);rejected++;}
 replayCases.push({events:events.length,sourceState:old.state,preservedDue:snapshot.card.due,memoryState,nextDue:+next.dueAt});
}
const empty7=seven.newCard({cardId:'new-seven',now:start});assert.equal(empty7.state,0);assert.equal(+empty7.dueAt,+start);
console.log(JSON.stringify({status:'PASS_SYNTHETIC_REPLAY',model:'FSRS-7',replayCases,rejected,newCard:true,scope:'explicit 34 upstream defaults; synthetic complete histories only; no adoption or data migration'}));
