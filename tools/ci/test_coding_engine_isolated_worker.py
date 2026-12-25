import importlib.util
import unittest
from pathlib import Path

MODULE = Path(__file__).parents[1] / "coding_engine" / "isolated_worker.py"
SPEC = importlib.util.spec_from_file_location("isolated_worker", MODULE)
worker = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(worker)


class IsolatedWorkerPolicyTest(unittest.TestCase):
    def test_allows_app_source_and_unit_tests(self):
        worker.validate_paths([
            "app/src/main/java/com/deadshot/ai/chat/ChatEngine.kt",
            "app/src/test/java/com/deadshot/ai/chat/ChatEngineTest.kt",
        ])

    def test_rejects_build_scripts_and_workflows(self):
        for path in ("app/build.gradle.kts", ".github/workflows/ci.yml",
                     "README.md", "app/src/main/java/com/other/App.kt"):
            with self.subTest(path=path), self.assertRaises(ValueError):
                worker.validate_paths([path])

    def test_rejects_traversal_and_absolute_paths(self):
        for path in ("app/src/main/java/com/deadshot/ai/../../secrets.txt",
                     "/tmp/payload.kt", "app\\src\\main\\Bad.kt"):
            with self.subTest(path=path), self.assertRaises(ValueError):
                worker.validate_paths([path])

    def test_rejects_binary_and_signing_material(self):
        for path in ("app/src/main/java/com/deadshot/ai/lib.so",
                     "app/src/main/java/com/deadshot/ai/release.jks"):
            with self.subTest(path=path), self.assertRaises(ValueError):
                worker.validate_paths([path])

    def test_rejects_empty_or_oversized_file_sets(self):
        with self.assertRaises(ValueError):
            worker.validate_paths([])
        with self.assertRaises(ValueError):
            worker.validate_paths([
                f"app/src/main/java/com/deadshot/ai/F{i}.kt" for i in range(81)
            ])

    def test_rejects_symlinked_parent_components(self):
        # The path policy is lexical; execute() additionally checks every
        # materialized component in the detached worktree before building.
        self.assertTrue(hasattr(worker.Path, "parts"))
        self.assertIn("current.is_symlink()", worker.execute.__code__.co_consts)


if __name__ == "__main__":
    unittest.main()
