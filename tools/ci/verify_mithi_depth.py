#!/usr/bin/env python3
"""Validate Mithi Tiny's quantized depth/prosody tensor bundle before APK build."""

from __future__ import annotations

import argparse
import gzip
import json
import math
import sys
from pathlib import Path


def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(1)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--assets", required=True, help="TTS assets root containing mithi-tiny/")
    args = parser.parse_args()
    root = Path(args.assets) / "mithi-tiny" / "onnx"
    descriptor_path = root / "depth.json"
    compressed_path = root / "depth.bin.gzasset"
    if not descriptor_path.is_file() or not compressed_path.is_file():
        fail("Mithi depth.json or depth.bin.gzasset is missing.")

    try:
        descriptors = json.loads(descriptor_path.read_text(encoding="utf-8"))["tensors"]
        compressed = compressed_path.read_bytes()
        if not compressed.startswith(b"\x1f\x8b"):
            fail("Mithi depth.bin.gzasset is not gzip data.")
        payload = gzip.decompress(compressed)
    except (OSError, ValueError, KeyError, json.JSONDecodeError, gzip.BadGzipFile) as exc:
        fail(f"Could not parse Mithi depth bundle: {exc}")

    if not payload or len(payload) > 64 * 1024 * 1024:
        fail("Mithi depth.bin expanded size is outside the supported bound.")
    if not isinstance(descriptors, list) or not descriptors or len(descriptors) > 10_000:
        fail("Mithi depth tensor descriptor count is invalid.")

    ranges: list[tuple[int, int, str]] = []
    grouped: dict[str, dict[str, dict]] = {}
    for item in descriptors:
        name = item.get("name")
        part = item.get("part")
        shape = item.get("shape")
        offset = item.get("offset")
        if not isinstance(name, str) or not name:
            fail("Mithi depth tensor name is missing.")
        if part not in {"q", "f", "s"}:
            fail(f"Mithi depth tensor {name} has unsupported part {part!r}.")
        if not isinstance(shape, list) or len(shape) not in (1, 2):
            fail(f"Mithi depth tensor {name}/{part} has an unsupported rank.")
        if part == "s" and len(shape) != 1:
            fail(f"Mithi depth scale tensor {name} must be rank one.")
        if part == "q" and len(shape) != 2:
            fail(f"Mithi quantized depth matrix {name} must be rank two.")
        if any(not isinstance(d, int) or d <= 0 or d > 1_000_000 for d in shape):
            fail(f"Mithi depth tensor {name}/{part} has an invalid dimension.")
        if not isinstance(offset, int) or offset < 0:
            fail(f"Mithi depth tensor {name}/{part} has an invalid offset.")
        elements = math.prod(shape)
        byte_count = elements if part == "q" else elements * 4
        end = offset + byte_count
        if end > len(payload):
            fail(f"Mithi depth tensor {name}/{part} exceeds depth.bin.")
        ranges.append((offset, end, f"{name}/{part}"))
        bucket = grouped.setdefault(name, {})
        if part in bucket:
            fail(f"Mithi depth tensor {name} repeats part {part}.")
        bucket[part] = item

    ranges.sort(key=lambda entry: entry[0])
    for previous, current in zip(ranges, ranges[1:]):
        if previous[1] > current[0]:
            fail(f"Mithi depth tensor ranges overlap: {previous[2]} and {current[2]}.")

    for name, parts in grouped.items():
        if ("q" in parts) == ("f" in parts):
            fail(f"Mithi depth tensor {name} must contain exactly one q or f weight part.")
        if "q" in parts and "s" not in parts:
            fail(f"Quantized Mithi depth tensor {name} is missing its scale part.")
        if "s" in parts and "q" not in parts:
            fail(f"Mithi depth scale tensor {name} has no quantized weight part.")
        if "q" in parts and parts["q"]["shape"][0] != parts["s"]["shape"][0]:
            fail(f"Mithi depth tensor {name} scale row count does not match its weight matrix.")

    expected = {f"{part}_{head}" for head in range(13) for part in ("w1", "b1", "w2", "b2", "emb")}
    missing = sorted(expected - grouped.keys())
    if missing:
        fail("Mithi depth bundle is missing matrix groups: " + ", ".join(missing))

    print(
        f"Verified {len(grouped)} Mithi depth matrices, {len(descriptors)} tensor parts, "
        f"{len(payload)} payload bytes, bounded non-overlapping offsets and all 13 prosody heads."
    )


if __name__ == "__main__":
    main()
