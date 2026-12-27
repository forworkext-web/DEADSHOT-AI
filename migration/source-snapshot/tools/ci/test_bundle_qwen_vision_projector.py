import importlib.util
import unittest
from pathlib import Path

SCRIPT = Path(__file__).with_name("bundle_qwen_vision_projector.py")
SPEC = importlib.util.spec_from_file_location("retired_qwen_vision_projector", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(MODULE)

class RetiredQwenVisionProjectorTests(unittest.TestCase):
    def test_projector_bundler_is_explicitly_retired(self):
        source = SCRIPT.read_text(encoding="utf-8")
        self.assertIn("Qwen vision-projector bundling is retired", source)
        self.assertIn("owner-consented Gemini Vision Adapter", source)
        self.assertFalse(hasattr(MODULE, "download_projector"))

if __name__ == "__main__":
    unittest.main()
