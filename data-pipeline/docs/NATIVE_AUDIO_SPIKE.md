# Native audio spike (local only)

Source: [audio-cmn](https://github.com/hugolpz/audio-cmn), pinned commit
f759a0f18f27690742957619e1248ed91e9b3f2c. Index the two 64k Git trees, not
individual web searches. Only single-character requests can match standalone
Pinyin syllables; neutral tone is not replaced with tone one. Whole-word
filename matches lack reading metadata and always require pronunciation review.
No automatic concatenation. The downloaded original MP3 is retained without
re-encoding, verified against the Git blob SHA-1 and recorded with SHA-256.
The same verified blob is reused across words and reruns.

From data-pipeline, using the existing virtual environment and FFmpeg:

```powershell
python -m laoban_pipeline media index-sources
python -m laoban_pipeline media match-audio --input "data/raw/hanzii_hsk1.json" --output data/media/native-hsk1
python -m laoban_pipeline media download-audio --input data/media/native-hsk1/matches.json --output data/media/native-hsk1
explorer .\data\media\native-hsk1\review.html
```

Use your actual source path. Raw Hanzii arrays with id, hanzi, pinyin and
meaning_vi, prepared-1 data and existing benchmark arrays are accepted.
Run the last command again to reuse verified clips. A missing entry stays missing;
a failed candidate may try the next indexed candidate. This is a preview only;
no automatic TTS fallback, no Shtooka/Wikimedia adapters, no approval editing,
no backend import or publish. The source README reports CC BY-SA; exact
license versions and individual recording provenance require verification before
distribution. Store media and dataset under ignored data/; never commit them.
