#!/usr/bin/env python3
"""Create a pinned, lightweight manifest for the Qwen 3 1.7B text Master Brain.

The GGUF weights are downloaded on demand by the Android app and verified against
the fixed revision and SHA-256. No vision projector or second LLM is bundled.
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
        "models": [
            {
                "id": "qwen3_1_7b",
                "name": "Qwen 3 1.7B Q4_K_M",
                "role": "master_brain",
                "license": "Apache-2.0",
                "model_asset": QWEN_FILE,
                "download_url": f"https://huggingface.co/{QWEN_REPO}/resolve/{QWEN_REV}/{QWEN_FILE}",
                "source_repo": QWEN_REPO,
                "source_revision": QWEN_REV,
                "sha256": QWEN_SHA256,
                "app_context_profile": 2048,
                "runtime_status": "OWNER_DOWNLOAD_REQUIRED_DEVICE_BENCHMARK_REQUIRED",
                "language_note": "Qwen 3 1.7B is the sole local text Master Brain. Its mobile context profile is deliberately bounded.",
            }
        ],
        "files": [],
        "notice": "Qwen 3 1.7B is the single local Master Brain. GGUF weights are owner-downloaded on demand and SHA-256 verified. No vision projector or additional LLM is bundled. Wake Word, Whisper Tiny, Silero VAD and TTS assets are handled by their separate verified asset packers.",
    }
    (asset_root / "asset-manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    print("Created the pinned Qwen 3 1.7B manifest; GGUF weights are not embedded in the APK.")


if __name__ == "__main__":
    main()
