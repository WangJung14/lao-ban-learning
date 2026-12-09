import assert from 'node:assert/strict';
import {mkdirSync,readFileSync,writeFileSync,readdirSync} from 'node:fs';
import {join} from 'node:path';
import {createHash} from 'node:crypto';
import {parseRaw} from '../cf03/boundary.mjs';
import {canonical} from '../cf03/model.mjs';
import {projectedBase} from '../final/profile.mjs';
const sha=b=>createHash('sha256').update(b).digest('hex');
const [mode,dir,fixture]=process.argv.slice(2);
const b=s=>Buffer.from(s,'utf8');
const vectors=[
 ['ascii',' { "z" : 1, "a": [true,null,false,-2] } ',true],
 ['unicode','{"汉":"学习","vi":"Tiếng Việt","pinyin":"nǎr","emoji":"😀"}',true],
 ['utf16-order','{"\\ue000":1,"😀":2,"a":3,"𠀀":4}',true],
 ['escaped','{"s":"\\b\\f\\n\\r\\t\\u0000\\u001f\\\\\\\"\\/","n":0}',true],
 ['escaped-key','{"\\u0061":1,"b":2}',true],
 ['max-int','[9007199254740991,-9007199254740991]',true],
 ['nested','{"a":[{"b":[]}],"x":{}}',true],
 ['max-depth','['.repeat(32)+'0'+']'.repeat(32),true],
 ['max-bytes','"'+('a'.repeat(262142))+'"',true],
 ['duplicate','{"a":1,"a":2}',false],
 ['duplicate-escaped','{"a":1,"\\u0061":2}',false],
 ['duplicate-nested','{"x":{"a":1,"a":2}}',false],
 ['nfd','{"s":"e\\u0301"}',false],
 ['nfd-key','{"e\\u0301":1}',false],
 ['surrogate','"\\ud800"',false],
 ['low-surrogate','"\\udfff"',false],
 ['negative-zero','[-0]',false],
 ['fraction','[1.0]',false],
 ['exponent','[1e0]',false],
 ['unsafe-int','[9007199254740992]',false],
 ['huge-int','[9999999999999999999999999999999999999]',false],
 ['nan','NaN',false],
 ['leading-zero','[01]',false],
 ['trailing','{} []',false],
 ['comment','{/*x*/"a":1}',false],
 ['unescaped-control','"a\nb"',false],
 ['depth-over','['.repeat(33)+'0'+']'.repeat(33),false],
 ['bytes-over','"'+('a'.repeat(262143))+'"',false],
 ['multibyte-over','"'+('汉'.repeat(87381))+'"',false],
 ['bom',Buffer.concat([Buffer.from([239,187,191]),b('{}')]),false],
 ['invalid-utf8',Buffer.from([34,192,175,34]),false],
 ['truncated-utf8',Buffer.from([34,228,184,34]),false],
 ['empty','',false],
 ['noncharacter','"\\uffff"',true],
 ['u2028','"\\u2028\\u2029"',true],
];
function parse(raw){if(raw.length>262144)throw Error('BOUNDS');return b(canonical(parseRaw(new TextDecoder('utf-8',{fatal:true,ignoreBOM:true}).decode(raw))))}
function check(raw){try{return sha(parse(raw))}catch{return 'REJECT'}}
if(mode==='generate'){
 const inventory=JSON.parse(readFileSync(new URL('../cf03/inventory.json',import.meta.url),'utf8')).bases;
 const tokens=[...inventory.map(x=>projectedBase(x,false)),...inventory.filter(x=>x!=='er').map(x=>projectedBase(x,true))];
 assert.equal(new Set(tokens).size,tokens.length,'non-injective comparison projection');
 assert.notEqual(projectedBase('e',true),projectedBase('er',false));
 console.log(JSON.stringify({projectionTokens:tokens.length,collisions:0,scope:'comparison keys only; not language approval'}));
 mkdirSync(join(dir,'vectors'),{recursive:true});
 for(const [name,raw,ok] of vectors){
  const bytes=Buffer.isBuffer(raw)?raw:b(raw);assert.equal(check(bytes)!=='REJECT',ok,name);
  writeFileSync(join(dir,'vectors',name+'.json'),bytes);
 }
 const x=JSON.parse(readFileSync(fixture,'utf8'));
 const rows=[{schemaVersion:x.input.schemaVersion,dependency:x.input.dependency,contextDependency:x.ctx.dependency,kinds:x.ctx.kinds}];
 for(const k of ['targets','readings','rubrics','templates','cards','policies','compatibility'])rows.push(...x.input[k]);
 for(const k of ['words','occurrences','assets','attestations'])rows.push(...x.ctx[k]);
 const raw=b(rows.map(v=>canonical(v)+'\n').join(''));assert.ok(raw.length<=33554432);
 writeFileSync(join(dir,'records.ndjson'),raw);
 console.log(JSON.stringify({vectors:vectors.length,records:rows.length,bytes:raw.length,scope:'restricted JSON profile; synthetic full V2 closure'}));
}else{
 for(const name of readdirSync(join(dir,'vectors')).sort())console.log(name.slice(0,-5)+' '+check(readFileSync(join(dir,'vectors',name))));
 const raw=readFileSync(join(dir,'records.ndjson'));assert.ok(raw.length<=33554432&&raw.at(-1)===10);
 const lines=new TextDecoder('utf-8',{fatal:true,ignoreBOM:true}).decode(raw).slice(0,-1).split('\n');
 const h=createHash('sha256');for(const line of lines){const v=parse(b(line));assert.equal(v.toString('utf8'),line);h.update(v);h.update('\n')}
 console.log('RECORDS '+lines.length+' '+h.digest('hex'));
}
