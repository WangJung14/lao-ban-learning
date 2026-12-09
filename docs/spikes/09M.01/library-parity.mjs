// Research-only smoke/parity harness, NOT_RUN in authoring environment.
// Install exact npm package in a disposable directory; never edit mobile/.
// npm init -y && npm install --save-exact --ignore-scripts ts-fsrs@5.4.2
// node library-parity.mjs
import assert from 'node:assert/strict';
import { fsrs, createEmptyCard, Rating, State, FSRSVersion } from 'ts-fsrs';
const w=[0.212,1.2931,2.3065,8.2956,6.4133,0.8334,3.0194,0.001,1.8722,0.1666,0.796,1.4835,0.0614,0.2629,1.6483,0.6014,1.8729,0.5425,0.0912,0.0658,0.1542];
const config={w,request_retention:0.9,enable_fuzz:false,enable_short_term:true,learning_steps:['1m','10m'],relearning_steps:['10m'],maximum_interval:36500};
assert.match(FSRSVersion,/5\.4\.2.*FSRS-6/);
const f=fsrs(config), start=new Date('2022-12-29T12:30:00.000Z');
const initial=f.repeat(createEmptyCard(start),start);
const grades=[Rating.Again,Rating.Hard,Rating.Good,Rating.Easy];
assert.deepEqual(grades.map(g=>initial[g].card.stability),[.212,1.2931,2.3065,8.2956]);
assert.deepEqual(grades.map(g=>initial[g].card.difficulty),[6.4133,5.11217071,2.11810397,1]);
assert.deepEqual(grades.map(g=>initial[g].card.state),[State.Learning,State.Learning,State.Learning,State.Review]);
assert.deepEqual(grades.map(g=>(+initial[g].card.due-+start)/60000),[1,6,10,11520]);
let card=createEmptyCard(start),now=start;
const intervals=[];
for(const g of [3,3,3,3,3,3,1,1,3,3,3,3,3]){
 const preview=f.repeat(card,now)[g], next=f.next(card,now,g);
 assert.deepEqual(next,preview);
 assert.deepEqual(f.rollback(next.card,next.log),card);
 card=next.card;intervals.push(card.scheduled_days);now=card.due;
}
assert.deepEqual(intervals,[0,2,11,46,163,498,0,0,2,4,7,12,21]);
for(const short of [true,false]){
 const s=fsrs({...config,enable_short_term:short});let m=null;
 [1,3,3,3,3,3].forEach((g,i)=>{m=s.next_state(m,[0,0,1,3,8,21][i],g);});
 assert.ok(Math.abs(m.stability-(short?53.62691:53.335106))<.00005);
 assert.ok(Math.abs(m.difficulty-6.3574867)<.00005);
}
// Round-trip serialization and subsequent transition, not a v5→v6 upgrade test.
const rehydrated=JSON.parse(JSON.stringify(card));
rehydrated.due=new Date(rehydrated.due);rehydrated.last_review=new Date(rehydrated.last_review);
assert.deepEqual(f.next(rehydrated,now,Rating.Good),f.next(card,now,Rating.Good));
console.log(JSON.stringify({status:'PASS',library:FSRSVersion,scope:'v5 initial, interval chain, memory, rollback, preview and JSON round-trip; v6 and devices NOT_RUN'}));
