#!/usr/bin/env python3
"""Validate the pinned Misaki English POS tagger weights and metadata."""

from __future__ import annotations

import argparse
import gzip
import json
import math
import struct
import sys
from pathlib import Path


def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(1)


def read_gzip(path: Path) -> bytes:
    if not path.is_file():
        fail(f"Missing Misaki POS asset: {path}")
    compressed = path.read_bytes()
    if not compressed.startswith(b"\x1f\x8b"):
        fail(f"Misaki POS asset is not gzip data: {path.name}")
    try:
        return gzip.decompress(compressed)
    except (OSError, EOFError) as exc:
        fail(f"Could not decompress {path.name}: {exc}")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--assets", required=True, help="TTS assets root containing mithi-tiny/")
    args = parser.parse_args()
    root = Path(args.assets) / "mithi-tiny" / "english-g2p" / "pos"
    binary = read_gzip(root / "en_pos_tagger.bin.gzasset")
    metadata_bytes = read_gzip(root / "en_pos_meta.json.gzasset")
    if not binary or len(binary) > 16 * 1024 * 1024 or len(binary) % 4:
        fail("Misaki POS binary size is outside the supported bounds.")
    try:
        meta = json.loads(metadata_bytes.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        fail(f"Misaki POS metadata JSON is invalid: {exc}")

    if meta.get("attrs") != ["NORM", "PREFIX", "SUFFIX", "SHAPE", "SPACY", "IS_SPACE"]:
        fail("Misaki POS attribute order does not match the Android runtime.")
    if meta.get("rows") != [5000, 1000, 2500, 2500, 50, 50]:
        fail("Misaki POS embedding table dimensions do not match the pinned model.")
    if meta.get("seeds") != [8, 9, 10, 11, 12, 13] or meta.get("width") != 96:
        fail("Misaki POS hash or embedding width contract is incompatible.")
    if len(meta.get("labels", [])) != 50:
        fail("Misaki POS label count is invalid.")

    descriptors = meta.get("tensors")
    if not isinstance(descriptors, list) or len(descriptors) != 28:
        fail("Misaki POS tensor descriptor count is invalid.")
    expected_shapes = {
        "embed0": [5000, 96], "embed1": [1000, 96],
        "embed2": [2500, 96], "embed3": [2500, 96],
        "embed4": [50, 96], "embed5": [50, 96],
        "embedMaxoutW": [96, 3, 576], "embedMaxoutB": [96, 3],
        "embedLnG": [96], "embedLnB": [96],
        **{f"cnn{i}W": [96, 3, 288] for i in range(4)},
        **{f"cnn{i}B": [96, 3] for i in range(4)},
        **{f"cnn{i}G": [96] for i in range(4)},
        **{f"cnn{i}b": [96] for i in range(4)},
        "tagW": [50, 96], "tagB": [50],
    }
    ranges: list[tuple[int, int, str]] = []
    names: set[str] = set()
    for tensor in descriptors:
        name = tensor.get("name")
        shape = tensor.get("shape")
        offset = tensor.get("offset")
        if not isinstance(name, str) or name in names:
            fail("Misaki POS tensor name is missing or duplicated.")
        names.add(name)
        if expected_shapes.get(name) != shape:
            fail(f"Misaki POS tensor {name} shape does not match the pinned inference contract.")
        if not isinstance(shape, list) or not shape or len(shape) > 4:
            fail(f"Misaki POS tensor {name} has an unsupported rank.")
        if any(not isinstance(d, int) or d <= 0 or d > 10_000 for d in shape):
            fail(f"Misaki POS tensor {name} has an invalid dimension.")
        if not isinstance(offset, int) or offset < 0 or offset % 4:
            fail(f"Misaki POS tensor {name} has an invalid byte offset.")
        count = math.prod(shape)
        end = offset + count * 4
        if end > len(binary):
            fail(f"Misaki POS tensor {name} exceeds the model binary.")
        ranges.append((offset, end, name))

    ranges.sort()
    for previous, current in zip(ranges, ranges[1:]):
        if previous[1] > current[0]:
            fail(f"Misaki POS tensor ranges overlap: {previous[2]} and {current[2]}.")

    expected = {
        *(f"embed{i}" for i in range(6)),
        "embedMaxoutW", "embedMaxoutB", "embedLnG", "embedLnB",
        *(f"cnn{i}{suffix}" for i in range(4) for suffix in ("W", "B", "G", "b")),
        "tagW", "tagB",
    }
    missing = sorted(expected - names)
    if missing:
        fail("Misaki POS binary is missing tensors: " + ", ".join(missing))

    float_count = len(binary) // 4
    for (value,) in struct.iter_unpack("<f", binary):
        if not math.isfinite(value):
            fail("Misaki POS binary contains a non-finite weight.")
    print(
        f"Verified pinned Misaki POS tagger: {len(names)} tensors, "
        f"{float_count} finite float weights, {len(binary)} bytes."
    )


if __name__ == "__main__":
    main()
