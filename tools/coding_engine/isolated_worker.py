#!/usr/bin/env python3
"""Fail-closed, disposable Coding Engineer worker for reviewed source patches.

The worker accepts a unified diff on stdin, applies it to a detached temporary
Git worktree, validates the changed paths, and runs a fixed Gradle task set
inside a Linux network namespace. It never executes commands supplied by a model.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import resource
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ALLOWED_PREFIXES = (
    "app/src/main/java/com/deadshot/ai/",
    "app/src/test/java/com/deadshot/ai/",
)
MAX_PATCH_BYTES = 2 * 1024 * 1024
MAX_CHANGED_FILES = 80
FIXED_TASKS = ("testDebugUnitTest", "assembleDebug")


def validate_paths(paths: list[str]) -> None:
    if not paths or len(paths) > MAX_CHANGED_FILES:
        raise ValueError("patch must change between 1 and 80 files")
    for name in paths:
        p = Path(name)
        if p.is_absolute() or ".." in p.parts or "\\" in name:
            raise ValueError(f"unsafe patch path: {name}")
        if not name.startswith(ALLOWED_PREFIXES):
            raise ValueError(f"path is outside the Coding Engineer allowlist: {name}")
        if name.endswith((".so", ".jar", ".aar", ".apk", ".keystore", ".jks")):
            raise ValueError(f"binary or signing material is not patchable: {name}")


def _limits() -> None:
    resource.setrlimit(resource.RLIMIT_CPU, (45 * 60, 45 * 60))
    resource.setrlimit(resource.RLIMIT_FSIZE, (1024**3, 1024**3))
    resource.setrlimit(resource.RLIMIT_NOFILE, (256, 256))
    resource.setrlimit(resource.RLIMIT_NPROC, (128, 128))


def run_checked(args: list[str], *, cwd: Path, timeout: int,
                env: dict[str, str] | None = None) -> subprocess.CompletedProcess[str]:
    return subprocess.run(args, cwd=cwd, text=True, capture_output=True,
                          timeout=timeout, check=True, env=env)


def execute(repo: Path, base: str, patch: bytes) -> dict:
    if len(patch) > MAX_PATCH_BYTES:
        raise ValueError("patch exceeds 2 MiB")
    if not patch.strip():
        raise ValueError("empty patch")
    with tempfile.TemporaryDirectory(prefix="deadshot-coding-worker-") as tmp:
        worktree = Path(tmp) / "worktree"
        run_checked(["git", "worktree", "add", "--detach", str(worktree), base],
                    cwd=repo, timeout=120)
        try:
            diff = patch.decode("utf-8", errors="strict")
            # Parse names from git's own diff parser; reject malformed or binary patches.
            if "GIT binary patch" in diff or "Binary files " in diff:
                raise ValueError("binary patches are forbidden")
            proc = subprocess.run(["git", "apply", "--index", "--check", "--"],
                                  cwd=worktree, input=diff, text=True,
                                  capture_output=True)
            # git apply reads stdin; '--' terminates options and '-' is not a path.
            if proc.returncode != 0:
                raise ValueError("patch does not apply cleanly: " + proc.stderr[-2000:])
            subprocess.run(["git", "apply", "--index", "--"], cwd=worktree, input=diff,
                           text=True, check=True, capture_output=True)
            names = run_checked(["git", "diff", "--cached", "--name-only", "-z"],
                                cwd=worktree, timeout=30).stdout.split("\0")
            paths = [p for p in names if p]
            validate_paths(paths)
            for name in paths:
                target = worktree / name
                # Reject symlinks at every existing path component, not just the
                # leaf. A trusted-base directory symlink could otherwise redirect
                # an allowed-looking Kotlin path outside the disposable worktree.
                current = worktree
                for component in Path(name).parts:
                    current = current / component
                    if current.is_symlink():
                        raise ValueError(f"symlink path component rejected: {name}")
                resolved = target.resolve(strict=False)
                if not resolved.is_relative_to(worktree.resolve()):
                    raise ValueError(f"path escape rejected: {name}")

            # unshare --net is mandatory. If the kernel/container disallows it,
            # the worker fails closed instead of silently running with networking.
            gradle = ["unshare", "--net", "--", "./gradlew", "--offline",
                      "--no-daemon", "--max-workers=1", *FIXED_TASKS]
            env = {"PATH": os.environ.get("PATH", ""), "HOME": os.environ.get("HOME", ""),
                   "JAVA_HOME": os.environ.get("JAVA_HOME", ""),
                   "ANDROID_HOME": os.environ.get("ANDROID_HOME", ""),
                   "ANDROID_SDK_ROOT": os.environ.get("ANDROID_SDK_ROOT", ""),
                   "GRADLE_USER_HOME": os.environ.get("GRADLE_USER_HOME", str(Path.home()/".gradle")),
                   "CI": "true"}
            result = subprocess.run(gradle, cwd=worktree, text=True, capture_output=True,
                                    timeout=45*60, env=env, preexec_fn=_limits)
            if result.returncode:
                return {"ok": False, "phase": "isolated_build", "exit_code": result.returncode,
                        "changed_files": paths, "stdout": result.stdout[-6000:],
                        "stderr": result.stderr[-6000:]}
            return {"ok": True, "phase": "isolated_build", "changed_files": paths,
                    "tasks": list(FIXED_TASKS), "network": "unshare --net",
                    "stdout": result.stdout[-6000:]}
        finally:
            subprocess.run(["git", "worktree", "remove", "--force", str(worktree)],
                           cwd=repo, text=True, capture_output=True, timeout=60)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo", default=".")
    parser.add_argument("--base", required=True, help="immutable commit SHA")
    args = parser.parse_args()
    if not re.fullmatch(r"[0-9a-fA-F]{40}", args.base):
        print(json.dumps({"ok": False, "error": "base must be a full commit SHA"}))
        return 2
    try:
        report = execute(Path(args.repo).resolve(), args.base, sys.stdin.buffer.read())
    except Exception as exc:
        report = {"ok": False, "error": str(exc)}
    print(json.dumps(report, indent=2))
    return 0 if report.get("ok") else 1


if __name__ == "__main__":
    raise SystemExit(main())
