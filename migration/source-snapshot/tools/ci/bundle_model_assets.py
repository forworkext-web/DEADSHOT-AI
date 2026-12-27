#!/usr/bin/env python3
"""Create metadata for the approved Qwen 3 1.7B text Master Brain.

The GGUF is downloaded/imported on demand by the owner. No vision projector or
model weights are bundled in the APK; optional visual understanding is handled
by the consent-gated Gemini Vision Adapter and then handed to local Qwen as text.
"""
from __future__ import annotations
import argparse
import json
import shutil
from pathlib import Path

QWEN_REPO = "ggml-org/Qwen3-1.7B-GGUF"
QWEN_REV = "daeb8e2d528a760970442092f6bf1e55c3b659eb"
QWEN_FILE = "Qwen3-1.7B-Q4_K_M.gguf"
QWEN_SHA256 = "d2387ca2dbfee2ffabce7120d3770dadca0b293052bc2f0e138fdc940d9bc7b5"

def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--app-module", required=True, type=Path)
    args = parser.parse_args()
    app_module = args.app_module.resolve()
    if not (app_module / "build.gradle.kts").is_file():
        raise SystemExit(f"Android app module not found: {app_module}")
    asset_root = app_module / "src" / "main" / "assets" / "models"
    if asset_root.exists():
        shutil.rmtree(asset_root)
    asset_root.mkdir(parents=True, exist_ok=True)
    manifest = {
        "schema_version": 4,
        "assets_are_bundled": False,
        "total_size_bytes": 0,
        "models": [{
            "id": "qwen3_1_7b",
            "name": "Qwen 3 1.7B Q4_K_M",
            "role": "master_brain_text_only",
            "license": "Apache-2.0",
            "model_asset": QWEN_FILE,
            "download_url": f"https://huggingface.co/{QWEN_REPO}/resolve/{QWEN_REV}/{QWEN_FILE}",
            "source_repo": QWEN_REPO,
            "source_revision": QWEN_REV,
            "sha256": QWEN_SHA256,
            "runtime_status": "OWNER_DOWNLOAD_REQUIRED_DEVICE_BENCHMARK_REQUIRED",
            "modalities": ["text"],
            "language_note": "Approved local Master Brain. Image/video understanding is delegated to an explicitly approved visual adapter that returns text observations."
        }],
        "files": [],
        "vision_adapter": {
            "id": "gemini_vision_bridge",
            "provider": "optional_gemini_interactions_api",
            "enabled_only_after_owner_consent": True,
            "sends_sampled_jpeg_frames": True,
            "returns_text_to_local_master_brain": True,
            "stores_interactions": False
        },
        "notice": "Qwen 3 1.7B is the text-only local Master Brain. No GGUF weights or vision projector are bundled. Wake Word, Whisper Tiny, Silero VAD and approved TTS assets are bundled separately."
    }
    (asset_root / "asset-manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("Created Qwen 3 1.7B text-only Master Brain metadata; no GGUF or vision projector embedded.")

if __name__ == "__main__":
    main()
