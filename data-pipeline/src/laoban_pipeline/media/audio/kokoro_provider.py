"""Pinned Kokoro v1.1 Mandarin model; imports AI dependencies only on demand."""

import hashlib
from importlib.metadata import version
from pathlib import Path

from laoban_pipeline.dataset import PipelineError

from .models import SAMPLE_RATE, AudioRequest, SynthesisResult

MODEL_REPO = "hexgrad/Kokoro-82M-v1.1-zh"
MODEL_REVISION = "01e7505bd6a7a2ac4975463114c3a7650a9f7218"
MODEL_SHA256 = "b1d8410fa44dfb5c15471fd6c4225ea6b4e9ac7fa03c98e8bea47a9928476e2b"
MODEL_FILE = "kokoro-v1_1-zh.pth"
CANDIDATE_VOICES = {"zf_001", "zm_010"}


def sha256_file(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def model_files(
    voice: str, *, download: bool = False, cache_dir: Path | None = None
) -> dict[str, Path]:
    if voice not in CANDIDATE_VOICES:
        raise PipelineError("Choose an approved benchmark candidate voice")
    try:
        from huggingface_hub import hf_hub_download
    except ImportError:
        raise PipelineError(
            'Install optional dependencies: pip install -e ".[tts]"'
        ) from None

    paths = {}
    try:
        for name, filename in (
            ("config", "config.json"),
            ("weights", MODEL_FILE),
            ("voice", f"voices/{voice}.pt"),
        ):
            paths[name] = Path(
                hf_hub_download(
                    repo_id=MODEL_REPO,
                    filename=filename,
                    revision=MODEL_REVISION,
                    cache_dir=cache_dir,
                    local_files_only=not download,
                    token=False,
                )
            )
    except Exception:
        raise PipelineError(
            "Pinned model artifacts unavailable; run setup-model"
        ) from None
    if sha256_file(paths["weights"]) != MODEL_SHA256:
        raise PipelineError("Model weight checksum mismatch")
    return paths


class KokoroProvider:
    def __init__(
        self,
        voice: str = "zf_001",
        device: str = "cpu",
        *,
        cache_dir: Path | None = None,
        speed: float = 1.0,
    ):
        if not 0.6 <= speed <= 1.2:
            raise PipelineError("Speed must be between 0.6 and 1.2")
        self._speed = float(speed)
        if device not in {"cpu", "cuda"}:
            raise PipelineError("Device must be cpu or cuda")
        paths = model_files(voice, cache_dir=cache_dir)
        try:
            import numpy as np
            import soundfile as sf
            import torch
            from kokoro import KModel, KPipeline
        except ImportError:
            raise PipelineError(
                'Install optional dependencies: pip install -e ".[tts]"'
            ) from None
        if device == "cuda" and not torch.cuda.is_available():
            raise PipelineError(
                "CUDA unavailable; use cpu or install compatible PyTorch"
            )

        self._np = np
        self._sf = sf
        self._torch = torch
        self._model = (
            KModel(
                repo_id=MODEL_REPO,
                config=str(paths["config"]),
                model=str(paths["weights"]),
            )
            .to(device)
            .eval()
        )
        self._pipeline = KPipeline(
            lang_code="z",
            repo_id=MODEL_REPO,
            model=self._model,
        )
        self._voice = torch.load(paths["voice"], weights_only=True, map_location="cpu")
        self._fingerprint = {
            "provider": "KOKORO",
            "repo": MODEL_REPO,
            "revision": MODEL_REVISION,
            "weightSha256": MODEL_SHA256,
            "configSha256": sha256_file(paths["config"]),
            "voiceSha256": sha256_file(paths["voice"]),
            "voiceId": voice,
            "device": device,
            "speed": self._speed,
            "locale": "zh-CN",
            "license": "Apache-2.0 (model card; distribution review pending)",
            "dependencies": {
                name: version(name)
                for name in ("kokoro", "misaki", "torch", "pypinyin", "soundfile")
            },
        }

    def fingerprint(self) -> dict:
        return self._fingerprint.copy()

    def generate(self, request: AudioRequest, destination: Path) -> SynthesisResult:
        if request.phonemes is None:
            # G2P may choose a different reading. Pinyin is review metadata only.
            phonemes, _ = self._pipeline.g2p(request.hanzi)
            mode = "AUTO_G2P"
        else:
            phonemes = request.phonemes
            mode = "EXPLICIT_PHONEMES"

        if not phonemes or len(phonemes) > 510:
            raise PipelineError("Empty or excessive model phoneme sequence")
        if any(char not in self._model.vocab for char in phonemes):
            raise PipelineError(
                "Unsupported model phonemes; pronunciation review required"
            )
        with self._torch.inference_mode():
            results = list(
                self._pipeline.generate_from_tokens(
                    phonemes,
                    voice=self._voice,
                    speed=self._speed,
                )
            )
        if len(results) != 1 or results[0].audio is None:
            raise PipelineError("Unexpected model output")
        audio = results[0].audio.detach().cpu().numpy()
        if (
            audio.ndim != 1
            or not 0 < len(audio) <= SAMPLE_RATE * 30
            or not self._np.isfinite(audio).all()
            or self._np.max(self._np.abs(audio)) > 1.0
        ):
            raise PipelineError("Invalid generated waveform")
        self._sf.write(destination, audio, SAMPLE_RATE, subtype="PCM_16")
        return SynthesisResult(phonemes, mode)
