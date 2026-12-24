#!/usr/bin/env python3
"""Fetch and verify the pinned Real-ESRGAN x4 TFLite photo model."""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
from urllib.request import Request, urlopen

MODEL_URL = (
    "https://huggingface.co/qualcomm/Real-ESRGAN-General-x4v3/resolve/"
    "cd6c94a652f125e9693a38d656b4d0e1176a4103/"
    "Real-ESRGAN-General-x4v3.tflite"
)
MODEL_REVISION = "cd6c94a652f125e9693a38d656b4d0e1176a4103"
MODEL_NAME = "Real-ESRGAN-General-x4v3.tflite"
MODEL_SHA256 = "8a284b295049651c67ffdf35d4f365c1d702c13286836de2a33de76d5324146d"
MAX_MODEL_BYTES = 8 * 1024 * 1024


def validate_model_bytes(
    payload: bytes,
    expected_sha256: str = MODEL_SHA256,
    max_bytes: int = MAX_MODEL_BYTES,
) -> str:
    if not payload or len(payload) > max_bytes:
        raise ValueError("Photo restoration model is empty or exceeds its size policy.")
    digest = hashlib.sha256(payload).hexdigest()
    if digest.lower() != expected_sha256.lower():
        raise ValueError("Photo restoration model SHA-256 does not match the pinned upstream asset.")
    return digest


def fetch_model() -> bytes:
    request = Request(MODEL_URL, headers={"User-Agent": "DEADSHOT-AI-Asset-Bundler/1.0"})
    with urlopen(request, timeout=90) as response:
        status = getattr(response, "status", 200)
        if status != 200:
            raise RuntimeError(f"Photo restoration model download returned HTTP {status}.")
        content_length = response.headers.get("Content-Length")
        if content_length is not None and int(content_length) > MAX_MODEL_BYTES:
            raise RuntimeError("Photo restoration model Content-Length exceeds its limit.")
        payload = response.read(MAX_MODEL_BYTES + 1)
    validate_model_bytes(payload)
    return payload


def bundle(
    app_module: Path,
    payload: bytes,
    expected_sha256: str = MODEL_SHA256,
) -> Path:
    digest = validate_model_bytes(payload, expected_sha256=expected_sha256)
    destination_dir = app_module / "src" / "main" / "assets" / "photo-restoration"
    destination_dir.mkdir(parents=True, exist_ok=True)
    destination = destination_dir / MODEL_NAME
    temporary = destination.with_suffix(destination.suffix + ".part")
    try:
        temporary.write_bytes(payload)
        written = temporary.read_bytes()
        if hashlib.sha256(written).hexdigest() != digest:
            raise RuntimeError("Temporary photo restoration model failed its post-write digest check.")
        temporary.replace(destination)
        manifest = {
            "name": MODEL_NAME,
            "source": MODEL_URL,
            "revision": MODEL_REVISION,
            "size_bytes": len(payload),
            "sha256": digest,
            "license": "BSD-3-Clause",
            "runtime": "Google Play services LiteRT CompiledModel / CPU / on-demand",
            "operation": "4x neural super-resolution",
        }
        manifest_path = destination_dir / "model-manifest.json"
        manifest_tmp = manifest_path.with_suffix(".json.part")
        manifest_tmp.write_text(
            json.dumps(manifest, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
        manifest_tmp.replace(manifest_path)
        return destination
    finally:
        temporary.unlink(missing_ok=True)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--app-module", required=True, type=Path)
    args = parser.parse_args()
    app_module = args.app_module.resolve()
    if not (app_module / "build.gradle.kts").is_file():
        raise SystemExit(f"Android app module not found: {app_module}")
    output = bundle(app_module, fetch_model())
    print(f"Verified neural photo model: {output} ({output.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
