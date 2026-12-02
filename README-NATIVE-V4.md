# Native Audio Pipeline V4 — final coverage

V4 supplements a local V1–V3 merged manifest, without changing earlier audio.
Start from data-pipeline, with the existing Python environment, httpx, FFmpeg
and ffprobe. Use the existing Kaikki Chinese JSONL and V3 alias file.

## 1. Run tests and prepare the base if needed
```powershell
python -m unittest discover -s tests -p test_native_v4.py -v
python -m laoban_pipeline.media.audio.native_v3 merge --v1 data/media/native-hsk1/manifest.json --v2 data/media/native-hsk1-v2/manifest.json --v3 data/media/native-hsk1-v3/manifest.json --output data/media/native-hsk1-merged
```

## 2. Benchmark existing sources before downloading
```powershell
python -m laoban_pipeline.media.audio.native_v4 match --base data/media/native-hsk1-merged/manifest.json --kaikki data/raw/kaikki-zh.jsonl --aliases data/media/native-v3-aliases.json --output data/media/native-hsk1-v4 --contact https://github.com/WangJung14/lao-ban-learning
```

Match streams the existing Kaikki file and probes exact Hanzi-based Commons
filenames in small API batches. No audio bytes are downloaded. Kaikki audio
must have explicit Mandarin tags, but Standard and mp3_url are no longer
required. Exact-title candidates are weaker and need human language/reading
review. Existing Pinyin comparison is conservative and not a complete
numeric-to-diacritic conversion. Coverage counts may overlap across sources.
Omit --aliases if the V3 alias file is unavailable. --no-commons disables
exact-title API probes, not downloads of Kaikki-linked Commons audio.

## 3. Download and review
```powershell
python -m laoban_pipeline.media.audio.native_v4 download --base data/media/native-hsk1-merged/manifest.json --kaikki data/raw/kaikki-zh.jsonl --aliases data/media/native-v3-aliases.json --output data/media/native-hsk1-v4 --contact https://github.com/WangJung14/lao-ban-learning
Invoke-Item .\data\media\native-hsk1-v4\review.html
```

Download recomputes discovery, uses the fixed Commons upload host and checks
original size/SHA1 before MP3 conversion and technical validation. Successful
clips have local checksums and cached metadata. Failed candidates are logged.
No automatic pronunciation or distribution approval.

## 4. Optional: local Shtooka or Sinodex recording pack

Only use an authorized, already extracted pack, in its own directory under
data/raw. Source sites:
- https://fsi-languages.yojik.eu/audiocollections/audiocollections.html
- https://sinodex.org/

Add --pack data/raw/shtooka-congcong --pack-kind SHTOOKA to match/download
to inspect SWAC_TEXT and SWAC_LANG metadata via ffprobe. For a Sinodex pack,
use --pack data/raw/sinodex --pack-kind SINODEX instead. Sinodex matching
requires a complete Hanzi title or filename. This is a generic local adapter,
not a verified parser of the real Sinodex archive. Its rights and speaker
provenance remain pending review; do not publish without permission.
Run each pack in a separate output folder and merge the best supplement
before using the next merged manifest as the new --base.
No automatic archive download or extraction is implemented.

## 5. Merge only after listening
```powershell
python -m laoban_pipeline.media.audio.native_v4 merge --base data/media/native-hsk1-merged/manifest.json --v4 data/media/native-hsk1-v4/manifest.json --output data/media/native-hsk1-final
Invoke-Item .\data\media\native-hsk1-final\review.html
```

The output preserves all previously downloaded entries and uses SHA256-based
byte deduplication. The new merged manifest can be used as the base for
another V4 source pass. Do not modify the input manifests in place.
All raw datasets, generated manifests and MP3s stay under ignored data/.
Only source, tests and documentation are committed.

Seven synthetic unit tests are provided. Real coverage, network and actual
pack compatibility are not yet verified. No TTS, upload or publishing.
