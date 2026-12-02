# Lao Ban Learning — Native Audio V3

V3 supplements V1 and V2 without changing their files. It indexes the Mandarin
Lingua Libre category on Commons (metadata only, paginated), optionally extracts
explicit simplified/traditional aliases from the existing local Kaikki JSONL,
matches unresolved vocabulary, and downloads individual original recordings.
It does not require another bulk audio or dictionary download.

Run in data-pipeline with the existing Python environment, httpx, FFmpeg and
ffprobe. Check that libmp3lame is available. Keep the prior V1 and V2 manifests
unchanged; supplements are tied to their source manifest checksums.

## Commands (PowerShell)

```powershell
python -m unittest discover -s tests -p test_native_v3.py -v
python -m laoban_pipeline.media.audio.native_v3 index --catalog data/media/lingua-libre.json --contact https://github.com/WangJung14/lao-ban-learning
python -m laoban_pipeline.media.audio.native_v3 aliases --v1 data/media/native-hsk1/manifest.json --v2 data/media/native-hsk1-v2/manifest.json --source data/raw/kaikki-zh.jsonl --output data/media/native-v3-aliases.json
python -m laoban_pipeline.media.audio.native_v3 match --v1 data/media/native-hsk1/manifest.json --v2 data/media/native-hsk1-v2/manifest.json --catalog data/media/lingua-libre.json --aliases data/media/native-v3-aliases.json --output data/media/native-hsk1-v3
python -m laoban_pipeline.media.audio.native_v3 download --v1 data/media/native-hsk1/manifest.json --v2 data/media/native-hsk1-v2/manifest.json --catalog data/media/lingua-libre.json --aliases data/media/native-v3-aliases.json --output data/media/native-hsk1-v3 --contact https://github.com/WangJung14/lao-ban-learning
Invoke-Item .\data\media\native-hsk1-v3\review.html
python -m laoban_pipeline.media.audio.native_v3 merge --v1 data/media/native-hsk1/manifest.json --v2 data/media/native-hsk1-v2/manifest.json --v3 data/media/native-hsk1-v3/manifest.json --output data/media/native-hsk1-merged
Invoke-Item .\data\media\native-hsk1-merged\review.html
```

The aliases step is optional; omit --aliases in match and download if it was
not run. It streams the existing dataset and never downloads a new one.

## Safety and limits

- The Commons category contains Mandarin recordings, but speaker nativeness,
  accent, pronunciation and tones are not certified. Exact word/alias title
  matches remain pending human review. No automatic pronunciation approval.
- Audio metadata (speaker, original file SHA1, source page and license) is
  retained. Only fixed Commons API and upload hosts are used, with no redirects.
  Original file size and SHA1 are checked, followed by MP3 conversion and
  technical validation. Re-running download reuses valid cached recordings.
- Merge checks input manifest fingerprints and local clip SHA256, preserves the
  first successful version, and copies into a separate output folder with
  SHA256-based deduplication. It does not erase older folders. Deduplication is
  byte identity, not acoustic similarity.
- Sinodex and other Shtooka collections are not implemented in this increment;
  evaluate remaining coverage before downloading them.
- Do not commit any generated catalogs, manifests, aliases, clips, or raw data.
  They live under the existing ignored data-pipeline/data directory.
- No TTS fallback, R2 upload, backend import, publishing or rights approval.
- Synthetic tests are provided. Live API, audio conversion and coverage need
  verification on the user's local environment; exact coverage is unknown.

Sources:
https://commons.wikimedia.org/wiki/Category:Lingua_Libre_pronunciation-cmn
https://commons.wikimedia.org/wiki/Help:Lingua_Libre/APIs
