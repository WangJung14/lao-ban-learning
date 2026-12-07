// Research only. Parsed object comparison, NOT RFC8785 or production validation.
import {readFileSync} from 'node:fs';
function validate(s,x,defs,path="$"){if(s.$ref){const n=s.$ref.split("/").at(-1);return defs[n]?validate(defs[n],x,defs,path):[path+":ref"]}if(s.oneOf){return s.oneOf.filter(t=>!validate(t,x,defs,path).length).length===1?[]:[path+":oneOf"]}if("const"in s&&x!==s.const)return [path+":const"];if(s.enum&&!s.enum.includes(x))return[path+":enum"];const t=s.type;if(t==="null"&&x!==null||t==="object"&&(!x||typeof x!=="object"||Array.isArray(x))||t==="array"&&!Array.isArray(x)||t==="string"&&typeof x!=="string"||t==="integer"&&!Number.isSafeInteger(x)||t==="boolean"&&typeof x!=="boolean")return[path+":type"];if(t==="string"){if((s.minLength!==undefined&&[...x].length<s.minLength)||(s.maxLength!==undefined&&[...x].length>s.maxLength)||(s.pattern&&!new RegExp(s.pattern).test(x)))return[path+":string"];if(x.normalize("NFC")!==x||/[\uD800-\uDFFF]/u.test(x))return[path+":unicode-policy"]}if(t==="integer"&&(x<s.minimum||x>s.maximum))return[path+":range"];if(t==="array"){if(x.length<s.minItems||x.length>s.maxItems)return[path+":count"];return x.flatMap((v,i)=>validate(s.items,v,defs,path+"["+i+"]"))}if(t==="object"){let errs=[];for(const k of s.required||[])if(!Object.hasOwn(x,k))errs.push(path+"."+k+":missing");for(const [k,v] of Object.entries(x)){if(s.properties[k])errs.push(...validate(s.properties[k],v,defs,path+"."+k));else if(s.additionalProperties===false)errs.push(path+"."+k+":unknown")}return errs}return []}
function closure(c,context){const key=r=>r.id+"/"+r.revision,eq=(a,b)=>key(a)===key(b),unique=(a,f)=>new Set(a.map(f)).size===a.length,idx=(a,r)=>a.find(x=>eq(x.ref,r));if(JSON.stringify(c.dependency)!==JSON.stringify(context.dependency))return "DEPENDENCY";if(![c.targets,c.readings,c.rubrics,c.templates,c.policies].every(a=>unique(a,x=>key(x.ref)))||!unique(c.cards,x=>x.ref.id+"/"+x.ref.semanticVersion))return "DUPLICATE";if(!unique(c.targets,x=>x.word.id)||c.targets.length!==context.words.length||c.targets.some(t=>!context.words.some(w=>eq(w,t.word))))return "TARGET_CLOSURE";for(const r of c.readings){const t=idx(c.targets,r.target);if(!t||!eq(t.word,r.word)||r.role==="CONTEXTUAL_SURFACE"&&r.context===null)return "READING_CLOSURE"}for(const r of c.rubrics){const t=idx(c.targets,r.target),v=idx(c.readings,r.reading);if(!t||!v||!eq(v.target,r.target))return "RUBRIC_CLOSURE"}for(const t of c.templates){const r=idx(c.rubrics,t.rubric);if(!r||!eq(r.target,t.target)||!eq(r.reading,t.reading)||r.kind!==t.kind)return "TEMPLATE_CLOSURE";if((t.kind==="AUDIO_TO_HANZI")!==(t.cue.kind==="AUDIO"))return "CUE_KIND";if(t.cue.kind==="AUDIO"&&!context.assets.some(a=>JSON.stringify(a)===JSON.stringify(t.cue.asset)))return "ASSET_PIN";for(const b of t.bundles){if(!unique(b.options,o=>o.id)||!unique(b.options,o=>o.display)||b.options.filter(o=>o.judgment==="CORRECT").length!==1)return "OPTION_COLLISION";if(b.options.some(o=>o.target!==null&&!idx(c.targets,o.target)))return "OPTION_TARGET";const accepted=r.accepted.map(x=>JSON.stringify(x));if(b.options.some(o=>accepted.includes(JSON.stringify(o.answer))!==(o.judgment==="CORRECT")))return "RUBRIC_OPTION_MISMATCH"}}
for(const t of c.targets){if(c.cards.filter(a=>eq(a.target,t.ref)).length!==1||!context.kinds.every(k=>c.templates.some(q=>eq(q.target,t.ref)&&q.kind===k)))return "CORE_COVERAGE"}for(const a of c.cards){const r=idx(c.rubrics,a.rubric);if(!r||!eq(r.target,a.target)||r.kind!==a.direction||!idx(c.policies,a.policy))return "CARD_CLOSURE"}return "OK"}

