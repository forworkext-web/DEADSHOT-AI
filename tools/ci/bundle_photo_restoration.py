#!/usr/bin/env python3
"""Fetch and verify the pinned Apache-2.0 EDSR x4 LiteRT model."""
from __future__ import annotations
import argparse, hashlib, json
from pathlib import Path
from urllib.request import Request, urlopen

MODEL_REVISION = "553600dfb6945c8ca2ef108eaf3b802788c64ee4"
MODEL_URL = f"https://huggingface.co/litert-community/EDSR-x4-LiteRT/resolve/{MODEL_REVISION}/edsr.tflite"
MODEL_NAME = "edsr-x4.tflite"
MODEL_SHA256 = "77fdb8655436844e94187ce6675f5c8c73ed5bf3080327d8ebe96e15da829bde"
MAX_MODEL_BYTES = 9 * 1024 * 1024

def validate_model_bytes(payload: bytes, expected_sha256: str = MODEL_SHA256,
                         max_bytes: int = MAX_MODEL_BYTES) -> str:
    if not payload or len(payload) > max_bytes:
        raise ValueError("EDSR photo restoration model is empty or exceeds its size policy.")
    digest = hashlib.sha256(payload).hexdigest()
    if digest.lower() != expected_sha256.lower():
        raise ValueError("EDSR model SHA-256 does not match the pinned upstream asset.")
    return digest

def fetch_model() -> bytes:
    request = Request(MODEL_URL, headers={"User-Agent": "DEADSHOT-AI-Asset-Bundler/1.0"})
    with urlopen(request, timeout=90) as response:
        status = getattr(response, "status", 200)
        if status != 200:
            raise RuntimeError(f"EDSR model download returned HTTP {status}.")
        length = response.headers.get("Content-Length")
        if length is not None and int(length) > MAX_MODEL_BYTES:
            raise RuntimeError("EDSR model Content-Length exceeds its size limit.")
        payload = response.read(MAX_MODEL_BYTES + 1)
    validate_model_bytes(payload)
    return payload

def bundle(app_module: Path, payload: bytes, expected_sha256: str = MODEL_SHA256) -> Path:
    digest = validate_model_bytes(payload, expected_sha256=expected_sha256)
    destination_dir = app_module / "src" / "main" / "assets" / "photo-restoration"
    destination_dir.mkdir(parents=True, exist_ok=True)
    destination = destination_dir / MODEL_NAME
    temporary = destination.with_suffix(destination.suffix + ".part")
    try:
        temporary.write_bytes(payload)
        if hashlib.sha256(temporary.read_bytes()).hexdigest() != digest:
            raise RuntimeError("Temporary EDSR model failed its post-write digest check.")
        temporary.replace(destination)
        manifest = {
            "name": MODEL_NAME, "source": MODEL_URL, "revision": MODEL_REVISION,
            "size_bytes": len(payload), "sha256": digest, "license": "Apache-2.0",
            "base_model": "eugenesiow/edsr-base",
            "runtime": "Google Play services LiteRT CompiledModel / CPU / on-demand",
            "operation": "4x neural super-resolution",
            "input": "[1,3,128,128] NCHW float32 RGB in 0..1",
            "output": "[1,3,512,512] NCHW float32 RGB in 0..1"
        }
        manifest_path = destination_dir / "model-manifest.json"
        manifest_tmp = manifest_path.with_suffix(".json.part")
        manifest_tmp.write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n", encoding="utf-8")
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
    print(f"Verified Apache-2.0 EDSR model: {output} ({output.stat().st_size} bytes)")

if __name__ == "__main__":
    main()
