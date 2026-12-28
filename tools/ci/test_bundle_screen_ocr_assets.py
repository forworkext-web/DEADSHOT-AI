import importlib.util
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

SCRIPT = Path(__file__).with_name("bundle_screen_ocr_assets.py")
SPEC = importlib.util.spec_from_file_location("bundle_screen_ocr_assets", SCRIPT)
BUNDLER = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(BUNDLER)


class ScreenOcrBundleTests(unittest.TestCase):
    def test_model_hash_mismatch_is_rejected_and_partial_file_removed(self):
        class FakeResponse:
            headers = {"Content-Length": "12"}
            def __init__(self):
                self.remaining = b"not-a-model!"
            def __enter__(self): return self
            def __exit__(self, *_): return False
            def read(self, size=-1):
                chunk, self.remaining = self.remaining[:size], self.remaining[size:]
                return chunk

        with tempfile.TemporaryDirectory() as root:
            destination = Path(root) / "ben.traineddata"
            with patch.object(BUNDLER.urllib.request, "urlopen", return_value=FakeResponse()):
                with self.assertRaises(RuntimeError):
                    BUNDLER.download_model("ben", destination)
            self.assertFalse(destination.exists())
            self.assertFalse(destination.with_suffix(".traineddata.part").exists())

    def test_bundle_requires_an_android_module(self):
        with tempfile.TemporaryDirectory() as root:
            with self.assertRaises(ValueError):
                BUNDLER.bundle(Path(root))

    def test_models_are_immutable_and_size_limited(self):
        self.assertEqual("b0bfda0b9456a8a6862ba4915d04d9d3536b94e1", BUNDLER.REVISION)
        self.assertEqual({"ben", "eng"}, set(BUNDLER.MODELS))
        self.assertTrue(all(len(item["sha256"]) == 64 for item in BUNDLER.MODELS.values()))
        self.assertLessEqual(sum(item["max_bytes"] for item in BUNDLER.MODELS.values()), BUNDLER.TOTAL_LIMIT)


if __name__ == "__main__":
    unittest.main()
