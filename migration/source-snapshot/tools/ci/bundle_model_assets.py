#!/usr/bin/env python3
"""Create lean metadata for the owner-downloaded FunctionGemma local Master Brain."""
from __future__ import annotations

import argparse
import json
import shutil
from pathlib import Path

MODEL_ID = "functiongemma270m"
MODEL_NAME = "FunctionGemma 270M Instruct Q8_0"
MODEL_FILE = "functiongemma-270m-it-q8_0.gguf"
MODEL_REPOSITORY = "ggml-org/functiongemma-270m-it-GGUF"
MODEL_REVISION = "431053ca8d1ee5a7150e27ddae4aea27b4a6c797"
MODEL_SHA256 = "83940d4dd9676710856f43523bed096164a595a96f6b34771610a03937de5270"
MODEL_SIZE_BYTES = 291_557_792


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
        "schema_version": 1,
        "assets_are_bundled": False,
        "total_size_bytes": 0,
        "models": [{
            "id": MODEL_ID,
            "name": MODEL_NAME,
            "role": "sole_local_master_brain_function_router",
            "format": "GGUF",
            "file": MODEL_FILE,
            "source_repo": MODEL_REPOSITORY,
            "source_revision": MODEL_REVISION,
            "download_url": f"https://huggingface.co/{MODEL_REPOSITORY}/resolve/{MODEL_REVISION}/{MODEL_FILE}",
            "sha256": MODEL_SHA256,
            "size_bytes": MODEL_SIZE_BYTES,
            "runtime_status": "OWNER_ACTION_DOWNLOAD_AND_SHA256_VERIFY_BEFORE_LOAD",
            "limitations": [
                "Function-calling and compact routing model; not a general-purpose conversational LLM.",
                "DEADSHOT conversation orchestration and execution policy are implemented by the host application.",
                "Text-only; screen image understanding requires a separate image-capable provider and explicit routing."
            ]
        }],
        "files": [],
        "notice": "FunctionGemma 270M is the only local Master Brain. Its GGUF weights are not embedded in the APK and are downloaded on demand, size-checked and SHA-256 verified before load. No Qwen model or vision projector is used."
    }
    (asset_root / "asset-manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print("Created lean FunctionGemma Master Brain metadata; no GGUF weights were embedded in the APK.")


if __name__ == "__main__":
    main()
