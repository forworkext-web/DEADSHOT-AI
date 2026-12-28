import importlib.util
import unittest
import tempfile
import json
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

    def test_docker_command_requires_network_none_and_read_only_runtime(self):
        from unittest.mock import patch
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            repo = root / "repo"
            worktree = root / "worktree"
            sdk = root / "android-sdk"
            java = root / "jdk"
            gradle = root / "gradle-cache"
            (repo / ".git").mkdir(parents=True)
            worktree.mkdir()
            (sdk / "platform-tools").mkdir(parents=True)
            (sdk / "cmake" / "3.31.0" / "bin").mkdir(parents=True)
            (java / "bin").mkdir(parents=True)
            gradle.mkdir()
            env = {
                "ANDROID_HOME": str(sdk),
                "ANDROID_SDK_ROOT": str(sdk),
                "JAVA_HOME": str(java),
                "GRADLE_USER_HOME": str(gradle),
            }
            with patch.object(worker.shutil, "which", return_value="/usr/bin/docker"):
                command, image = worker._build_docker_command(repo, worktree, env)
            self.assertEqual("deadshot-android-worker:latest", image)
            self.assertEqual("none", command[command.index("--network") + 1])
            self.assertIn("--read-only", command)
            self.assertIn("--cap-drop=ALL", command)
            self.assertIn("--security-opt=no-new-privileges", command)
            self.assertIn(f"{repo / '.git'}:{repo / '.git'}:ro", command)
            self.assertNotIn("unshare", command)
            self.assertIn("testDebugUnitTest assembleDebug", command[-1])

    def test_copies_only_current_pinned_build_inputs_into_isolated_worktree(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp) / "repo"
            worktree = Path(tmp) / "worktree"
            repo.mkdir()
            worktree.mkdir()
            required = (
                ".ci/maven", ".ci/llama.cpp", "app/src/main/assets",
            )
            for relative in required:
                (repo / relative).mkdir(parents=True)
            (repo / ".ci/llama.cpp/CMakeLists.txt").write_text("project(llama)", encoding="utf-8")
            worker._copy_prepared_build_inputs(repo, worktree)
            self.assertTrue((worktree / ".ci/llama.cpp/CMakeLists.txt").is_file())
            self.assertTrue((worktree / ".ci/maven").is_dir())
            self.assertTrue((worktree / "app/src/main/assets").is_dir())
            self.assertFalse((worktree / ".ci/espeak-ng").exists())
            self.assertFalse((worktree / ".ci/espeak-ng-native").exists())
            self.assertFalse((worktree / ".ci/sonic").exists())

    def test_fails_closed_when_docker_is_unavailable(self):
        from unittest.mock import patch
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            repo = root / "repo"
            worktree = root / "worktree"
            repo.mkdir()
            worktree.mkdir()
            with patch.object(worker.shutil, "which", return_value=None):
                with self.assertRaises(worker.SandboxInfrastructureError):
                    worker._build_docker_command(repo, worktree, {})

    def test_rejects_symlinked_parent_before_patch_application(self):
        import subprocess
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            repo = root / "repo"
            outside = root / "outside"
            repo.mkdir()
            outside.mkdir()
            (repo / "app").symlink_to(outside, target_is_directory=True)
            subprocess.run(["git", "init", "-q"], cwd=repo, check=True)
            subprocess.run(["git", "config", "user.name", "Test"], cwd=repo, check=True)
            subprocess.run(["git", "config", "user.email", "test@example.invalid"], cwd=repo, check=True)
            subprocess.run(["git", "add", "app"], cwd=repo, check=True)
            subprocess.run(["git", "commit", "-qm", "base"], cwd=repo, check=True)
            base = subprocess.run(["git", "rev-parse", "HEAD"], cwd=repo,
                                  check=True, capture_output=True, text=True).stdout.strip()
            patch = (
                "diff --git a/app/src/main/java/com/deadshot/ai/Escape.kt "
                "b/app/src/main/java/com/deadshot/ai/Escape.kt\n"
                "new file mode 100644\n"
                "--- /dev/null\n"
                "+++ b/app/src/main/java/com/deadshot/ai/Escape.kt\n"
                "@@ -0,0 +1 @@\n"
                "+escaped\n"
            ).encode()
            with self.assertRaisesRegex(ValueError, "symlink path component"):
                worker.execute(repo, base, patch)
            self.assertFalse((outside / "src/main/java/com/deadshot/ai/Escape.kt").exists())


class AutonomousRepairLoopAuditTest(unittest.TestCase):
    def _load_loop(self):
        loop_path = Path(__file__).parents[1] / "coding_engine" / "autonomous_repair_loop.py"
        spec = importlib.util.spec_from_file_location("autonomous_repair_loop", loop_path)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return module

    def test_worker_exception_is_recorded_and_never_accepted(self):
        loop = self._load_loop()
        with tempfile.TemporaryDirectory() as tmp:
            report = loop.run_repair_loop(
                base="a" * 40,
                task="repair a failing unit test",
                provider=lambda request: json.dumps({
                    "patch": "diff --git a/app/src/main/java/com/deadshot/ai/A.kt b/app/src/main/java/com/deadshot/ai/A.kt\n"
                }),
                worker=lambda patch: (_ for _ in ()).throw(RuntimeError("worker crashed")),
                output_dir=Path(tmp),
                max_iterations=1,
            )
            self.assertEqual(report["status"], "not_validated")
            self.assertEqual(report["attempts"][0]["phase"], "worker_exception")
            self.assertFalse((Path(tmp) / "validated.patch").exists())
            self.assertTrue((Path(tmp) / "repair-report.json").is_file())

    def test_worker_cannot_claim_success_without_isolated_build_phase(self):
        loop = self._load_loop()
        with tempfile.TemporaryDirectory() as tmp:
            report = loop.run_repair_loop(
                base="b" * 40,
                task="repair a failing unit test",
                provider=lambda request: json.dumps({
                    "patch": "diff --git a/app/src/main/java/com/deadshot/ai/A.kt b/app/src/main/java/com/deadshot/ai/A.kt\n"
                }),
                worker=lambda patch: {"ok": True, "phase": "provider_only", "changed_files": []},
                output_dir=Path(tmp),
                max_iterations=1,
            )
            self.assertEqual(report["status"], "not_validated")
            self.assertEqual(report["attempts"][0]["phase"], "worker_protocol")
            self.assertFalse((Path(tmp) / "validated.patch").exists())


if __name__ == "__main__":
    unittest.main()
