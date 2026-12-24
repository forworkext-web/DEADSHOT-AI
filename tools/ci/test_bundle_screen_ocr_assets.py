import hashlib
import importlib.util
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

SCRIPT = Path(__file__).with_name("bundle_screen_ocr_assets.py")
SPEC = importlib.util.spec_from_file_location("bundle_screen_ocr_assets", SCRIPT)
bundler = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(bundler)


class ScreenOcrBundleTests(unittest.TestCase):
    def test_rejects_model_hash_mismatch(self):
        payload = b"not the real model"
        with tempfile.TemporaryDirectory() as temp:
            destination = Path(temp) / "ben.traineddata"
            with patch.object(
                bundler.urllib.request,
                "urlopen",
                return_value=_FakeResponse(payload),
            ):
                with self.assertRaises(RuntimeError):
                    bundler.download_model("ben", destination)
            self.assertFalse(destination.exists())
            self.assertFalse(destination.with_suffix(".traineddata.part").exists())

    def test_bundle_requires_app_module(self):
        with tempfile.TemporaryDirectory() as temp:
            with self.assertRaises(ValueError):
                bundler.bundle(Path(temp))

    def test_model_manifest_is_pinned_and_limited(self):
        self.assertEqual("b0bfda0b9456a8a6862ba4915d04d9d3536b94e1", bundler.REVISION)
        self.assertEqual(
            {"ben", "eng"},
            set(bundler.MODELS),
        )
        self.assertTrue(all(len(value["sha256"]) == 64 for value in bundler.MODELS.values()))
        self.assertLessEqual(sum(v["max_bytes"] for v in bundler.MODELS.values()), bundler.TOTAL_LIMIT)


class _FakeResponse:
    def __init__(self, payload: bytes):
        self.payload = payload
        self.headers = {"Content-Length": str(len(payload))}

    def __enter__(self):
        return self

    def __exit__(self, *_):
        return False

    def read(self, size=-1):
        if not self.payload:
            return b""
        chunk, self.payload = self.payload[:size], self.payload[size:]
        return chunk


if __name__ == "__main__":
    unittest.main()
