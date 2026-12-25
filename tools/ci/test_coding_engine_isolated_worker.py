import importlib.util
import unittest
import tempfile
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
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "worktree"
            root.mkdir()
            outside = Path(tmp) / "outside"
            outside.mkdir()
            (root / "app").symlink_to(outside, target_is_directory=True)
            with self.assertRaisesRegex(ValueError, "symlink path component"):
                worker._reject_symlink_components(
                    root, "app/src/main/java/com/deadshot/ai/Unsafe.kt"
                )

    def test_allows_normal_materialized_path(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "worktree"
            target = root / "app/src/main/java/com/deadshot/ai"
            target.mkdir(parents=True)
            (target / "Safe.kt").write_text("package test", encoding="utf-8")
            worker._reject_symlink_components(
                root, "app/src/main/java/com/deadshot/ai/Safe.kt"
            )


if __name__ == "__main__":
    unittest.main()
