from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[2]


class ModelAssetManifestTests(unittest.TestCase):
    def test_model_bundler_is_text_only_and_has_no_projector_asset(self):
        script = (ROOT / "tools/ci/bundle_model_assets.py").read_text(encoding="utf-8")
        self.assertIn("Qwen3-1.7B-Q4_K_M.gguf", script)
        self.assertIn("qwen3_1_7b", script)
        self.assertIn("QWEN_SHA256", script)
        self.assertNotIn("vision_projector", script)
        self.assertNotIn("mmproj-", script)


if __name__ == "__main__":
    unittest.main()
