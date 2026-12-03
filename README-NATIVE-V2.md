# Lao Ban Learning — Native Audio V2 (local supplement)

V2 is an independent supplemental module. It preserves existing V1 source and
downloaded audio, and selects only MISSING or FAILED items from the V1 manifest.
Run from data-pipeline in the existing virtual environment (Python 3.11+,
httpx, FFmpeg and ffprobe). Download the Chinese JSONL file from the English
Wiktionary extraction at https://kaikki.org/dictionary/Chinese/index.html
(Download section; the postprocessed dataset is marked deprecated and may be
removed). Store it under data/raw/kaikki-zh.jsonl, or use a compatible JSONL.gz
snapshot. The importer expects word, lang_code, forms and sounds as in the English
Wiktextract schema. Do not use the Chinese-language edition as a drop-in replacement.
Do not download the bulk audio archive.

```powershell
python -m unittest discover -s tests -p test_native_v2.py -v
python -m laoban_pipeline.media.audio.native_v2 index --source data/raw/kaikki-zh.jsonl --catalog data/media/native-v2.sqlite
python -m laoban_pipeline.media.audio.native_v2 match --v1 data/media/native-hsk1/manifest.json --catalog data/media/native-v2.sqlite --output data/media/native-hsk1-v2
python -m laoban_pipeline.media.audio.native_v2 download --v1 data/media/native-hsk1/manifest.json --catalog data/media/native-v2.sqlite --output data/media/native-hsk1-v2 --contact https://github.com/WangJung14/lao-ban-learning
Invoke-Item .\data\media\native-hsk1-v2\review.html
```

V2 uses explicit simplified/traditional aliases and Mandarin/Standard tags, not
fuzzy character or tone matching. A filename reading is considered corroborated
only when present in the entry's Pinyin metadata; other candidates remain HANZI_ONLY.
Numeric and accented Pinyin are not converted into each other in this version.
Metadata does not establish speaker nativeness or pronunciation quality.
File-specific Commons metadata is retained; human pronunciation and rights review
are required. Download validates MP3 codec/duration and FFmpeg decoding; local
SHA256 and file metadata enable reuse. No original/transcoded byte identity is
asserted. No redirects or arbitrary host downloads. Rerun download to reuse cached
clips. Network requests are sequential; failures remain explicit. No automatic
TTS, merge, publication, R2 upload, or backend import. V1 and V2 are separate.

Synthetic tests cover aliases, Mandarin filtering, tone mismatch, input protection
and unsafe URLs. Full real-dataset and network integration tests are still pending.
The existing gitignore excludes data-pipeline/data/; do not force-add generated
catalogs, manifests, clips or third-party datasets. Keep a separate local backup.
