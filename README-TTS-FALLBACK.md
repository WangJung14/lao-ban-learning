# Hybrid Audio Pipeline — Kokoro fallback

Run commands from data-pipeline in the existing Python virtual environment.
Keep native-hsk1-merged unchanged (461 downloaded entries in the initial HSK1 run).
V4 found no additional candidates; it need not be downloaded or merged.

## Setup and tests

```powershell
python -m unittest discover -s tests -p test_tts_fallback.py -v
python -m pip install -e ".[dev,tts]"
python -m laoban_pipeline media setup-model --provider kokoro --voice zf_001 --device cpu
```

Use Python 3.11/3.12 and FFmpeg from PATH. Setup reuses the pinned model cache.
For a male comparison, run setup-model again with --voice zm_010.

## Listen to a small sample first

```powershell
python -m laoban_pipeline.media.audio.tts_fallback generate --base data/media/native-hsk1-merged/manifest.json --output data/media/native-hsk1-tts --voice zf_001 --speed 0.8 --limit 5 --confirm-license
Invoke-Item ".\data\media\native-hsk1-tts\review.html"
```

Confirm permission to use the source text before supplying --confirm-license.
Try --speed 0.7 or --voice zm_010 in a different output directory if desired.
The speed range is 0.6 to 1.2. Older Kokoro calls retain speed 1.0 by default.
These are candidate settings, not an assurance of correct tones or clarity.

## Generate the complete missing batch

```powershell
python -m laoban_pipeline.media.audio.tts_fallback generate --base data/media/native-hsk1-merged/manifest.json --output data/media/native-hsk1-tts --voice zf_001 --speed 0.8 --confirm-license
Invoke-Item ".\data\media\native-hsk1-tts\review.html"
```

Omit --limit to generate all missing/failed vocabulary. Use the same
configuration and output as the chosen sample to reuse checksum-validated
cache entries. The provider fingerprint includes speed and voice. A failed
entry stays failed; running again retries unresolved generation, with successful
clips reused. Source Pinyin is review metadata, not guaranteed synthesis control.
Do not assemble individual syllable recordings into words.

## Merge after listening

```powershell
python -m laoban_pipeline.media.audio.tts_fallback merge --base data/media/native-hsk1-merged/manifest.json --tts data/media/native-hsk1-tts/manifest.json --output data/media/native-hsk1-hybrid
Invoke-Item ".\data\media\native-hsk1-hybrid\review.html"
```

Merge rejects sample-only supplements, verifies the base checksum and clip
SHA256, preserves previous native entries and records TTS provenance, model,
voice, speed, and phonemes. TTS entries use pipelineVersion 5 and
audioSourceType TTS. A full batch with failed items may still merge, but
those entries remain unresolved. No automatic pronunciation/rights approval,
upload, import or publication. Keep all generated outputs under ignored data/.
Five synthetic tests are included; model output and actual coverage require
local verification. No paid API is used.
