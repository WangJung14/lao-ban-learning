# BE-07.09.01 — Mandarin TTS technical spike

Baseline develop 4894bb0. Local CPU by default. No model training or hosted
inference, no private dataset, no audio binaries or model weights in Git.

## Candidate and release gate

- Kokoro 82M Mandarin v1.1-zh, model repository revision
  01e7505bd6a7a2ac4975463114c3a7650a9f7218; Apache-2.0 declared on model card.
- Model weight SHA-256:
  b1d8410fa44dfb5c15471fd6c4225ea6b4e9ac7fa03c98e8bea47a9928476e2b
- Candidate voice zf_001 (upstream example), not final production voice.
- Official model: https://huggingface.co/hexgrad/Kokoro-82M-v1.1-zh/tree/01e7505bd6a7a2ac4975463114c3a7650a9f7218
- Official Mandarin example: https://huggingface.co/hexgrad/Kokoro-82M-v1.1-zh/blob/01e7505bd6a7a2ac4975463114c3a7650a9f7218/samples/make_zh.py
- Frontend: https://github.com/hexgrad/misaki/blob/main/misaki/zh_frontend.py
- Fallback candidate MeloTTS; cloud candidate Google TTS only after cost and
  terms approval. No paid account or provider selected by this spike.

Model license metadata is not blanket legal clearance. Review voice/training
provenance, dependency licenses and distribution rights before publication.
All generated clips remain PENDING_REVIEW. No automated approval or upload.

## Evaluation

50 original test cases in tests/fixtures/mandarin_tts_spike.json:
15 basic, 10 tones, 10 polyphonic, 10 sandhi/neutral tone, 5 sentences.
Pinyin is the expected dictionary reading. Explicit phonemes use the v1.1
Mandarin model vocabulary (not IPA), with candidate readings that still need
human validation. Automatic Hanzi G2P is not guaranteed to match pinyin.
Never silently treat a Pinyin metadata field as enforced pronunciation.

Review each clip for exact syllables, tones, sandhi, naturalness and truncation.
Record reviewer, decision, remarks, file SHA-256; compare actual results with
expected reading. Target weights 40% pronunciation, 25% tones, 15% naturalness,
10% latency, 5% resource, 5% integration. No known wrong reading accepted.
Record device, runtime, model and voice revision. Compare MeloTTS if Kokoro
does not satisfy the quality gate. No numerical result until measured.
The fixture uses ordinary synthetic examples, not the user's Hanzii dataset.

## Implementation order

1. This spike fixture and design.
2. Optional local provider, pinned artifacts, CPU/GPU explicit selection.
3. Generate WAV/MP3 with bounded decoder validation, checksum, cache and manifest.
4. CLI and automated tests without downloading AI models in routine CI.
5. Run actual benchmark and listen to all 50 outputs; approve provider/voice
   only after pronunciation and licensing gates.
6. Backend storage, asset upload, immutable revision associations, coverage
   and integration with the reviewed audio import workflow (separate tasks).
No publish, frontend, paid API, or changes to existing DB at this stage.
