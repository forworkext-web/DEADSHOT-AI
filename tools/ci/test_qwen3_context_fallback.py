#!/usr/bin/env python3
"""Guard the Qwen3 native low-memory context fallback contract."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "app/src/main/cpp/ai_chat.cpp"


class Qwen3NativeContextFallbackTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = SOURCE.read_text(encoding="utf-8")

    def test_context_candidates_keep_4k_first_and_fall_back_only_to_smaller_sizes(self):
        self.assertRegex(
            self.source,
            r"const int context_candidates\[\]\s*=\s*\{\s*DEFAULT_CONTEXT_SIZE\s*,\s*3072\s*,\s*2048\s*\}"
        )
        self.assertIn("for (const int context_size : context_candidates)", self.source)
        self.assertIn("g_active_context_size = context_size", self.source)

    def test_all_runtime_token_limits_use_the_allocated_context(self):
        self.assertGreaterEqual(
            self.source.count("g_active_context_size - OVERFLOW_HEADROOM"),
            5,
            "Decode, system-prompt, prompt-budget and generation limits must share the selected context."
        )
        stale = [
            line.strip() for line in self.source.splitlines()
            if "DEFAULT_CONTEXT_SIZE - OVERFLOW_HEADROOM" in line
        ]
        self.assertEqual([], stale, "No runtime token boundary may assume the original 4K size.")

    def test_failed_candidate_resources_are_released_before_retry(self):
        prepare_start = self.source.index("Java_com_arm_aichat_internal_InferenceEngineImpl_prepare")
        prepare_end = self.source.index("static std::string get_backend()", prepare_start)
        prepare = self.source[prepare_start:prepare_end]
        self.assertIn("llama_free(context)", prepare)
        self.assertIn("chat_templates.reset()", prepare)
        self.assertIn("append_native_diagnostic", prepare)

    def test_unload_resets_context_diagnostic_state(self):
        unload_start = self.source.index("Java_com_arm_aichat_internal_InferenceEngineImpl_unload")
        shutdown_start = self.source.index("Java_com_arm_aichat_internal_InferenceEngineImpl_shutdown", unload_start)
        unload = self.source[unload_start:shutdown_start]
        self.assertIn("g_active_context_size = DEFAULT_CONTEXT_SIZE", unload)


if __name__ == "__main__":
    unittest.main(verbosity=2)
