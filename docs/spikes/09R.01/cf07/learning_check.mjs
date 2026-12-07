// Local-only: input must be independently reviewed, pinned definitions and trust context.
import {readFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
import {parseRaw} from '../../09S.02/cf03/boundary.mjs';
import {coreClosure} from '../../09S.02/cf03/closure.mjs';
const read=path=>{const raw=readFileSync(path);if(raw.length>32*1024*1024)throw Error('BOUNDS');return raw;};
// CF03 raw parser 256KiB ceiling is not silently raised; larger real closure must use a reviewed bounded streaming profile.
const input=parseRaw(new TextDecoder('utf-8',{fatal:true}).decode(read(process.argv[2])));
const ctx=parseRaw(new TextDecoder('utf-8',{fatal:true}).decode(read(process.argv[3])));
const inventory=JSON.parse(readFileSync(new URL('../../09S.02/cf03/inventory.json',import.meta.url),'utf8'));
if(ctx.words.length!==504||ctx.occurrences.length!==828||new Set(ctx.words.map(x=>x.id)).size!==504)throw Error('DENOMINATOR');
if(ctx.kinds.length!==4||new Set(ctx.kinds).size!==4||!['HANZI_TO_MEANING','MEANING_TO_HANZI','HANZI_TO_PINYIN','AUDIO_TO_HANZI'].every(x=>ctx.kinds.includes(x)))throw Error('QUIZ_KINDS');
const outcome=coreClosure(input,ctx,inventory.bases);
console.log(JSON.stringify({outcome,scope:'structural closure only, no review authenticity/rights or freeze approval',acceptance:'HOLD'}));
if(outcome!=='OK')process.exitCode=2;
