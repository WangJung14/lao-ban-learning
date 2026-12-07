import assert from 'node:assert/strict';
import {readFileSync,writeFileSync,mkdtempSync,rmSync} from 'node:fs';
import {join} from 'node:path';
import {tmpdir} from 'node:os';
import {createHash} from 'node:crypto';
import {canonical} from '../cf03/model.mjs';
import {contextualReading} from './reading.mjs';
import {finalClosure} from './profile.mjs';
import {loadFramed,framingNames} from '../../09R.01/cf07/framing.mjs';
const inv=JSON.parse(readFileSync(new URL('../cf03/inventory.json',import.meta.url),'utf8')).bases;
const old=JSON.parse(readFileSync(new URL('../cf03/closure-vectors.json',import.meta.url),'utf8')).cases[0];
const id=n=>'00000000-0000-4000-8000-'+String(n).padStart(12,'0'),hash=b=>createHash('sha256').update(b).digest('hex');
const cp=x=>JSON.parse(JSON.stringify(x)),base=cp(old.input),c={schemaVersion:2,dependency:base.dependency,targets:[],readings:[],rubrics:[],templates:[],cards:[],policies:base.policies,compatibility:[]},ctx={dependency:base.dependency,kinds:old.context.kinds,words:[],occurrences:[],assets:[],attestations:[]};
const tests=[['哪儿','nǎr',1,true],['女儿',"nǚ'ér",2,false],['一会儿','yīhuìr',2,true],['好玩儿','hǎo wánr',2,true],['好','hǎo',1,false],['儿','ér',1,false]];
for(const [h,p,n,er] of tests){const a=contextualReading(h,p,inv);assert.equal(a.syllables.length,n);assert.equal(a.syllables.at(-1).erhua,er);assert.equal(a.alignment.flatMap(x=>x.positions).length,[...h].length);}
for(const [h,p] of [['好','hǎor'],['哪儿','nǎ'],['哪儿','nǎ r'],['儿','err'],['哪儿','nǎrr'],['你好','nǐ'],['A儿','nǎr']])assert.throws(()=>contextualReading(h,p,inv));
const glyph=i=>i===180?'哪':i===181?'儿':String.fromCodePoint(0x4e00+i),glyphId=i=>({id:id(900000+i),revision:1});
for(const p of c.policies){p.configDigest=hash(Buffer.from(canonical(p.config)));p.weightsDigest=hash(Buffer.from(canonical(p.config.weights)));}
const policy=base.policies[0].ref;
for(let i=0;i<504;i++){
 const x=cp(base),index=i+1,remap=v=>Array.isArray(v)?v.map(remap):v&&typeof v==='object'?Object.fromEntries(Object.entries(v).map(([k,y])=>[k,remap(y)])):typeof v==='string'&&/^00000000-0000-4000-8000-\d{12}$/.test(v)?id(index*1000+Number(v.slice(-12))):v;
 const y=remap(x),word=y.targets[0].word,indices=i<180?[i]:[i%300,(i+1)%300];
 // 324 distinct doubles: 300 cyclic pairs plus 24 offset pairs, total 300 distinct characters.
 if(i>=480)indices[1]=(i+2)%300;
 const hanzi=indices.map(glyph).join(''),pinyin=i===180?'nǎr':indices.length===1?'mā':'māmā',reading=contextualReading(hanzi,pinyin,inv),gloss='fixture '+index;
 const occ=indices.map((g,position)=>({word,position,character:glyphId(g),hanzi:glyph(g)}));
 ctx.words.push({...word,hanzi});ctx.occurrences.push(...occ);
 const target=y.targets[0];target.primaryGlossVi=gloss;
 const rd=y.readings[0];Object.assign(rd,{displayPinyin:pinyin,syllables:reading.syllables,alignment:reading.alignment,occurrences:occ,normalizationVersion:'PINYIN_CONTEXT_V2_CANDIDATE'});
 for(const rubric of y.rubrics){rubric.normalizationVersion=rd.normalizationVersion;rubric.accepted=[rubric.kind==='HANZI_TO_MEANING'?{kind:'MEANING',value:gloss}:rubric.kind==='HANZI_TO_PINYIN'?{kind:'PINYIN',syllables:reading.syllables}:{kind:'HANZI',value:hanzi}];}
 for(const t of y.templates){
  const rubric=y.rubrics.find(r=>r.ref.id===t.rubric.id),opts=t.bundles[0].options;
  opts[0].answer=cp(rubric.accepted[0]);opts[0].display=t.kind==='HANZI_TO_MEANING'?gloss:t.kind==='HANZI_TO_PINYIN'?pinyin:hanzi;
  if(t.kind==='HANZI_TO_PINYIN'){opts[1].answer={kind:'PINYIN',syllables:reading.syllables.map((s,i)=>i===0?{...s,tone:s.tone===3?2:3}:s)};opts[1].display=i===180?'nár':indices.length===1?'mǎ':'mǎmā';}
  if(t.cue.kind==='AUDIO'){t.cue.asset.catalog.reading=pinyin;ctx.assets.push(cp(t.cue.asset.catalog));ctx.attestations.push(cp(t.cue.asset));}
  else t.cue.text=t.kind==='MEANING_TO_HANZI'?gloss:hanzi;
 }
 y.cards[0].policy=policy;
 for(const k of ['targets','readings','rubrics','templates','cards'])c[k].push(...y[k]);
}
assert.equal(new Set(ctx.words.map(x=>x.hanzi)).size,504);assert.equal(new Set(ctx.occurrences.map(x=>x.hanzi)).size,300);
const dir=mkdtempSync(join(tmpdir(),'fr-closure-'));
try{
 const entries=[];
 for(const name of framingNames){let data,count;if(name==='header.json'){data=canonical({schemaVersion:2,dependency:c.dependency,contextDependency:ctx.dependency,kinds:ctx.kinds});count=1;}else{const k=name.slice(0,-7),rows=c[k]??ctx[k];data=rows.map(x=>canonical(x)+'\n').join('');count=rows.length;}const b=Buffer.from(data);writeFileSync(join(dir,name),b);entries.push({path:name,sha256:hash(b),sizeBytes:b.length,count});}
 const manifest=Buffer.from(canonical({schemaVersion:1,entries}));writeFileSync(join(dir,'manifest.json'),manifest);
 const loaded=loadFramed(dir,hash(manifest));assert.equal(finalClosure(loaded.input,loaded.ctx,inv),'OK');
 const failures=[];
 for(const [name,mutate,expected] of [
  ['alignment',x=>x.input.readings[0].alignment[0].positions=[1],'ALIGNMENT'],
  ['missing occurrence',x=>x.input.readings[0].occurrences=[],'OCCURRENCE_CLOSURE'],
  ['wrong glyph',x=>x.ctx.occurrences[0].hanzi='好','CONTEXT_OCCURRENCE'],
  ['wrong config digest',x=>x.input.policies[0].configDigest='0'.repeat(64),'POLICY_DIGEST'],
  ['wrong revision',x=>x.input.targets[0].word.revision=2,'TARGET_CLOSURE'],
  ['missing template',x=>x.input.templates.splice(0,1),'CORE_COVERAGE'],
  ['wrong suffix answer',x=>x.input.rubrics[2].accepted[0].syllables[0].erhua=true,'MISSING_REVIEWED_READING'],
  ['erhua alignment missing suffix',x=>x.input.readings[180].alignment[0].positions=[0],'ALIGNMENT'],
  ['erhua omitted from answer',x=>x.input.rubrics[180*4+2].accepted[0].syllables[0].erhua=false,'MISSING_REVIEWED_READING'],
  ['wrong audio',x=>x.input.templates[3].cue.asset.catalog.sha256='b'.repeat(64),'MEDIA_TUPLE'],
  ['duplicate id',x=>x.input.targets[1].ref.id=x.input.targets[0].ref.id,'DUPLICATE_ID']
 ]){const x=cp({input:loaded.input,ctx:loaded.ctx});mutate(x);assert.equal(finalClosure(x.input,x.ctx,inv),expected,name);failures.push(name);}
 if(process.argv[2])writeFileSync(process.argv[2],JSON.stringify({input:loaded.input,ctx:loaded.ctx}));
 console.log(JSON.stringify({status:'PASS',readingCases:13,negativeClosure:failures.length,targets:c.targets.length,cards:c.cards.length,templates:c.templates.length,rubrics:c.rubrics.length,characters:300,occurrences:828,framedBytes:loaded.totalBytes,scope:'synthetic structural content; no linguistic or rights approval'}));
}finally{rmSync(dir,{recursive:true,force:true})}
