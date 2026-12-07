# 09G.01 — Pinyin & Reading Normalization Contract
Date: 2026-12-07 | Version 0.1 | **DESIGN CANDIDATE — PO / LANGUAGE / TECHNICAL REVIEW PENDING**
Repository WangJung14/lao-ban-learning; predecessor 348f2e2f53d3727c7699fe761be106feb8498312; integration source pin a2c22b28cd17826fa5d71565a3f5b8c2d0386509. Read-only design, no implementation, migration, CI rerun, production data or develop merge. Last known 09S.01 G-INTEGRATION HOLD, not rechecked here. Continuing design is not approval of DEC09-02/03/10 or runtime behavior.

## 1. Scope and evidence
Reopened [09E.01](TASK_09E_01_LEXICAL_TARGET_IDENTITY_PRIMARY_SENSE_POLICY.md) §5–6, [09A.05 SRS](TASK_09A_05_LEARNING_SRS.md) FR051/052 and AC-051-01/02, [09A.08 backlog](TASK_09A_08_DETAILED_BACKLOG_AC_DOD.md) 09G.01: preserve tones and ü; pin lexical/surface readings and approved rubric; canonical NFC and reviewed numeric variants. Trace BAC-04/07, INV-05/07, G-QUIZ, DEC09-02/03. Read [SearchNormalizer](https://github.com/WangJung14/lao-ban-learning/blob/a2c22b28cd17826fa5d71565a3f5b8c2d0386509/backend/src/main/java/com/laoban/catalog/domain/SearchNormalizer.java), WordContent, CharacterContent and V11 character revisions at exact integration pin. SearchNormalizer uses NFD then removes all Unicode marks, lowercases, maps đ to d, strips and removes whitespace for Pinyin. Thus mā/má/mǎ/mà/ma collapse to ma; lǜ/lù collapse to lu. WordContent uses its nonblank result as basic validation; this is not full syllable/tone validation. CharacterContent uses case-insensitive distinct reading strings, not normalized semantic equality. V11 word_character_links pins source word/character revision and occurrence position plus reading. No silent replacement of existing Catalog search or data. Do not use search keys, ES analyzers or fuzzy similarity in answer grading.
Sources consulted 2026-12-07: [GB/T 16159-2012 official metadata](https://openstd.samr.gov.cn/bzgk/std/newGbInfo?hcno=5645BD8DB9D8D73053AD3A2397E15E74), [MOE announcement](https://www.moe.gov.cn/jyb_xwfb/gzdt_gzdt/s5987/201207/t20120717_139437.html), [university HTML reproduction, §§5/6](https://www.htu.edu.cn/yw/2018/1008/c14029a129573/page.htm), [Unicode UAX #15](https://www.unicode.org/reports/tr15/), [MOE keyboard representation metadata](https://www.moe.gov.cn/jyb_sjzl/ziliao/A19/201001/t20100115_75673.html), [1958 scheme landing page](https://www.moe.gov.cn/jyb_xwfb/moe_2082/siju/yywzxxgls/ztzl_yywzgfbz/195802/t19580201_186000.html) (full scheme page inaccessible in retrieval; do not claim full text reviewed). Sources inform spelling, word boundaries, tone marking and Unicode. Numeric neutral aliases 0/5, explicit modes, strict rejection, bounds, alias scope, and rubric acceptance are local proposed policies, not claims of conformance to every national keyboard rule. No copied external corpus. Examples original illustrative candidates; qualified Mandarin/Vietnamese reviewer and full syllable inventory/source license review required. Not official HSK coverage or actual production curation.

## 2. Separate responsibilities
| Concern | Catalog Search (unchanged) | Learning Normalization (new candidate) |
|---|---|---|
| Goal | forgiving retrieval | exact semantic assessment |
| Tones | can remove | preserve 1–4 plus neutral 0 |
| ü | may collapse into u | retain distinction where spelling requires |
| Syllables | whitespace removal | ordered typed syllable sequence |
| Input | query string | explicit notation mode + bounded response |
| Variants | search ranking | approved exact rubric variants only |
| Truth | no grading | pinned reviewed target/reading/rubric |
Proposed pure domain normalizer with no Spring/JDBC, deterministic Java/TS/Python parity; 09S.02 publishes schemas and vectors, 09K.01 consumes result; backend validates content, mobile scores offline. No server personal attempts. No ASR, audio phonetic scoring, new typed-input user feature in M1: FR051 choice-based questions use canonical option validation, numeric/marked input contract supports authoring/fixtures and future approved typing. Do not promote other FR.

## 3. Typed reading model
Canonical comparison key is ordered list of {base, tone} where base is lower-case canonical Hanyu Pinyin **orthographic syllable** (not IPA or phoneme string), tone integer 0..4 (0 neutral, never unknown). Example lü:4 vs lu:4 distinct. ju/qu/xu/yu use standard u orthography, not ju→jü expansion; distinction n/l preserved. Syllable count/order exact, word boundaries retained separately for display and contextual tasks; for core syllable/reading assessment, optional space between already valid syllables does not alter key. Never concatenate unparsed bases. No tone 5 stored; map numeric 5→0 only candidate alias. NFC text display remains reviewed, with capitalization/word spacing/apostrophe per standard; key not reconstructed from display by stripping marks. Unknown/uncertain reading is explicit editorial blocker, not neutral. 
Reading roles: LEXICAL (reviewed citation/word reading, including lexicalized neutral syllables), CONTEXTUAL_SURFACE (reviewed realization in exact utterance/context), CHARACTER_REFERENCE (standalone character reading for distinct objective, not automatic word fallback). Proposed reading version record: readingId UUID, rev>0, targetId/targetRev, exact wordId/wordRevision, role, contextRef (required for surface), ordered syllables, displayPinyin, occurrence refs (exact word/character revision & position, ordered mapping), source/evidence, normalizationPolicyVersion, reviewDigest. For context crossing words, pin exact passage/segment and ordered spans; no inference solely from word count. M1 no required passage entity: minimal reviewed cue/reference supported by contract proposal; if not representable block until approved. Syllable-to-Han mapping explicitly reviewed; do not require one-to-one for every lexical form (erhua/foreign forms etc). For unsupported mapping, block assessed item, not change word. Reading approval, asset grants and content rights independent. Audio binding pins asset ID/version/association and exact reading role/ref, context and evidence; hash alone does not prove pronunciation. No audio inference from Pinyin or TTS automatically approved.
Rubric pins role, target/reading revisions, policy version and approved finite variant list; each variant exact ordered sequence. Multiple valid readings allowed only reviewed for specific cue, no globally interchangeable shéi/shuí. If cue cannot distinguish heteronyms, approve all valid alternatives for intended objective or block/rewrite prompt; never silently mark valid answer wrong. Unknown role/version/refs/variant set -> BLOCKED_CONTENT not learner failure. 
Example concept: lexical 你好 [ni:3,hao:3], reviewed contextual surface [ni:2,hao:3]; separate role, same sense identity. Ordinary sandhi not new target; actual assessment role/accepted-answer boundary change requires compatibility review per 09E.01.

## 4. Input profiles and normalization rules
Candidate policy ID PINYIN_CORE_V1 (not frozen), explicit notation mode chosen by caller/UI, not inferred from expected answer. M=MARKED: diacritic spelling, unmarked syllable interpreted as neutral *only under explicitly selected marked profile*, never silently missing tone accepted for 1–4. N=NUMBERED: each syllable has one terminal ASCII digit 0..5, no implicit neutral. Mode cannot be selected by testing which makes answer correct; no mixed notation in same input. Numeric forms are input convenience, not published standard spelling. Editor import of raw catalog strings is different: unknown unmarked source data not inferred neutral without review. 
| Rule | Candidate |
|---|---|
| PN-P01 | Validate Unicode scalar sequence and raw bounds before work. Candidate max 128 codepoints, 512 UTF-8 bytes, 32 syllables per core response, 64 approved variants per rubric; longer contextual lessons use separate reviewed limits, no silent truncation. |
| PN-P02 | NFC for canonical equivalence; controlled NFD only to inspect marks, preserve diaeresis and recognize tone mark. Reject unpaired surrogates, controls, bidi/zero-width, unrelated scripts, unsupported combining marks, fullwidth forms; no blanket NFKC. |
| PN-P03 | Explicit ASCII/Pinyin upper/lower case equivalence after allowlist; no locale-sensitive folding, no transliteration/confusable replacement. Allow ASCII space trim/runs as boundary; U+0027 and U+2019 apostrophe explicit aliases (single, between syllables, no empty/leading/trailing separator). No arbitrary punctuation/hyphen strip. |
| PN-P04 | Tone mark map macron U+0304→1, acute U+0301→2, caron U+030C→3, grave U+0300→4. Diaeresis U+0308 is spelling, not tone. Reject duplicate/conflicting marks or unsupported mark placement; validate standard vowel carrier (a then e, ou on o, otherwise last vowel incl iu/ui), no mark on consonant in core profile. |
| PN-P05 | N mode exactly one ASCII tone number per syllable, 0/5→0 candidate, 1–4 unchanged. Reject missing tone, duplicate digit, 6–9, mixed marked form, decimal/sign. Digits delimit even adjacent numeric syllables. |
| PN-P06 | N mode optional reviewed keyboard aliases nv/lv and nu:/lu: and corresponding ü finals only where resultant standard n/l syllable exists; no general v→u, no aliases after j/q/x/y; M mode canonical ü only. Keep orthographic ju/qu/xu/yu; explicit nonstandard jü etc invalid in v1. |
| PN-P07 | Use versioned reviewed legal syllable inventory + exact tone carrier, not regex accepting every consonant/vowel combination. Full allowlist and license/source evidence pending 09S.02; rare ê, syllabic nasal, erhua attached r and dialect spellings explicitly unsupported unless a later profile approved. Ordinary er supported if inventory approves. No forced removal of r. |
| PN-P08 | Segment independently of expected answer; explicit spaces/apostrophe force syllable boundary, no crossing; numeric digits terminate syllables; marked joined spelling bounded DP/trie, preserve marks, reject zero/multiple legal parses (not longest match). In marked joined spelling a/e/o-initial syllable after another needs apostrophe/space in this strict assessment profile; do not silently infer missing separator. |
| PN-P09 | Compare complete ordered canonical token sequences for role-specific reviewed variants. No tone omission matching, edit distance, accent strip, partial prefix, answer-driven segmentation, cross-role automatic fallback or inferred variants. |
| PN-P10 | Validate option collision and cue ambiguity before publication, and fail closed at runtime on unsupported policy or corrupted refs. Separate malformed input vs well-formed wrong answer vs content blocker; no false grade or FSRS update from ordinary practice. |
Algorithm candidate: validate raw → normalize NFC → strict scalar/mark validation and case map → parse boundaries + notation mode → enumerate bounded legal syllable parses (count saturated at 2; memoize offset/previous-boundary state, cap work, reject ambiguity before checking rubric) → emit exact sequence or typed failure → compare against versioned approved sequences. Numeric segment must be a single legal syllable before its digit; do not split it into unnumbered prefix. Marked segment may contain multiple syllables; marks belong to actual syllable carrier, unmarked neutral per mode. Treat unsupported known profile features as UNSUPPORTED only when recognized deterministically, otherwise invalid; not graded correct. Explicit apostrophe permitted at a legal syllable boundary as input convenience, display must be reviewed standard spelling. Whitespace not removed before parsing. Do not use locale-dependent regex whitespace or case mapping. For ambiguous valid parse, request separators; no learner failure from parser ambiguity until 09K policy. No unrestricted backtracking, unbounded candidate lists or accepting invalid content merely because expected answer has same string. Formal inventory, ambiguous segmentation examples and Java/TS/Python implementation deferred; sample expected outcomes are design proposals, not evidence all parses unique.
 
## 5. Lexical and contextual cases
- Third-tone sandhi: adjacent third tones in reviewed context can yield second + third in speech (你好); do not apply blanket substitution across longer chains or boundaries. Lexical question retains citation/lexical role. Surface question requires explicit context and reviewed realization. 
- 一 and 不: contextual tone changes (一天 yi4 tian1; 不是 bu2 shi4; 一个 yi2 ge4 in selected full-tone context) are examples, not a universal executable rule; ordinal, isolation, neutral syllable and other contexts require separate review. 
- Neutral syllables: 谢谢 xie4 xie0, 孩子 hai2 zi0, 吧 ba0 in sentence-final use; distinguish unmarked neutral from unknown source. Do not replace zi0 with standalone zi3 or assume every repetition is neutral. 
- Polyphony: 行 xing2/hang2, 还 hai2/huan2, 看 kan4/kan1; pin target and context. 谁 shei2/shui2 require reviewer to approve variant set and cue. No artificial restriction when both valid for prompt.
- Homophones: same canonical sound can map to multiple Hanzi. Audio-only single-correct options must not include indistinguishable alternatives; use reviewed context or change options. Pinyin answer equivalence is not Hanzi/meaning equivalence. 
- Source conflicts recorded with evidence, exact source refs, unresolved status; no bulk rewrite of 504 words. Display orthography and spoken role separately; standard spelling is not recording of every pitch contour. Tone number here is lexical/surface category, not Chao pitch value. No ASR, no generated audio or assumption spoken audio matches text.
 
## 6. Contract and errors
Candidate pure function normalize(raw, notationMode, policyVersion) => {status, syllables?, issueCode?, offset?}; grade(normalized, pinnedRubric, context) => MATCH / NO_MATCH / INVALID_INPUT / BLOCKED_CONTENT / UNSUPPORTED_POLICY. Proposed issue codes EMPTY, INPUT_LIMIT, INVALID_SCALAR, INVALID_CHAR, INVALID_BOUNDARY, INVALID_TONE_MARK, INVALID_TONE_NUMBER, MIXED_NOTATION, UNKNOWN_SYLLABLE, AMBIGUOUS_SEGMENTATION, UNSUPPORTED_FORM, UNSUPPORTED_POLICY, READING_ROLE_MISMATCH, STALE_PIN, MISSING_APPROVED_VARIANTS, DUPLICATE_OPTION, MEDIA_UNAVAILABLE. Exact taxonomy finalized 09S.02/09K.01. Invalid input gives actionable formatting feedback, not fabricated score; distinction invalid/retry/attempt counting to be approved 09K.01. Valid wrong tone or syllable sequence = NO_MATCH. Unsupported policy/content = block item and report, no score denominator inflation. Never leak correct answer before approved feedback. Choice question receives option ID, not arbitrary string; normalize options at authoring/validation, store exact canonical sequences, verify runtime integrity and role; never trust client-reported grade or hidden input for server approval. Session generation pins rubric + policy; no automatic regrading old attempts or state migration. 
Example (symbolic, not API payload): lexical target 你好, wordRevision 3, readingRev 1, policy PINYIN_CORE_V1, accepted [[{base:"ni",tone:3},{base:"hao",tone:3}]], display "nǐ hǎo". Surface accepted [[{base:"ni",tone:2},{base:"hao",tone:3}]] only with exact surface context. Never combine both by default. Canonical serialization/digests and exact IDs 09S.02; version inventory/aliases/limits/segmentation semantics together; change assessed semantic boundary triggers rubric/card compatibility decision, no silent overwrite.
 
## 7. Proposed golden normalization and rubric vectors
93 synthetic cases; 28 AC01, 28 AC02, 37 AC03. M=MARKED, N=NUMBERED. Key notation base:tone separated by spaces, — no key. OK means proposed parser acceptance, not correctness. MATCH/NO_MATCH/BLOCKED_CONTENT are proposed grading outcomes against the described pinned synthetic rubric/context. Inputs JSON quoted; invisible characters need explicit codepoint fixtures (PN029 NFD lu+0308+0300, PN030 ma+030C, PN046 extra acute, PN049 zero width, PN050 Cyrillic a); symbolic bound/invalid surrogate rows are test construction instructions, not literal input. Exact fixture representation and expected unique parsing to be verified independently, not actual tests. Some cases depend on approved syllable inventory and mode/alias choices. All NOT_RUN/BLOCKED_POLICY, qualified language review pending.
| ID | Trace | Mode | Input | Expected key | Expected status | Condition |
|---|---|---|---|---|---|---|
| PN001 | AC01 | M | "mā" | ma:1 | OK | tone 1 |
| PN002 | AC01 | M | "má" | ma:2 | OK | tone 2 |
| PN003 | AC01 | M | "mǎ" | ma:3 | OK | tone 3 |
| PN004 | AC01 | M | "mà" | ma:4 | OK | tone 4 |
| PN005 | AC01 | M | "ma" | ma:0 | OK | explicit MARKED mode treats unmarked as neutral, not unknown |
| PN006 | AC01 | N | "ma0" | ma:0 | OK | neutral explicit |
| PN007 | AC01 | N | "ma5" | ma:0 | OK | neutral alias candidate |
| PN008 | AC01 | N | "ma" | — | INVALID | missing number |
| PN009 | AC01 | M | "lǜ" | lü:4 | OK | diaeresis preserved |
| PN010 | AC01 | M | "lù" | lu:4 | OK | distinct from lü |
| PN011 | AC01 | N | "lv4" | lü:4 | OK | n/l keyboard alias candidate |
| PN012 | AC01 | N | "lu:4" | lü:4 | OK | n/l keyboard alias candidate |
| PN013 | AC01 | N | "lu4" | lu:4 | OK | not lü |
| PN014 | AC01 | N | "nv3" | nü:3 | OK | alias candidate |
| PN015 | AC01 | N | "nu3" | nu:3 | OK | not nü |
| PN016 | AC01 | N | "ju4" | ju:4 | OK | standard spelling after j |
| PN017 | AC01 | N | "jv4" | — | INVALID | no alias for j/q/x/y |
| PN018 | AC01 | M | "jǜ" | — | INVALID | nonstandard orthographic spelling in strict v1 |
| PN019 | AC01 | M | "qù" | qu:4 | OK | do not rewrite standard u |
| PN020 | AC01 | N | "xue2" | xue:2 | OK | standard spelling |
| PN021 | AC01 | M | "yǔ" | yu:3 | OK | standard spelling |
| PN022 | AC01 | N | "yü3" | — | INVALID | nonstandard spelling |
| PN023 | AC01 | M | "shǔi" | — | INVALID | ui mark on i |
| PN024 | AC01 | M | "shuǐ" | shui:3 | OK | ui mark on i |
| PN025 | AC01 | M | "lǐu" | — | INVALID | iu mark on u |
| PN026 | AC01 | M | "liǔ" | liu:3 | OK | iu mark on u |
| PN027 | AC01 | M | "gúo" | — | INVALID | uo mark on o |
| PN028 | AC01 | M | "guó" | guo:2 | OK | uo mark on o |
| PN029 | AC03 | M | "lǜ" | lü:4 | OK | NFD canonical equivalent of lǜ |
| PN030 | AC03 | M | "mǎ" | ma:3 | OK | decomposed tone |
| PN031 | AC03 | M | "MǍ" | ma:3 | OK | ASCII/pinyin case fold after allowlist |
| PN032 | AC03 | M | "  nǐ   hǎo  " | ni:3 hao:3 | OK | trim ASCII spaces, preserve boundaries |
| PN033 | AC03 | N | "ni3hao3" | ni:3 hao:3 | OK | numeric tone terminates each syllable |
| PN034 | AC03 | N | "ni3 hao3" | ni:3 hao:3 | OK | explicit separator |
| PN035 | AC03 | M | "nǐhǎo" | ni:3 hao:3 | OK | unique legal marked segmentation under candidate grammar |
| PN036 | AC03 | M | "xī'ān" | xi:1 an:1 | OK | apostrophe boundary |
| PN037 | AC03 | M | "xī’ān" | xi:1 an:1 | OK | U+2019 explicit alias |
| PN038 | AC03 | M | "xiān" | xian:1 | OK | one syllable, not xi an |
| PN039 | AC03 | N | "xi1an1" | xi:1 an:1 | OK | digits delimit syllables |
| PN040 | AC03 | M | "xīān" | — | INVALID | joined a-initial needs apostrophe or explicit space |
| PN041 | AC03 | N | "ni3hao" | — | INVALID | missing second tone number |
| PN042 | AC03 | N | "nǐ3" | — | INVALID | mixed marked and numeric |
| PN043 | AC03 | M | "ni3" | — | INVALID | numeric in marked mode |
| PN044 | AC03 | N | "ma33" | — | INVALID | two digits |
| PN045 | AC03 | N | "ma6" | — | INVALID | tone out of range |
| PN046 | AC03 | M | "mā́" | — | INVALID | two tone marks |
| PN047 | AC03 | M | "mạ" | — | INVALID | Vietnamese dot below not tone mark |
| PN048 | AC03 | M | "ｍǎ" | — | INVALID | fullwidth character no NFKC |
| PN049 | AC03 | M | "m​a" | — | INVALID | zero-width space |
| PN050 | AC03 | M | "mа" | — | INVALID | Cyrillic a |
| PN051 | AC03 | N | "ma３" | — | INVALID | fullwidth digit |
| PN052 | AC03 | M | "ni\t hao" | — | INVALID | tab |
| PN053 | AC03 | M | "ni--hao" | — | INVALID | hyphen not silently removed |
| PN054 | AC03 | M | "'nǐ" | — | INVALID | leading apostrophe |
| PN055 | AC03 | M | "xī''ān" | — | INVALID | empty segment |
| PN056 | AC03 | M | "" | — | INVALID | empty |
| PN057 | AC03 | N | "  " | — | INVALID | whitespace only |
| PN058 | AC03 | M | "<129 codepoints>" | — | INVALID | symbolic bound test, actual 129 ASCII chars |
| PN059 | AC03 | M | "<33 valid syllables>" | — | INVALID | symbolic syllable bound test |
| PN060 | AC03 | M | "<unpaired surrogate>" | — | INVALID | symbolic invalid UTF-16 |
| PN061 | AC03 | N | "xiong1" | xiong:1 | OK | legal syllable |
| PN062 | AC03 | N | "bong1" | — | INVALID | not in standard syllable inventory |
| PN063 | AC03 | M | "huār" | — | UNSUPPORTED | erhua attached suffix outside v1 reviewed profile |
| PN064 | AC03 | M | "ê" | — | UNSUPPORTED | rare syllable profile deferred |
| PN065 | AC03 | M | "m̀" | — | UNSUPPORTED | syllabic nasal profile deferred |
| PN066 | AC02 | M | "nǐ hǎo" | ni:3 hao:3 | MATCH | lexical rubric ni3 hao3 |
| PN067 | AC02 | M | "ní hǎo" | ni:2 hao:3 | NO_MATCH | same lexical rubric |
| PN068 | AC02 | N | "ni2 hao3" | ni:2 hao:3 | MATCH | explicit surface rubric |
| PN069 | AC02 | N | "ni3 hao3" | ni:3 hao:3 | NO_MATCH | surface-only objective |
| PN070 | AC02 | M | "xièxie" | xie:4 xie:0 | MATCH | approved neutral second syllable |
| PN071 | AC02 | N | "xie4xie4" | xie:4 xie:4 | NO_MATCH | neutral required |
| PN072 | AC02 | M | "hái zi" | hai:2 zi:0 | MATCH | approved lexical word 孩子 |
| PN073 | AC02 | N | "hai2zi3" | hai:2 zi:3 | NO_MATCH | standalone character tone not valid here |
| PN074 | AC02 | N | "bu2shi4" | bu:2 shi:4 | MATCH | reviewed surface 不是 |
| PN075 | AC02 | N | "bu2shi4" | bu:2 shi:4 | NO_MATCH | lexical-only 不是 bu4 shi4 |
| PN076 | AC02 | N | "yi2ge4" | yi:2 ge:4 | MATCH | reviewed surface 一个 with ge4 in selected context |
| PN077 | AC02 | N | "yi4tian1" | yi:4 tian:1 | MATCH | reviewed surface 一天 |
| PN078 | AC02 | N | "xing2" | xing:2 | NO_MATCH | 行业 target context háng |
| PN079 | AC02 | N | "hang2" | hang:2 | MATCH | 行业 cue selects háng |
| PN080 | AC02 | N | "huan2" | huan:2 | NO_MATCH | 还有 target context hái |
| PN081 | AC02 | N | "ba1" | ba:1 | NO_MATCH | 好吧 particle ba0 |
| PN082 | AC02 | N | "ba0" | ba:0 | MATCH | same particle objective |
| PN083 | AC02 | N | "shei2" | shei:2 | MATCH | 谁 rubric explicitly lists shei2 and shui2 |
| PN084 | AC02 | N | "shui2" | shui:2 | MATCH | same approved dual variant rubric |
| PN085 | AC02 | N | "shui2" | shui:2 | NO_MATCH | single-reading rubric only shei2; reviewer must validate cue permits exclusion, otherwise BLOCKED_CONTENT |
| PN086 | AC02 | N | "ma3" | ma:3 | NO_MATCH | ma1 rubric |
| PN087 | AC02 | N | "lu4" | lu:4 | NO_MATCH | lü4 rubric |
| PN088 | AC02 | N | "xi1an1" | xi:1 an:1 | NO_MATCH | xian1 rubric, boundary distinct |
| PN089 | AC02 | N | "shi4" | shi:4 | BLOCKED_CONTENT | audio-to-Hanzi options 是/事 both homophonous; no disambiguating audio context |
| PN090 | AC02 | N | "ni3hao3" | ni:3 hao:3 | BLOCKED_CONTENT | stale word/target revision or wrong normalization version |
| PN091 | AC02 | N | "ni3hao3" | ni:3 hao:3 | BLOCKED_CONTENT | required reading role or approved variant list missing |
| PN092 | AC02 | N | "ni3hao3" | ni:3 hao:3 | BLOCKED_CONTENT | two scored options normalize to same sequence |
| PN093 | AC02 | N | "ni3hao3" | ni:3 hao:3 | BLOCKED_CONTENT | required audio unavailable or mismatched exact reading for audio question |
Add property tests in 09S.02/implementation: NFC/NFD equivalence for legal marks, numeric and marked keys equal for reviewed sequences, different tone/ü/order not equal, invalid scalars rejected consistently across Java/TS/Python, no parsing dependent on answer, bounded ambiguous adversarial strings, alias scope, strict version mismatch, exact role pin, duplicate normalized options, offline deterministic fixture checks. For genuine ambiguity in supported grammar, find/review concrete vector before freeze; do not falsely claim one exists in these examples. Fuzz bounded parser and measure actual CPU/memory later; no benchmark claim. Golden fixtures must specify exact codepoints/JSON escaping and reviewed allowed syllable table version. Structural count verification only in this task.

## 8. Decisions and integration handoff
| Proposal | Recommendation | Pending |
|---|---|---|
| G01-D01 | separate learning normalizer from SearchNormalizer | TL/DEC09-02/03 |
| G01-D02 | orthographic base + tone 0..4 sequence, explicit role | language reviewer |
| G01-D03 | explicit MARKED/NUMBERED mode, numeric 0/5 and limited n/l aliases | PO/reviewer, keyboard usability |
| G01-D04 | strict NFC + allowlist + bounded independent parser | TL/reviewer, exact full inventory and parity |
| G01-D05 | context-specific lexical/surface variants, no automatic sandhi scoring | language reviewer/09K.01 |
| G01-D06 | blocked ambiguity/unsupported forms, preserve historical grading | DEC09-03/11, 09K.01/09M.02 |
| G01-D07 | limits and typed errors, not new typing/ASR feature | TL/PO and device evidence |
09K.01 core quiz uses exact accepted sets, normalized option collision checks, learned pool and prompt context; 09M.01/02 consumes semantic identity only, no FSRS rating from Pinyin quiz; 09F/H exact occurrence/audio validation; 09S.02 owns final schema/inventory/normalizer version and cross-language fixtures; 09G.02 guided teaching only if approved; 09E.02 and implementation blocked by G-INTEGRATION. Reviewer must approve actual language examples, all variants, full syllable inventory, mode/aliases, ambiguity and unsupported inventory scope before freeze; any actual eligible word unsupported blocks relevant full-core closure, not silently dropped. No real HSK dataset reviewed, no license clearance, no executable parser, no production scoring policy.
 
## 9. Acceptance & self-review
| AC | Design evidence | Status |
|---|---|---|
| 09G.01-AC01 | tone/ü preserved, mark carrier and numeric rules, negative rubric and parser vectors | DESIGN_SPECIFIED; tests NOT_RUN |
| 09G.01-AC02 | reading role, context and exact rubric, ambiguity, media/variant cases, independent from search | DESIGN_SPECIFIED; language approval pending |
| 09G.01-AC03 | NFC, codepoints, explicit mode, alias/segment/invalid/boundary vectors | DESIGN_SPECIFIED; inventory and cross-language execution pending |
DoD not satisfied: qualified language reviewer approval and golden executable cross-language validation still pending. Static authoring count 93 scenarios, 10 policy rules, 7 proposed decisions. No source code, contract schema, migration, CI or merge changes. No unsupported claim of complete GB/T compliance; full scheme retrieval unavailable, actual standard inventory/keyboard details and rare form policy must be verified before code. Verdict DESIGN COMPLETE FOR REVIEW — NOT APPROVED TO IMPLEMENT. Next 09K.01 Core Quiz & Rubric Policy design; use this draft conditionally and record unresolved decisions.
