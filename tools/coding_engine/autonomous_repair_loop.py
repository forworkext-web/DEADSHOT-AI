#!/usr/bin/env python3
"""Bounded local-agent -> isolated-validation -> repair loop for DEADSHOT."""
from __future__ import annotations
import argparse, hashlib, json, os, re, subprocess, sys
from pathlib import Path
from typing import Callable

MAX_ITERATIONS = 4
MAX_PATCH_BYTES = 2 * 1024 * 1024
INFRASTRUCTURE_MARKERS = ("unshare", "network namespace", "operation not permitted", "android_home", "android sdk")

def parse_provider_response(raw: str) -> str:
    if len(raw.encode("utf-8")) > MAX_PATCH_BYTES + 16384:
        raise ValueError("provider response exceeds size limit")
    try:
        value = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise ValueError('provider must return JSON with a "patch" string') from exc
    patch = value.get("patch") if isinstance(value, dict) else None
    if not isinstance(patch, str) or not patch.strip():
        raise ValueError("provider returned no patch")
    if len(patch.encode("utf-8")) > MAX_PATCH_BYTES or "\x00" in patch:
        raise ValueError("patch is oversized or contains NUL")
    if "GIT binary patch" in patch or "Binary files " in patch:
        raise ValueError("binary patches are forbidden")
    if not patch.startswith("diff --git "):
        raise ValueError("provider output must be a git unified diff")
    return patch

