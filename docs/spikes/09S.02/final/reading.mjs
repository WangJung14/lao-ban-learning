import {normalize} from '../cf03/model.mjs';
// Candidate only. Final attached-r is allowed only for an explicit terminal 儿 occurrence.
export function contextualReading(hanzi,raw,inventory){
 const chars=[...hanzi];if(!chars.length||chars.some(c=>!/^\p{Script=Han}$/u.test(c)))throw Error('HANZI');
 let syllables,attached=false;
 try{syllables=normalize(raw,'MARKED',inventory);}catch(e){
  if(e.message!=='INVALID'||chars.at(-1)!=='儿'||typeof raw!=='string'||!/r$/iu.test(raw)||/(?:^|[ '’])r$/iu.test(raw))throw e;
  syllables=normalize(raw.slice(0,-1),'MARKED',inventory);attached=true;
  if(syllables.at(-1).base==='er')throw Error('ERHUA_BASE');
 }
 if(syllables.length+(attached?1:0)!==chars.length)throw Error('ALIGNMENT');
 return {syllables:syllables.map((s,i)=>({...s,erhua:attached&&i===syllables.length-1})),alignment:syllables.map((_,i)=>({syllableIndex:i,positions:attached&&i===syllables.length-1?[i,i+1]:[i]}))};
}
