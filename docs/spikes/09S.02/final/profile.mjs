import {createHash} from 'node:crypto';
import {canonical} from '../cf03/model.mjs';
import {coreClosure} from '../cf03/closure.mjs';
import {contextualReading} from './reading.mjs';
const digest=x=>createHash('sha256').update(canonical(x)).digest('hex');
const eq=(a,b)=>canonical(a)===canonical(b),pin=x=>x.id+':'+x.revision;
const exact=(x,keys)=>x&&typeof x==='object'&&!Array.isArray(x)&&Object.keys(x).length===keys.length&&keys.every(k=>Object.hasOwn(x,k));
// Internal comparison only: delimiter cannot occur in the reviewed base alphabet.
export const projectedBase=(base,erhua)=>erhua?base+'#ERHUA':base;
const kinds=['HANZI_TO_MEANING','MEANING_TO_HANZI','HANZI_TO_PINYIN','AUDIO_TO_HANZI'];
export function finalClosure(c,ctx,inventory,{words=504,characters=300,links=828}={}){
 if(c.schemaVersion!==2||ctx.words.length!==words||ctx.occurrences.length!==links||new Set(ctx.words.map(x=>x.id)).size!==words||!eq([...ctx.kinds].sort(),[...kinds].sort()))return 'DENOMINATOR';
 const wmap=new Map(ctx.words.map(w=>[pin(w),w])),occ=new Map(),glyphById=new Map(),idByGlyph=new Map();
 for(const o of ctx.occurrences){
  const w=wmap.get(pin(o.word)),key=pin(o.word)+':'+o.position,characterKey=pin(o.character);
  if(!w||!Number.isInteger(o.position)||[...w.hanzi][o.position]!==o.hanzi||!/^\p{Script=Han}$/u.test(o.hanzi)||occ.has(key))return 'CONTEXT_OCCURRENCE';
  if(glyphById.has(characterKey)&&glyphById.get(characterKey)!==o.hanzi||idByGlyph.has(o.hanzi)&&idByGlyph.get(o.hanzi)!==characterKey)return 'CHARACTER_PIN';
  glyphById.set(characterKey,o.hanzi);idByGlyph.set(o.hanzi,characterKey);occ.set(key,o);
 }
 if(glyphById.size!==characters||ctx.words.some(w=>![...w.hanzi].every((h,i)=>occ.has(pin(w)+':'+i)))||new Set(ctx.words.map(w=>w.hanzi)).size!==words)return 'CONTEXT_CLOSURE';
 if(c.policies.some(p=>p.configDigest!==digest(p.config)||p.weightsDigest!==digest(p.config.weights)))return 'POLICY_DIGEST';
 const validS=s=>Array.isArray(s)&&s.length>0&&s.length<=32&&s.every((x,i)=>exact(x,['base','tone','erhua'])&&inventory.includes(x.base)&&Number.isInteger(x.tone)&&x.tone>=0&&x.tone<=4&&typeof x.erhua==='boolean'&&(!x.erhua||i===s.length-1&&x.base!=='er'));
 for(const r of c.readings){
  const w=wmap.get(pin(r.word));if(!w||!validS(r.syllables))return 'READING_PROFILE';
  let p;try{p=contextualReading(w.hanzi,r.displayPinyin,inventory)}catch{return 'READING_PROFILE'}
  if(!eq(p.syllables,r.syllables)||!eq(p.alignment,r.alignment)||r.normalizationVersion!=='PINYIN_CONTEXT_V2_CANDIDATE')return 'ALIGNMENT';
  if(r.occurrences.length!==[...w.hanzi].length||r.occurrences.some(o=>!occ.has(pin(r.word)+':'+o.position)||!eq(o,occ.get(pin(r.word)+':'+o.position)))||new Set(r.occurrences.map(o=>o.position)).size!==r.occurrences.length)return 'OCCURRENCE_CLOSURE';
 }
 for(const r of c.rubrics)for(const a of r.accepted)if(a.kind==='PINYIN'&&!validS(a.syllables))return 'ANSWER_PROFILE';
 for(const t of c.templates)for(const b of t.bundles)for(const o of b.options)if(o.answer.kind==='PINYIN'&&!validS(o.answer.syllables))return 'ANSWER_PROFILE';
 // Project the explicit flag into a non-colliding suffix token for the unchanged CF03 checker only.
 const project=v=>Array.isArray(v)?v.map(project):v&&typeof v==='object'?exact(v,['base','tone','erhua'])?{base:projectedBase(v.base,v.erhua),tone:v.tone}:Object.fromEntries(Object.entries(v).map(([k,x])=>[k,project(x)])):v;
 const legacy=project(c);legacy.schemaVersion=1;
 return coreClosure(legacy,ctx,[...inventory,...inventory.filter(b=>b!=='er').map(b=>projectedBase(b,true))]);
}
