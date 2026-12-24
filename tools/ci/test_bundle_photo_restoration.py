import hashlib
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import bundle_photo_restoration as bundler


class PhotoRestorationBundleTests(unittest.TestCase):
    def test_exact_digest_validation_accepts_pinned_payload(self):
        payload = b"test photo restoration model"
        digest = hashlib.sha256(payload).hexdigest()
        self.assertEqual(digest, bundler.validate_model_bytes(payload, digest))

    def test_validation_rejects_hash_mismatch_and_oversized_payload(self):
        with self.assertRaises(ValueError):
            bundler.validate_model_bytes(b"wrong payload", "0" * 64)
        payload = b"12345"
        with self.assertRaises(ValueError):
            bundler.validate_model_bytes(payload, hashlib.sha256(payload).hexdigest(), 4)

    def test_bundle_writes_model_and_manifest(self):
        payload = b"verified model"
        digest = hashlib.sha256(payload).hexdigest()
        with tempfile.TemporaryDirectory() as temp:
            output = bundler.bundle(Path(temp), payload, expected_sha256=digest)
            self.assertEqual(payload, output.read_bytes())
            manifest = output.with_name("model-manifest.json").read_text(encoding="utf-8")
            self.assertIn(digest, manifest)
            self.assertIn("4x neural super-resolution", manifest)
            self.assertIn("Apache-2.0", manifest)


if __name__ == "__main__":
    unittest.main()
