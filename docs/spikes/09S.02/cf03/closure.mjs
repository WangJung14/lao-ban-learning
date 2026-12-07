export function stable(v){if(v===null||typeof v!=="object")return JSON.stringify(v);if(Array.isArray(v))return "["+v.map(stable).join(",")+"]";return "{"+Object.keys(v).sort().map(k=>JSON.stringify(k)+":"+stable(v[k])).join(",")+"}"}

export function coreClosure(c,ctx,inventory){
 const eq=(a,b)=>stable(a)===stable(b), ref=(a,b)=>a&&b&&a.id===b.id&&a.revision===b.revision, uniq=(a,k)=>new Set(a.map(k)).size===a.length, find=(a,r)=>a.find(x=>ref(x.ref,r));
 const ans={HANZI_TO_MEANING:"MEANING",MEANING_TO_HANZI:"HANZI",HANZI_TO_PINYIN:"PINYIN",AUDIO_TO_HANZI:"HANZI"}, legal=s=>Array.isArray(s)&&s.length>0&&s.length<=32&&s.every(x=>inventory.includes(x.base)&&Number.isInteger(x.tone)&&x.tone>=0&&x.tone<=4), key=a=>a.kind==="PINYIN"?stable(a.syllables):stable(a.value), validAnswer=a=>a.kind==="PINYIN"?legal(a.syllables):typeof a.value==="string"&&a.value.length>0&&a.value.normalize("NFC")===a.value;
 if(!eq(c.dependency,ctx.dependency))return "DEPENDENCY";
 if(![c.targets,c.readings,c.rubrics,c.templates,c.cards,c.policies].every(a=>uniq(a,x=>x.ref.id)))return "DUPLICATE_ID";
 if(!uniq(c.targets,x=>x.word.id)||c.targets.length!==ctx.words.length||c.targets.some(t=>!ctx.words.some(w=>ref(w,t.word))))return "TARGET_CLOSURE";
 for(const r of c.readings){const t=find(c.targets,r.target);if(!t||!ref(t.word,r.word)||r.role==="CONTEXTUAL_SURFACE"&&!r.context)return "READING_CLOSURE";if(!legal(r.syllables))return "SYLLABLE";
 if(!uniq(r.occurrences,o=>o.position)||r.occurrences.some(o=>!ref(o.word,r.word)||!ctx.occurrences.some(p=>eq(p,o))))return "OCCURRENCE";}
 for(const r of c.rubrics){const t=find(c.targets,r.target),v=find(c.readings,r.reading);if(!t||!v||!ref(v.target,r.target))return "RUBRIC_CLOSURE";if(r.normalizationVersion!==v.normalizationVersion)return "NORMALIZATION_VERSION";if(!r.accepted.length||r.accepted.some(a=>a.kind!==ans[r.kind]||!validAnswer(a)))return "ANSWER_KIND_OR_VALUE";if(!uniq(r.accepted,key))return "DUPLICATE_ACCEPTED";if(r.kind==="HANZI_TO_PINYIN"&&!r.accepted.some(a=>eq(a.syllables,v.syllables)))return "MISSING_REVIEWED_READING";}
 const ids=new Set();
 for(const t of c.templates){const r=find(c.rubrics,t.rubric),v=find(c.readings,t.reading);if(!r||!v||!ref(r.target,t.target)||!ref(r.reading,t.reading)||r.kind!==t.kind)return "TEMPLATE_CLOSURE";
 if((t.kind==="AUDIO_TO_HANZI")!==(t.cue.kind==="AUDIO"))return "CUE_KIND";
 if(t.cue.kind==="AUDIO"){const b=t.cue.asset;if(b.catalog.entityId!==v.word.id||b.catalog.revisionNo!==v.word.revision||!ref(b.reading,v.ref)||b.role!==v.role||b.context!==v.context||t.cue.context!==v.context||b.catalog.path!=="media/"+b.catalog.sha256+".mp3"||ctx.assets.filter(x=>eq(x,b.catalog)).length!==1)return "MEDIA_TUPLE";if(ctx.attestations.filter(x=>eq(x,b)).length!==1)return "ATTESTATION_PIN";}
 for(const b of t.bundles){if(ids.has(b.ref.id))return "DUPLICATE_BUNDLE";ids.add(b.ref.id);if(!uniq(b.options,o=>o.id)||!uniq(b.options,o=>o.display.normalize("NFC"))||b.options.filter(o=>o.judgment==="CORRECT").length!==1)return "OPTION_COLLISION";if(b.options.some(o=>o.target!==null&&!find(c.targets,o.target)))return "OPTION_TARGET";if(b.options.some(o=>o.answer.kind!==ans[r.kind]||!validAnswer(o.answer)))return "ANSWER_KIND_OR_VALUE";if(!uniq(b.options,o=>key(o.answer)))return "CANONICAL_OPTION_COLLISION";const accepted=new Set(r.accepted.map(key));if(b.options.some(o=>accepted.has(key(o.answer))!==(o.judgment==="CORRECT")))return "RUBRIC_OPTION_MISMATCH";}
 }
 for(const t of c.targets)if(c.cards.filter(a=>ref(a.target,t.ref)).length!==1||!ctx.kinds.every(k=>c.templates.some(q=>ref(q.target,t.ref)&&q.kind===k&&q.bundles.length)))return "CORE_COVERAGE";
 for(const a of c.cards){const r=find(c.rubrics,a.rubric);if(!r||!ref(r.target,a.target)||r.kind!==a.direction||!find(c.policies,a.policy))return "CARD_CLOSURE"}
 for(const x of c.compatibility.filter(x=>x.outcome==="COMPATIBLE_EDITORIAL")){const a=c.cards.find(y=>eq(y.ref,x.card));if(!a||a.anchorDigest!==x.anchorDigest||!ref(a.target,x.target)||!ref(a.rubric,x.rubric))return "COMPATIBILITY_PIN"}
 return "OK"
}
