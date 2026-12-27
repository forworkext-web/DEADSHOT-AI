#!/usr/bin/env python3
"""Retired: Qwen 3 1.7B is text-only; no projector is bundled or downloaded."""
from __future__ import annotations
import argparse
from pathlib import Path

def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--app-module", required=True, type=Path)
    parser.parse_args()
    raise SystemExit(
        "Qwen vision-projector bundling is retired. Keep Qwen 3 1.7B text-only; "
        "use the owner-consented Gemini Vision Adapter for sampled image/video frames."
    )

if __name__ == "__main__":
    main()
