// Research-only independent FSRS-6 numerical experiment. Not a production scheduler.
// Model/weights and reference expectations: https://github.com/open-spaced-repetition/ts-fsrs/tree/v5.4.2 (MIT).
// Run: node reference-model.mjs > actual.json
function runSpike(){
  // Independent numerical implementation for research, not the published npm package.
  const w=[0.212,1.2931,2.3065,8.2956,6.4133,0.8334,3.0194,0.001,1.8722,0.1666,0.796,1.4835,0.0614,0.2629,1.6483,0.6014,1.8729,0.5425,0.0912,0.0658,0.1542];
  const round=x=>Math.round(x*1e8)/1e8;
  const bounded=(x,lo,hi)=>Math.min(hi,Math.max(lo,x));
  const factor=round(Math.pow(.9,-1/w[20])-1);
  const recall=(elapsed,s)=>round(Math.pow(1+factor*elapsed/s,-w[20]));
  const initD=g=>round(w[4]+1-Math.exp((g-1)*w[5]));
  function memory(m,t,g,short=true){
    if(!m)return {s:w[g-1],d:bounded(initD(g),1,10)};
    const {s,d}=m,r=recall(t,s);
    let ns;
    if(t===0&&short){
      let inc=Math.pow(s,-w[19])*Math.exp(w[17]*(g-3+w[18]));
      if(g!==1)inc=Math.max(1,inc);
      ns=round(bounded(s*inc,.001,36500));
    }else if(g===1){
      const fail=round(bounded(w[11]*Math.pow(d,-w[12])*(Math.pow(s+1,w[13])-1)*Math.exp(w[14]*(1-r)),.001,36500));
      ns=bounded(round(s/(short?Math.exp(w[17]*w[18]):1)),.001,fail);
    }else{
      ns=round(bounded(s*(1+Math.exp(w[8])*(11-d)*Math.pow(s,-w[9])*(Math.exp(w[10]*(1-r))-1)*(g===2?w[15]:g===4?w[16]:1)),.001,36500));
    }
    const dd=round(-w[6]*(g-3)*(10-d)/9);
    return {s:ns,d:bounded(round(w[7]*initD(4)+(1-w[7])*(d+dd)),1,10)};
  }
  const interval=(s,r)=>Math.min(36500,Math.max(1,Math.round(s*round((Math.pow(r,-1/w[20])-1)/factor))));
  function step(card,now,g,r){
    const t=card?Math.floor(now/1440)-Math.floor(card.last/1440):0;
    if(card&&now<card.last)throw Error("negative time");
    const m=memory(card,t,g);
    let phase="Review",cursor=0,days=0,delay=0;
    const old=card?.phase||"New";
    if(old==="Review"&&g!==1){
      const h=interval(memory(card,t,2).s,r),good=interval(memory(card,t,3).s,r),easy=interval(memory(card,t,4).s,r);
      const h2=Math.min(h,good),g2=Math.max(good,h2+1);
      days=g===2?h2:g===3?g2:Math.max(easy,g2+1);
    }else{
      const steps=old==="Review"||old==="Relearning"?[10]:[1,10];
      const current=card?.cursor||0;
      if(g===1){delay=steps[0];cursor=0;}
      else if(g===2){delay=steps.length===1?Math.round(steps[0]*1.5):Math.round((steps[0]+steps[1])/2);cursor=current;}
      else if(g===3&&current+1<steps.length){delay=steps[current+1];cursor=current+1;}
      if(delay>0)phase=old==="Review"||old==="Relearning"?"Relearning":"Learning";
      else days=interval(m.s,r);
    }
    return {...m,phase,cursor,days,due:now+(delay||days*1440),last:now,lapses:(card?.lapses||0)+(old==="Review"&&g===1?1:0),reps:(card?.reps||0)+1};
  }
  const grades=[3,3,3,3,3,3,1,1,3,3,3,3,3], expected=[0,2,11,46,163,498,0,0,2,4,7,12,21];
  let card=null,now=750,history=[];
  for(const grade of grades){card=step(card,now,grade,.9);history.push(card.days);now=card.due;}
  const init=[1,2,3,4].map(g=>step(null,750,g,.9));
  const vectorMemory=[true,false].map(short=>{
    let c=null;
    [1,3,3,3,3,3].forEach((g,i)=>{c=memory(c,[0,0,1,3,8,21][i],g,short)});
    const expectedS=short?53.62691:53.335106,expectedD=6.3574867;
    return {short,actual:c,expected:{s:expectedS,d:expectedD},pass:Math.abs(c.s-expectedS)<.00005&&Math.abs(c.d-expectedD)<.00005};
  });
  const vectors=[
    {name:"initial stability",actual:init.map(c=>c.s),expected:[.212,1.2931,2.3065,8.2956]},
    {name:"initial difficulty",actual:init.map(c=>c.d),expected:[6.4133,5.11217071,2.11810397,1]},
    {name:"initial scheduled days",actual:init.map(c=>c.days),expected:[0,0,0,8]},
    {name:"initial state",actual:init.map(c=>c.phase),expected:["Learning","Learning","Learning","Review"]},
    {name:"upstream interval history",actual:history,expected}
  ].map(x=>({...x,pass:JSON.stringify(x.actual)===JSON.stringify(x.expected)}));
  vectors.push(...vectorMemory.map(x=>({name:"memory "+(x.short?"short":"long"),...x})));
  const firstDelays=init.map(c=>c.due-750);
  const extras=[{name:"initial due minutes",actual:firstDelays,expected:[1,6,10,8*1440],pass:JSON.stringify(firstDelays)===JSON.stringify([1,6,10,11520])},{name:"R at t=S",actual:recall(5,5),expected:.9,pass:Math.abs(recall(5,5)-.9)<1e-8}];
  function random(seed){
    let x=seed>>>0;
    return ()=>{x=(Math.imul(x,1664525)+1013904223)>>>0;return x/4294967296};
  }
  function simulate(words,directions,pace,retention,seed=20261207,miss=false){
    const days=365, daily=Array.from({length:days},()=>({new:0,review:0,lapse:0,min:0,backlog:0}));
    let introduced=0,successes=0,regular=0,totalLapses=0;
    // Independent trajectories: unlimited service, exact due; missed-week variant delays due and introductions on days 31–37.
    // For miss variant, skipped new items are NOT caught up automatically; words are introduced at normal pace on attended days.
    const unavailable=d=>miss&&d>=30&&d<37;
    const moveToAttended=minute=>{let d=Math.floor(minute/1440);while(unavailable(d)){d++;minute=d*1440+540;}return minute;};
    let introDay=0;
    for(let word=0;word<words;word++){
      if(word&&word%pace===0){introDay++;while(unavailable(introDay))introDay++;}
      if(introDay>=days)break;
      introduced++;
      for(let k=0;k<directions;k++){
        let rng=random((seed^Math.imul(word+1,0x9e3779b1)^Math.imul(k+1,0x85ebca6b))>>>0);
        let c=null,at=introDay*1440+540,events=0;
        while(at<days*1440){
          if(++events>2000)throw Error("card event cap");
          const day=Math.floor(at/1440),d=daily[day];
          let grade;
          if(!c){const u=rng();grade=u<.1?1:u<.2?2:u<.95?3:4;d.new++;d.min+=20/60;}
          else{
            d.review++;d.min+=8/60;
            const delta=day-Math.floor(c.last/1440),isLong=c.phase==="Review"&&delta>0;
            const probability=delta===0?.95:recall(delta,c.s);
            const remembered=rng()<probability;
            if(isLong){regular++;if(remembered)successes++;}
            if(!remembered)grade=1;
            else {const u=rng();grade=u<.1?2:u<.95?3:4;}
            if(c.phase==="Review"&&grade===1){totalLapses++;d.lapse++;}
          }
          const next=step(c,at,grade,retention);
          if(!(next.due>at)||!Number.isFinite(next.s)||next.d<1||next.d>10)throw Error("invalid step");
          const serviced=moveToAttended(next.due);
          if(serviced>next.due){
            for(let dd=Math.floor(next.due/1440);dd<Math.floor(serviced/1440)&&dd<days;dd++)daily[dd].backlog++;
          }
          c=next;at=serviced;
        }
      }
    }
    const summary=n=>{
      const a=daily.slice(0,n);
      const sum=k=>a.reduce((s,x)=>s+x[k],0);
      const ratings=a.map(d=>d.new+d.review).sort((x,y)=>x-y);
      return {introduced:sum("new"),reviews:sum("review"),ratings:sum("new")+sum("review"),averageRatings:Math.round((sum("new")+sum("review"))/n*10)/10,meanMinutes:Math.round(sum("min")/n*10)/10,peakRatings:ratings.at(-1),p95Ratings:ratings[Math.ceil(n*.95)-1],peakMinutes:Math.round(Math.max(...a.map(d=>d.min))*10)/10,peakMissedDue:Math.max(...a.map(d=>d.backlog))};
    };
    return {words,directions,pace,retention,seed,missedWeek:miss,introducedWords:introduced,day14:summary(14),day30:summary(30),day90:summary(90),day365:summary(365),longTermRecall:regular?Math.round(1000*successes/regular)/10:null,longTermReviews:regular,lapses:totalLapses};
  }
  const runs=[];
  for(const words of [504,10000])for(const dirs of [1,2])for(const pace of [10,20,36])for(const r of [.85,.9,.95])runs.push(simulate(words,dirs,pace,r));
  const sensitivity=[20261208,20261209].map(seed=>simulate(504,1,20,.9,seed));
  const missed=[simulate(504,1,20,.9,20261207,true)];
  return {type:"INDEPENDENT_FSRS6_NUMERICAL_RESEARCH_NOT_NPM_EXECUTION",weights:w,referenceSource:"open-spaced-repetition/ts-fsrs v5.4.2 packages/fsrs/__tests__/FSRS-6.test.ts; extra checks derived from documented model/steps",vectors,extras,runs,sensitivity,missed,assumptions:{horizonDays:365,seed:20261207,learningStepsMinutes:[1,10],relearningStepsMinutes:[10],fuzz:false,firstRatingProbabilities:[.1,.1,.75,.05],sameUtcDayRecall:.95,successConditionalHardGoodEasy:[.1,.85,.05],firstSeconds:20,subsequentSeconds:8,unlimitedService:true,clock:"synthetic UTC days; exact due; new introduction 09:00 UTC",missedWeek:"no service days 31–37; defer overdue to day 38 09:00 UTC, pace resumes without new-card catch-up",limitations:"no actual user, no fitted parameters, no capacity, no UI/media/quiz/typing time, no actual library/Metro/Hermes execution; two cards modeled independent, not actual cross-cue learning"}};
}
console.log(JSON.stringify(runSpike(), null, 2));
