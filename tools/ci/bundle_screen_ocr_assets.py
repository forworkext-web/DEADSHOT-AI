#!/usr/bin/env python3
"""Fetch pinned Bengali/English Tesseract fast models for explicit local screen OCR."""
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
    "ben": {
        "sha256": "31163084c279aaebd376216f0c3d5c17ad4b5fee8db49dae79c20000b5de5964",
        "max_bytes": 1_500_000,
    },
    "eng": {
        "sha256": "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
        "max_bytes": 6_000_000,
    },
}
TOTAL_LIMIT = 8 * 1024 * 1024
BUFFER_SIZE = 128 * 1024
USER_AGENT = "DEADSHOT-AI-Screen-OCR-Bundler/1.0"


def digest_file(path: Path) -> str:
    sha = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(BUFFER_SIZE), b""):
            sha.update(chunk)
    return sha.hexdigest()


def download_model(language: str, output: Path) -> dict:
    config = MODELS[language]
    url = f"https://huggingface.co/{REPOSITORY}/resolve/{REVISION}/{language}.traineddata"
    request = urllib.request.Request(
        url, headers={"User-Agent": USER_AGENT, "Accept-Encoding": "identity"}
    )
    temporary = output.with_suffix(output.suffix + ".part")
    sha = hashlib.sha256()
    size = 0
    try:
        with urllib.request.urlopen(request, timeout=90) as response:
            length = response.headers.get("Content-Length")
            if length is not None and int(length) > config["max_bytes"]:
                raise ValueError(f"{language} model Content-Length exceeds limit.")
            output.parent.mkdir(parents=True, exist_ok=True)
            with temporary.open("wb") as target:
                while True:
                    chunk = response.read(BUFFER_SIZE)
                    if not chunk:
                        break
                    size += len(chunk)
                    if size > config["max_bytes"] or size > TOTAL_LIMIT:
                        raise ValueError(f"{language} model exceeded its byte limit.")
                    target.write(chunk)
                    sha.update(chunk)
                target.flush()
        actual = sha.hexdigest()
        if actual != config["sha256"]:
            raise ValueError(
                f"{language} model SHA-256 mismatch: expected {config['sha256']}, received {actual}"
            )
        temporary.replace(output)
    except (OSError, urllib.error.URLError, ValueError) as error:
        temporary.unlink(missing_ok=True)
        raise RuntimeError(f"Could not fetch verified {language} Tesseract model: {error}") from error
    return {
        "language": language,
        "path": f"{language}.traineddata",
        "size_bytes": size,
        "sha256": sha.hexdigest(),
        "source_repository": REPOSITORY,
        "source_revision": REVISION,
        "license": "Apache-2.0",
    }


def bundle(app_module: Path) -> Path:
    app_module = app_module.resolve()
    if not (app_module / "build.gradle.kts").is_file():
        raise ValueError(f"Android app module not found: {app_module}")

    assets = app_module / "src" / "main" / "assets" / "screen-ocr" / "tessdata"
    if assets.parent.exists():
        shutil.rmtree(assets.parent)
    assets.mkdir(parents=True, exist_ok=True)

    entries = [download_model(language, assets / f"{language}.traineddata") for language in MODELS]
    total = sum(entry["size_bytes"] for entry in entries)
    if total > TOTAL_LIMIT:
        raise ValueError(f"Screen OCR model bundle exceeds {TOTAL_LIMIT} bytes.")

    manifest = {
        "schema_version": 1,
        "languages": ["ben", "eng"],
        "engine": "Tesseract4Android 4.9.0 / Tesseract 5.5.1",
        "models": entries,
        "total_size_bytes": total,
        "source_notice": (
            "The traineddata files are mirrored from tesseract-ocr/tessdata_fast; "
            "their SHA-256 digests are checked before packaging. Preserve Apache-2.0 attribution."
        ),
        "runtime_mode": "ON_DEMAND_LOCAL_OCR_ONLY",
    }
    (assets.parent / "model-manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    return assets.parent


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--app-module", required=True, type=Path)
    args = parser.parse_args()
    try:
        target = bundle(args.app_module)
    except (OSError, RuntimeError, ValueError) as error:
        print(f"::error::{error}", file=sys.stderr)
        raise SystemExit(1) from error
    print(f"Bundled pinned Bengali/English screen OCR models into {target}")


if __name__ == "__main__":
    main()
