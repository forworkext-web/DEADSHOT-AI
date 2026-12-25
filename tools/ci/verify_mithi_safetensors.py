#!/usr/bin/env python3
"""Validate Mithi Tiny Safetensors headers without loading tensor payloads."""
from __future__ import annotations

import argparse
import json
import struct
from pathlib import Path

MAX_HEADER_BYTES = 16 * 1024 * 1024
DTYPE_BYTES = {
    "BOOL": 1, "U8": 1, "I8": 1,
    "F8_E4M3": 1, "F8_E5M2": 1, "F8_E4M3FN": 1,
    "F8_E4M3FNUZ": 1, "F8_E5M2FNUZ": 1, "F8_E8M0": 1,
    "U16": 2, "I16": 2, "F16": 2, "BF16": 2,
    "U32": 4, "I32": 4, "F32": 4,
    "U64": 8, "I64": 8, "F64": 8,
}
EXPECTED_FILES = (
    "decoder.safetensors",
    "writer.safetensors",
    "word_encoder.safetensors",
    "voices.safetensors",
)


def inspect(path: Path) -> dict:
    size = path.stat().st_size
    if size < 8:
        raise ValueError(f"{path.name}: truncated before 8-byte header length")
    with path.open("rb") as stream:
        header_length = struct.unpack("<Q", stream.read(8))[0]
        if not 2 <= header_length <= MAX_HEADER_BYTES:
            raise ValueError(f"{path.name}: invalid header length {header_length}")
        if header_length > size - 8:
            raise ValueError(f"{path.name}: header extends past end of file")
        raw = stream.read(header_length)
    root = json.loads(raw.decode("utf-8"))
    if not isinstance(root, dict):
        raise ValueError(f"{path.name}: header root must be an object")
    payload_size = size - 8 - header_length
    tensors = []
    for name, descriptor in root.items():
        if name == "__metadata__":
            if not isinstance(descriptor, dict) or not all(
                isinstance(k, str) and isinstance(v, str)
                for k, v in descriptor.items()
            ):
                raise ValueError(f"{path.name}: metadata values must be strings")
            continue
        if not name or not isinstance(descriptor, dict):
            raise ValueError(f"{path.name}: malformed tensor descriptor")
        dtype = descriptor.get("dtype")
        if dtype not in DTYPE_BYTES:
            raise ValueError(f"{path.name}: unsupported dtype {dtype!r} for {name}")
        shape = descriptor.get("shape")
        offsets = descriptor.get("data_offsets")
        if not isinstance(shape, list) or len(shape) > 8:
            raise ValueError(f"{path.name}: invalid tensor rank for {name}")
        if not all(type(dimension) is int and dimension >= 0 for dimension in shape):
            raise ValueError(f"{path.name}: invalid tensor dimensions for {name}")
        if not isinstance(offsets, list) or len(offsets) != 2:
            raise ValueError(f"{path.name}: invalid data_offsets for {name}")
        start, end = offsets
        if type(start) is not int or type(end) is not int:
            raise ValueError(f"{path.name}: non-integer data_offsets for {name}")
        if start < 0 or end < start or end > payload_size:
            raise ValueError(f"{path.name}: payload range outside file for {name}")
        elements = 1
        for dimension in shape:
            elements *= dimension
            if elements > (1 << 63) - 1:
                raise ValueError(f"{path.name}: tensor element count overflow for {name}")
        expected_bytes = elements * DTYPE_BYTES[dtype]
        if end - start != expected_bytes:
            raise ValueError(
                f"{path.name}: {name} range is {end-start} bytes; "
                f"shape/dtype require {expected_bytes}"
            )
        tensors.append((start, end, name, dtype, shape))
    if not tensors:
        raise ValueError(f"{path.name}: no tensor descriptors")
    tensors.sort(key=lambda item: item[0])
    next_offset = 0
    for start, end, name, _, _ in tensors:
        if start != next_offset:
            raise ValueError(f"{path.name}: gap or overlap before tensor {name}")
        next_offset = end
    if next_offset != payload_size:
        raise ValueError(f"{path.name}: unindexed trailing payload bytes")
    return {
        "file": path.name,
        "bytes": size,
        "payload_bytes": payload_size,
        "tensor_count": len(tensors),
        "dtypes": sorted({item[3] for item in tensors}),
    }


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--assets-dir", required=True, type=Path)
    args = parser.parse_args()
    root = args.assets_dir.resolve()
    missing = [name for name in EXPECTED_FILES if not (root / name).is_file()]
    if missing:
        raise SystemExit("Missing pinned Mithi Tiny Safetensors assets: " + ", ".join(missing))
    results = [inspect(root / name) for name in EXPECTED_FILES]
    print(json.dumps({"validated": results}, indent=2))


if __name__ == "__main__":
    main()
