#!/usr/bin/env python3
import importlib.util, json, tempfile, unittest
from pathlib import Path
MODULE = Path(__file__).resolve().parents[1] / "coding_engine" / "autonomous_repair_loop.py"
SPEC = importlib.util.spec_from_file_location("deadshot_repair_loop", MODULE)
repair = importlib.util.module_from_spec(SPEC); assert SPEC and SPEC.loader; SPEC.loader.exec_module(repair)

class CodingRepairLoopTests(unittest.TestCase):
    def test_provider_requires_bounded_unified_diff(self):
        good = "diff --git a/app/src/main/java/com/deadshot/ai/A.kt b/app/src/main/java/com/deadshot/ai/A.kt\n"
        self.assertEqual(good, repair.parse_provider_response(json.dumps({"patch": good})))
        for raw in ("not-json", json.dumps({"patch": ""}), json.dumps({"patch": "plain text"})):
            with self.assertRaises(ValueError): repair.parse_provider_response(raw)

    def test_retry_uses_diagnostics_and_accepts_only_worker_success(self):
        patches = [
            "diff --git a/app/src/main/java/com/deadshot/ai/A.kt b/app/src/main/java/com/deadshot/ai/A.kt\n",
            "diff --git a/app/src/main/java/com/deadshot/ai/B.kt b/app/src/main/java/com/deadshot/ai/B.kt\n"
        ]
        provider_requests, worker_calls = [], []
        def provider(request):
            provider_requests.append(request)
            return json.dumps({"patch": patches[len(provider_requests) - 1]})
        def worker(patch):
            worker_calls.append(patch)
            if len(worker_calls) == 1: return {"ok": False, "phase": "isolated_build", "stderr": "Kotlin compile error"}
            return {
                "ok": True,
                "phase": "isolated_build",
                "changed_files": ["app/src/main/java/com/deadshot/ai/B.kt"],
                "tasks": ["testDebugUnitTest", "assembleDebug"],
                "network": "docker --network none",
            }
        with tempfile.TemporaryDirectory() as directory:
            result = repair.run_repair_loop(base="a"*40, task="repair compile", provider=provider,
                worker=worker, output_dir=Path(directory), max_iterations=3)
            self.assertEqual("validated", result["status"])
            self.assertEqual(2, result["attempts_used"])
            self.assertEqual(patches[1], (Path(directory)/"validated.patch").read_text())
            self.assertIn("Kotlin compile error", provider_requests[1]["validation_feedback"])

    def test_sandbox_infrastructure_failure_does_not_retry(self):
        calls = []
        def provider(request):
            calls.append(request)
            return json.dumps({"patch": "diff --git a/app/src/main/java/com/deadshot/ai/A.kt b/app/src/main/java/com/deadshot/ai/A.kt\n"})
        with tempfile.TemporaryDirectory() as directory:
            result = repair.run_repair_loop(base="b"*40, task="repair", provider=provider,
                worker=lambda _: {"ok": False, "phase": "sandbox", "error": "Docker daemon unavailable"},
                output_dir=Path(directory), max_iterations=4)
        self.assertEqual("not_validated", result["status"])
        self.assertEqual(1, len(calls))
        self.assertEqual("isolated_worker_infrastructure_blocker", result["attempts"][0]["stopped_early"])

    def test_worker_success_without_isolation_evidence_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            report = repair.run_repair_loop(
                base="d"*40, task="repair",
                provider=lambda _: json.dumps({"patch":
                    "diff --git a/app/src/main/java/com/deadshot/ai/A.kt b/app/src/main/java/com/deadshot/ai/A.kt\n"}),
                worker=lambda _: {
                    "ok": True, "phase": "isolated_build",
                    "changed_files": ["app/src/main/java/com/deadshot/ai/A.kt"],
                    "tasks": ["testDebugUnitTest", "assembleDebug"],
                    "network": "network enabled",
                },
                output_dir=Path(directory), max_iterations=1,
            )
        self.assertEqual("not_validated", report["status"])
        self.assertEqual("worker_protocol", report["attempts"][0]["phase"])
        self.assertFalse((Path(directory) / "validated.patch").exists())

    def test_worker_success_with_no_changed_paths_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            report = repair.run_repair_loop(
                base="e"*40, task="repair",
                provider=lambda _: json.dumps({"patch":
                    "diff --git a/app/src/main/java/com/deadshot/ai/A.kt b/app/src/main/java/com/deadshot/ai/A.kt\n"}),
                worker=lambda _: {
                    "ok": True, "phase": "isolated_build", "changed_files": [],
                    "tasks": ["testDebugUnitTest", "assembleDebug"],
                    "network": "docker --network none",
                },
                output_dir=Path(directory), max_iterations=1,
            )
        self.assertEqual("not_validated", report["status"])
        self.assertEqual("worker_protocol", report["attempts"][0]["phase"])
        self.assertFalse((Path(directory) / "validated.patch").exists())

    def test_iteration_limit_is_hard_capped(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(ValueError):
                repair.run_repair_loop(base="c"*40, task="repair", provider=lambda _: "",
                    worker=lambda _: {}, output_dir=Path(directory), max_iterations=5)

if __name__ == "__main__": unittest.main(verbosity=2)
