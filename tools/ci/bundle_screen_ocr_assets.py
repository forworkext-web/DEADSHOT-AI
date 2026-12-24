#!/usr/bin/env python3
"""Bundle pinned Bengali/English Tesseract fast models for local one-shot OCR."""
from __future__ import annotations
import argparse
import hashlib
import json
import shutil
import sys
import urllib.error
import urllib.request
from pathlib import Path

REPOSITORY = "pisar/tessdata_fast"
REVISION = "b0bfda0b9456a8a6862ba4915d04d9d3536b94e1"
MODELS = {
    "ben": {"sha256": "31163084c279aaebd376216f0c3d5c17ad4b5fee8db49dae79c20000b5de5964", "max_bytes": 1_500_000},
    "eng": {"sha256": "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2", "max_bytes": 6_000_000},
}
TOTAL_LIMIT = 8 * 1024 * 1024
BUFFER_SIZE = 128 * 1024


def download_model(language: str, destination: Path) -> dict:
    config = MODELS[language]
    url = f"https://huggingface.co/{REPOSITORY}/resolve/{REVISION}/{language}.traineddata"
    request = urllib.request.Request(url, headers={"User-Agent": "DEADSHOT-AI-Screen-OCR-Bundler/1.0", "Accept-Encoding": "identity"})
    temporary = destination.with_suffix(destination.suffix + ".part")
    digest = hashlib.sha256()
    copied = 0
    try:
        destination.parent.mkdir(parents=True, exist_ok=True)
        with urllib.request.urlopen(request, timeout=90) as response:
            length = response.headers.get("Content-Length")
            if length is not None and int(length) > config["max_bytes"]:
                raise ValueError(f"{language} model Content-Length exceeds its limit.")
            with temporary.open("wb") as output:
                while True:
                    block = response.read(BUFFER_SIZE)
                    if not block:
                        break
                    copied += len(block)
                    if copied > config["max_bytes"] or copied > TOTAL_LIMIT:
                        raise ValueError(f"{language} model exceeded its byte limit.")
                    output.write(block)
                    digest.update(block)
                output.flush()
        actual = digest.hexdigest()
        if copied == 0 or actual != config["sha256"]:
            raise ValueError(f"{language} SHA-256 mismatch: expected {config['sha256']}, received {actual}")
        temporary.replace(destination)
    except (OSError, urllib.error.URLError, ValueError) as error:
        temporary.unlink(missing_ok=True)
        raise RuntimeError(f"Could not fetch verified {language} OCR model: {error}") from error
    return {
        "language": language, "path": f"{language}.traineddata",
        "size_bytes": copied, "sha256": digest.hexdigest(),
        "source_repository": REPOSITORY, "source_revision": REVISION,
        "license": "Apache-2.0",
    }


def bundle(app_module: Path) -> Path:
    app_module = app_module.resolve()
    if not (app_module / "build.gradle.kts").is_file():
        raise ValueError(f"Android app module not found: {app_module}")
    parent = app_module / "src/main/assets/screen-ocr"
    if parent.exists():
        shutil.rmtree(parent)
    tessdata = parent / "tessdata"
    tessdata.mkdir(parents=True, exist_ok=True)
    records = [download_model(language, tessdata / f"{language}.traineddata") for language in MODELS]
    total = sum(record["size_bytes"] for record in records)
    if total > TOTAL_LIMIT:
        raise ValueError("OCR model bundle exceeds total size limit.")
    manifest = {
        "schema_version": 1,
        "engine": "Tesseract4Android 4.9.0 / Tesseract 5",
        "languages": ["ben", "eng"],
        "models": records,
        "total_size_bytes": total,
        "runtime_mode": "ON_DEMAND_LOCAL_OCR_ONLY",
        "source_notice": "SHA-256-pinned Apache-2.0 tessdata_fast model files; preserve attribution.",
    }
    (parent / "model-manifest.json").write_text(json.dumps(manifest, indent=2) + "\\n", encoding="utf-8")
    return parent


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--app-module", required=True, type=Path)
    args = parser.parse_args()
    try:
        output = bundle(args.app_module)
    except (OSError, RuntimeError, ValueError) as error:
        print(f"::error::{error}", file=sys.stderr)
        raise SystemExit(1) from error
    print(f"Bundled verified Bengali/English local OCR assets into {output}")


if __name__ == "__main__":
    main()
