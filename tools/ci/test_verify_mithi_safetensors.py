#!/usr/bin/env python3
"""Unit tests for the Mithi Tiny Safetensors header verifier."""
import json
import struct
import tempfile
import unittest
from pathlib import Path

from verify_mithi_safetensors import inspect


class SafetensorsHeaderTests(unittest.TestCase):
    def write_file(self, directory: Path, header: dict, payload: bytes) -> Path:
        raw = json.dumps(header, separators=(",", ":")).encode("utf-8")
        path = directory / "fixture.safetensors"
        path.write_bytes(struct.pack("<Q", len(raw)) + raw + payload)
        return path

    def test_valid_multiple_tensors_and_metadata(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = self.write_file(Path(tmp), {
                "__metadata__": {"format": "pt"},
                "a": {"dtype": "F16", "shape": [2, 2], "data_offsets": [0, 8]},
                "b": {"dtype": "I8", "shape": [2], "data_offsets": [8, 10]},
            }, bytes(10))
            result = inspect(path)
            self.assertEqual(2, result["tensor_count"])
            self.assertEqual(["F16", "I8"], result["dtypes"])

    def test_rejects_shape_dtype_size_mismatch(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = self.write_file(Path(tmp), {
                "a": {"dtype": "F32", "shape": [2], "data_offsets": [0, 4]},
            }, bytes(4))
            with self.assertRaises(ValueError):
                inspect(path)

    def test_rejects_gap_and_overlap(self):
        cases = [
            ({"a": {"dtype": "I8", "shape": [1], "data_offsets": [1, 2]}}, bytes(2)),
            ({
                "a": {"dtype": "I8", "shape": [2], "data_offsets": [0, 2]},
                "b": {"dtype": "I8", "shape": [2], "data_offsets": [1, 3]},
            }, bytes(3)),
        ]
        for header, payload in cases:
            with self.subTest(header=header), tempfile.TemporaryDirectory() as tmp:
                path = self.write_file(Path(tmp), header, payload)
                with self.assertRaises(ValueError):
                    inspect(path)

    def test_rejects_truncated_and_oversized_headers(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "truncated.safetensors"
            path.write_bytes(b"short")
            with self.assertRaises(ValueError):
                inspect(path)
            path.write_bytes(struct.pack("<Q", 99) + b"{}")
            with self.assertRaises(ValueError):
                inspect(path)

    def test_rejects_unknown_dtype(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = self.write_file(Path(tmp), {
                "a": {"dtype": "INT4", "shape": [2], "data_offsets": [0, 1]},
            }, bytes(1))
            with self.assertRaises(ValueError):
                inspect(path)


if __name__ == "__main__":
    unittest.main()
