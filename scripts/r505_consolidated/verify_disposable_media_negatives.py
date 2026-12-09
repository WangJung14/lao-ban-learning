"""Safety-checked disposable negative verifier for media integrity and NTFS junctions.

Invokes the actual acceptance media verifier (`scripts/acceptance/batch_runner.py` ->
`verify_object` and `plain_path`) strictly inside a newly created, owned disposable
temporary directory with guaranteed `try/finally` cleanup. Never writes to or mutates
any source media directory or pre-existing path.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parents[2]
ACCEPTANCE_DIR = REPO_ROOT / "scripts" / "acceptance"
if str(ACCEPTANCE_DIR) not in sys.path:
    sys.path.insert(0, str(ACCEPTANCE_DIR))

from batch_runner import plain_path, verify_object  # noqa: E402

SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
KIND_EXT = {"audio": "mp3", "strokes": "json"}


def _load_sample_from_source(source_root: Path) -> tuple[str, str, bytes]:
    """Read one valid media file read-only from source_root without mutating it."""
    verified_root = plain_path(source_root)
    if not verified_root.is_dir():
        raise ValueError(f"source media root is not a directory: {verified_root}")
    for kind, ext in (("strokes", "json"), ("audio", "mp3")):
        kind_dir = verified_root / kind
        if not kind_dir.is_dir():
            continue
        for candidate in sorted(kind_dir.rglob(f"*.{ext}")):
            digest = candidate.stem
            if (
                candidate.is_file()
                and SHA256_RE.fullmatch(digest)
                and candidate.parent.name == digest[:2]
            ):
                raw = candidate.read_bytes()
                if len(raw) > 0 and hashlib.sha256(raw).hexdigest() == digest:
                    return kind, digest, raw
    raise ValueError(f"no valid hash-addressed media object found in {verified_root}")


def _create_link_dir(link_path: Path, target_dir: Path) -> str:
    """Create a disposable directory junction (Windows) or symlink (POSIX)."""
    if link_path.exists() or link_path.is_symlink():
        raise FileExistsError(f"disposable link path already exists: {link_path}")
    if os.name == "nt":
        proc = subprocess.run(
            ["cmd", "/c", "mklink", "/J", str(link_path), str(target_dir)],
            capture_output=True,
            text=True,
            check=False,
        )
        if proc.returncode != 0:
            raise RuntimeError(
                f"failed to create disposable NTFS junction: {proc.stderr.strip()}"
            )
        return "WINDOWS_NTFS_JUNCTION"
    link_path.symlink_to(target_dir, target_is_directory=True)
    return "POSIX_SYMLINK"


def _remove_link_dir(link_path: Path) -> None:
    if not (link_path.exists() or link_path.is_symlink()):
        return
    if os.name == "nt":
        subprocess.run(
            ["cmd", "/c", "rmdir", str(link_path)],
            capture_output=True,
            text=True,
            check=False,
        )
    else:
        link_path.unlink(missing_ok=True)


def run_disposable_media_negatives(
    source_media_root: Path | None = None,
) -> dict[str, Any]:
    """Run baseline + 1-byte tamper + missing file + junction/symlink rejection."""
    if source_media_root is not None:
        kind, digest, raw = _load_sample_from_source(source_media_root)
        sample_origin = "SOURCE_MEDIA_COPY_READ_ONLY"
    else:
        kind = "strokes"
        raw = b'{"syntheticFixture":true,"strokes":["M 0 0 L 10 10"]}'
        digest = hashlib.sha256(raw).hexdigest()
        sample_origin = "SYNTHETIC_FIXTURE"

    ext = KIND_EXT[kind]
    size = len(raw)
    checks: dict[str, dict[str, Any]] = {}
    tmp_dir = Path(tempfile.mkdtemp(prefix="laoban-s05-media-neg-"))
    junction_path: Path | None = None

    try:
        storage_root = tmp_dir / "storage"
        obj_dir = storage_root / kind / digest[:2]
        obj_dir.mkdir(parents=True, exist_ok=False)
        obj_path = obj_dir / f"{digest}.{ext}"
        obj_path.write_bytes(raw)

        # 1) Baseline: valid disposable copy MUST pass the actual verifier.
        verified_len = verify_object(storage_root, kind, digest, size)
        if verified_len != size:
            raise AssertionError(
                f"baseline verify_object returned {verified_len}, expected {size}"
            )
        checks["validCopyAccepted"] = {
            "passed": True,
            "verifiedBytes": verified_len,
            "verifier": "scripts/acceptance/batch_runner.py:verify_object",
        }

        # 2) 1-byte tamper (same length) MUST be rejected with MEDIA_HASH.
        tampered = bytearray(raw)
        tampered[0] ^= 0xFF
        obj_path.write_bytes(bytes(tampered))
        tamper_error: str | None = None
        try:
            verify_object(storage_root, kind, digest, size)
        except ValueError as exc:
            tamper_error = str(exc)
        checks["oneByteTamperRejected"] = {
            "passed": tamper_error == "MEDIA_HASH",
            "expectedError": "MEDIA_HASH",
            "actualError": tamper_error,
            "verifier": "scripts/acceptance/batch_runner.py:verify_object",
        }

        # 3) Missing file MUST be rejected (FileNotFoundError or MEDIA_REGULAR_FILE).
        obj_path.unlink()
        missing_error_type: str | None = None
        missing_error_msg: str | None = None
        try:
            verify_object(storage_root, kind, digest, size)
        except FileNotFoundError as exc:
            missing_error_type = type(exc).__name__
            missing_error_msg = "FILE_NOT_FOUND"
        except ValueError as exc:
            missing_error_type = type(exc).__name__
            missing_error_msg = str(exc)
        checks["missingFileRejected"] = {
            "passed": missing_error_type is not None,
            "errorType": missing_error_type,
            "actualError": missing_error_msg,
            "verifier": "scripts/acceptance/batch_runner.py:verify_object",
        }

        # 4) NTFS junction (Windows) or symlink (POSIX) pointing to outside dir with
        #    a valid-hash target MUST be rejected by the actual verifier.
        obj_dir.rmdir()
        outside_dir = tmp_dir / "outside-target"
        outside_dir.mkdir(parents=False, exist_ok=False)
        (outside_dir / f"{digest}.{ext}").write_bytes(raw)
        junction_path = storage_root / kind / digest[:2]
        mechanism = _create_link_dir(junction_path, outside_dir)

        verifier_error: str | None = None
        try:
            verify_object(storage_root, kind, digest, size)
        except ValueError as exc:
            verifier_error = str(exc)

        plain_path_error: str | None = None
        try:
            plain_path(junction_path)
        except ValueError as exc:
            plain_path_error = str(exc)

        expected_codes = (
            ("REPARSE_POINT", "SYMLINK")
            if mechanism == "WINDOWS_NTFS_JUNCTION"
            else ("SYMLINK",)
        )
        checks["reparseOrLinkRejectedByVerifier"] = {
            "passed": (
                verifier_error in expected_codes and plain_path_error in expected_codes
            ),
            "mechanism": mechanism,
            "windowsNtfsJunctionVerified": mechanism == "WINDOWS_NTFS_JUNCTION",
            "verifyObjectError": verifier_error,
            "plainPathError": plain_path_error,
            "verifier": "scripts/acceptance/batch_runner.py:verify_object+plain_path",
        }
    finally:
        if junction_path is not None:
            _remove_link_dir(junction_path)
        shutil.rmtree(tmp_dir, ignore_errors=False)

    all_passed = all(item["passed"] for item in checks.values())
    return {
        "schemaVersion": 1,
        "platform": sys.platform,
        "sampleOrigin": sample_origin,
        "kind": kind,
        "sampleBytes": size,
        "allPassed": all_passed,
        "disposableWorkspaceRemoved": not tmp_dir.exists(),
        "checks": checks,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--source-media-root", type=Path)
    mode.add_argument("--synthetic-only", action="store_true")
    parser.add_argument("--output", type=Path, default=None)
    args = parser.parse_args()

    result = run_disposable_media_negatives(
        source_media_root=None if args.synthetic_only else args.source_media_root
    )
    if args.output is not None:
        if args.output.suffix.lower() != ".json":
            raise ValueError("output path must end with .json")
        plain_path(args.output.parent)
        with args.output.open("x", encoding="utf-8") as handle:
            json.dump(result, handle, indent=2)
            handle.write("\n")

    print(json.dumps(result))
    return 0 if result["allPassed"] and result["disposableWorkspaceRemoved"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