function stableKey(v){if(v===null||typeof v!=="object")return JSON.stringify(v);if(Array.isArray(v))return "["+v.map(stableKey).join(",")+"]";return "{"+Object.keys(v).sort().map(k=>JSON.stringify(k)+":"+stableKey(v[k])).join(",")+"}"}
function reviewClosure(c,context){
 const eq=(a,b)=>a.id===b.id&&a.revision===b.revision;
 const unique=(a,f)=>new Set(a.map(f)).size===a.length;
 const idx=(a,r)=>a.find(x=>eq(x.ref,r));
 const kind={HANZI_TO_MEANING:"MEANING",MEANING_TO_HANZI:"HANZI",HANZI_TO_PINYIN:"PINYIN",AUDIO_TO_HANZI:"HANZI"};
 if(stableKey(c.dependency)!==stableKey(context.dependency))return "DEPENDENCY";
 if(![c.targets,c.readings,c.rubrics,c.templates,c.policies,c.cards].every(a=>unique(a,x=>x.ref.id)))return "DUPLICATE";
 if(!unique(c.targets,x=>x.word.id)||c.targets.length!==context.words.length||c.targets.some(t=>!context.words.some(w=>eq(w,t.word))))return "TARGET_CLOSURE";
 for(const r of c.readings){const t=idx(c.targets,r.target);
  if(!t||!eq(t.word,r.word)||r.role==="CONTEXTUAL_SURFACE"&&r.context===null)return "READING_CLOSURE";
  if(!unique(r.occurrences,o=>o.position)||r.occurrences.some(o=>!eq(o.word,r.word)))return "OCCURRENCE_PIN";
 }
 for(const r of c.rubrics){const t=idx(c.targets,r.target),v=idx(c.readings,r.reading);if(!t||!v||!eq(v.target,r.target))return "RUBRIC_CLOSURE";
  if(r.normalizationVersion!==v.normalizationVersion)return "NORMALIZATION_VERSION";
  if(r.accepted.some(a=>a.kind!==kind[r.kind]))return "ANSWER_KIND";
  if(!unique(r.accepted,stableKey))return "DUPLICATE_ACCEPTED";
 }
 const bundleIds=new Set();
 for(const t of c.templates){const r=idx(c.rubrics,t.rubric);if(!r||!eq(r.target,t.target)||!eq(r.reading,t.reading)||r.kind!==t.kind)return "TEMPLATE_CLOSURE";
  if((t.kind==="AUDIO_TO_HANZI")!==(t.cue.kind==="AUDIO"))return "CUE_KIND";
  if(t.cue.kind==="AUDIO"&&!context.assets.some(a=>stableKey(a)===stableKey(t.cue.asset)))return "ASSET_PIN";
  for(const b of t.bundles){if(bundleIds.has(b.ref.id))return "DUPLICATE_BUNDLE";bundleIds.add(b.ref.id);
   if(!unique(b.options,o=>o.id)||!unique(b.options,o=>o.display)||b.options.filter(o=>o.judgment==="CORRECT").length!==1)return "OPTION_COLLISION";
   if(b.options.some(o=>o.target!==null&&!idx(c.targets,o.target)))return "OPTION_TARGET";
   if(b.options.some(o=>o.answer.kind!==kind[r.kind]))return "ANSWER_KIND";
   if(!unique(b.options,o=>stableKey(o.answer)))return "CANONICAL_OPTION_COLLISION";
   const accepted=new Set(r.accepted.map(stableKey));
   if(b.options.some(o=>accepted.has(stableKey(o.answer))!==(o.judgment==="CORRECT")))return "RUBRIC_OPTION_MISMATCH";
  }
 }
 for(const t of c.targets){if(c.cards.filter(a=>eq(a.target,t.ref)).length!==1||!context.kinds.every(k=>c.templates.some(q=>eq(q.target,t.ref)&&q.kind===k)))return "CORE_COVERAGE"}
 for(const a of c.cards){const r=idx(c.rubrics,a.rubric);if(!r||!eq(r.target,a.target)||r.kind!==a.direction||!idx(c.policies,a.policy))return "CARD_CLOSURE"}
 for(const x of c.compatibility.filter(x=>x.outcome==="COMPATIBLE_EDITORIAL")){const a=c.cards.find(y=>y.ref.id===x.card.id&&y.ref.semanticVersion===x.card.semanticVersion);if(!a||a.anchorDigest!==x.anchorDigest||!eq(a.target,x.target)||!eq(a.rubric,x.rubric))return "COMPATIBILITY_PIN"}
 return "OK";
}
const read=n=>JSON.parse(readFileSync(new URL(n,import.meta.url),'utf8'));const schema=read('./core-candidate.schema.json'),data=read('./contract-vectors.json'),review=read('./consolidated-review-results.json');for(const f of data.fixtures){const actual=validate(schema.$defs[f.def],f.input,schema.$defs).length?'SHAPE':f.def==='CoreDefinitions'?reviewClosure(f.input,data.context):'OK';if(actual!==f.expected)throw Error(f.name+': '+actual)}for(const f of review.adversarial){if(validate(schema.$defs.CoreDefinitions,f.input,schema.$defs).length||closure(f.input,data.context)!==f.old||reviewClosure(f.input,data.context)!==f.expected)throw Error(f.name)}console.log(JSON.stringify({original:data.fixtures.length,adversarial:review.adversarial.length,status:'MATCH'}));