def atomic_write(path: Path, content: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name("." + path.name + ".part")
    try:
        with tmp.open("wb") as stream:
            stream.write(content); stream.flush(); os.fsync(stream.fileno())
        tmp.replace(path)
    finally:
        tmp.unlink(missing_ok=True)

def is_infrastructure_failure(report: dict) -> bool:
    encoded = json.dumps(report, ensure_ascii=False).lower()
    return any(marker in encoded for marker in INFRASTRUCTURE_MARKERS)

def run_repair_loop(*, base: str, task: str, provider: Callable[[dict], str],
                    worker: Callable[[str], dict], output_dir: Path,
                    max_iterations: int = 3) -> dict:
    if not re.fullmatch(r"[0-9a-fA-F]{40}", base):
        raise ValueError("base must be a full 40-character commit SHA")
    if not task.strip() or len(task) > 12000:
        raise ValueError("task must contain 1 to 12,000 characters")
    if not 1 <= max_iterations <= MAX_ITERATIONS:
        raise ValueError(f"max_iterations must be between 1 and {MAX_ITERATIONS}")
    output_dir = output_dir.resolve()
    output_dir.mkdir(parents=True, exist_ok=True)
    attempts, diagnostics, previous_patch = [], "", ""
    for number in range(1, max_iterations + 1):
        request = {
            "protocol": "deadshot-coding-repair-v1", "base_commit": base.lower(),
            "attempt": number, "max_attempts": max_iterations, "task": task,
            "previous_patch": previous_patch[-MAX_PATCH_BYTES:],
            "validation_feedback": diagnostics[-12000:],
            "rules": [
                "Return JSON only with one string field named patch.",
                "Patch only Kotlin app source or unit-test paths in the worker allowlist.",
                "No binaries, signing material, workflows, build scripts or shell commands.",
                "Every replacement patch must target the exact base_commit.",
                "The fixed isolated worker performs all validation."
            ]
        }
        try:
            patch = parse_provider_response(provider(request))
        except Exception as exc:
            attempts.append({"attempt": number, "ok": False, "phase": "provider", "error": str(exc)})
            break
        try:
            result = worker(patch)
        except Exception as exc:
            # A worker crash is a failed validation attempt, not permission to
            # accept the provider patch or lose the repair audit report.
            result = {
                "ok": False,
                "phase": "worker_exception",
                "error": f"{type(exc).__name__}: {str(exc)[:3000]}",
            }
        if not isinstance(result, dict):
            result = {"ok": False, "phase": "worker_protocol", "error": "worker returned a non-object"}
        if result.get("ok") is True and (
            result.get("phase") != "isolated_build"
            or result.get("tasks") != ["testDebugUnitTest", "assembleDebug"]
            or result.get("network") != "unshare --net"
        ):
            result = {
                "ok": False,
                "phase": "worker_protocol",
                "error": "worker success must prove the fixed offline Gradle tasks and unshare --net isolation",
            }
        changed_files = result.get("changed_files", [])
        if (
            not isinstance(changed_files, list)
            or not changed_files
            or any(not isinstance(name, str) or not name for name in changed_files)
        ):
            result = {
                "ok": False,
                "phase": "worker_protocol",
                "error": "worker success must report at least one non-empty changed path",
            }
        entry = {
            "attempt": number, "ok": result.get("ok") is True,
            "phase": result.get("phase", "unknown"),
            "patch_sha256": hashlib.sha256(patch.encode()).hexdigest(),
            "changed_files": changed_files, "worker_report": result
        }
        attempts.append(entry)
        if result.get("ok") is True:
            atomic_write(output_dir / "validated.patch", patch.encode("utf-8"))
            report = {
                "protocol": "deadshot-coding-repair-report-v1", "status": "validated",
                "base_commit": base.lower(), "attempts_used": number, "attempts": attempts,
                "validated_patch": "validated.patch",
                "note": "Validation only; this loop does not commit, push, merge or publish."
            }
            atomic_write(output_dir / "repair-report.json",
                         (json.dumps(report, indent=2, ensure_ascii=False) + "\n").encode())
            return report
        diagnostics = json.dumps(result, ensure_ascii=False)
        previous_patch = patch
        if is_infrastructure_failure(result):
            entry["stopped_early"] = "isolated_worker_infrastructure_blocker"
            break
    report = {
        "protocol": "deadshot-coding-repair-report-v1", "status": "not_validated",
        "base_commit": base.lower(), "attempts_used": len(attempts), "attempts": attempts,
        "note": "No candidate is accepted unless isolated_worker reports ok=true."
    }
    atomic_write(output_dir / "repair-report.json",
                 (json.dumps(report, indent=2, ensure_ascii=False) + "\n").encode())
    return report

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=Path("."))
    parser.add_argument("--base", required=True); parser.add_argument("--task", required=True)
    parser.add_argument("--output-dir", type=Path, required=True)
    parser.add_argument("--max-iterations", type=int, default=3)
    parser.add_argument("--provider-bin", required=True,
                        help="trusted local coding-agent executable; never model supplied")
    parser.add_argument("--provider-arg", action="append", default=[])
    parser.add_argument("--provider-timeout", type=int, default=600)
    args = parser.parse_args()
    repo = args.repo.resolve()
    worker_path = Path(__file__).with_name("isolated_worker.py")
    command = [args.provider_bin, *args.provider_arg]
    def provider(request: dict) -> str:
        env = {"PATH": os.environ.get("PATH", ""), "HOME": os.environ.get("HOME", ""),
               "LANG": os.environ.get("LANG", "C.UTF-8")}
        proc = subprocess.run(command, cwd=repo, input=json.dumps(request, ensure_ascii=False),
                              text=True, capture_output=True, timeout=args.provider_timeout, env=env)
        if proc.returncode: raise RuntimeError("provider failed: " + proc.stderr[-3000:])
        return proc.stdout
    def worker(patch: str) -> dict:
        proc = subprocess.run([sys.executable, str(worker_path), "--repo", str(repo), "--base", args.base],
                              cwd=repo, input=patch, text=True, capture_output=True, timeout=50 * 60)
        try: return json.loads(proc.stdout)
        except json.JSONDecodeError:
            return {"ok": False, "phase": "worker_protocol", "exit_code": proc.returncode,
                    "stdout": proc.stdout[-4000:], "stderr": proc.stderr[-4000:]}
    try:
        report = run_repair_loop(base=args.base, task=args.task, provider=provider, worker=worker,
                                 output_dir=args.output_dir, max_iterations=args.max_iterations)
    except Exception as exc:
        print(json.dumps({"status": "error", "error": str(exc)}, indent=2)); return 2
    print(json.dumps(report, indent=2, ensure_ascii=False))
    return 0 if report["status"] == "validated" else 1

if __name__ == "__main__":
    raise SystemExit(main())
