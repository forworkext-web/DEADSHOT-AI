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


def _reject_symlink_components(worktree: Path, name: str) -> None:
    target = worktree / name
    current = worktree
    for component in Path(name).parts:
        current = current / component
        if current.is_symlink():
            raise ValueError(f"symlink path component rejected: {name}")
    if not target.resolve(strict=False).is_relative_to(worktree.resolve()):
        raise ValueError(f"path escape rejected: {name}")


def _limits() -> None:
    resource.setrlimit(resource.RLIMIT_CPU, (45 * 60, 45 * 60))
    resource.setrlimit(resource.RLIMIT_FSIZE, (1024**3, 1024**3))
    resource.setrlimit(resource.RLIMIT_NOFILE, (256, 256))
    resource.setrlimit(resource.RLIMIT_NPROC, (128, 128))


def _copy_prepared_build_inputs(repo: Path, worktree: Path) -> None:
    """Copy only build inputs already fetched and verified by the trusted workflow."""
    required = (
        ".ci/maven",
        ".ci/llama.cpp",
        ".ci/espeak-ng",
        ".ci/espeak-ng-native",
        "app/src/main/assets",
    )
    for relative in required:
        source = repo / relative
        if not source.is_dir() or source.is_symlink():
            raise ValueError(f"required prepared build input is missing or unsafe: {relative}")
        repo_root = repo.resolve()
        for item in source.rglob("*"):
            if item.is_symlink() and not item.resolve().is_relative_to(repo_root):
                raise ValueError(f"prepared build input contains an escaping symlink: {relative}/{item.relative_to(source)}")
        destination = worktree / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copytree(source, destination, dirs_exist_ok=True, symlinks=False)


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
            # Parse and validate paths BEFORE applying the patch. Post-apply checks
            # alone are insufficient because a malicious diff could traverse a
            # symlink already present in the base worktree.
            if re.search(r"(?m)^(?:new file mode|new mode|old mode) 120000$", diff):
                raise ValueError("symlink entries are forbidden in Coding Engineer patches")
            numstat = subprocess.run(["git", "apply", "--numstat", "-z", "--"],
                                     cwd=worktree, input=patch, capture_output=True)
            if numstat.returncode != 0:
                raise ValueError("patch cannot be parsed: " + numstat.stderr.decode("utf-8", "replace")[-2000:])
            fields = numstat.stdout.split(b"\0")
            paths, index = [], 0
            while index < len(fields) and fields[index]:
                columns = fields[index].split(b"\t", 2)
                index += 1
                if len(columns) != 3:
                    raise ValueError("malformed git numstat record")
                if columns[2]:
                    paths.append(columns[2].decode("utf-8", "strict"))
                else:
                    if index + 1 >= len(fields):
                        raise ValueError("malformed rename/copy path record")
                    paths.extend((fields[index].decode("utf-8", "strict"),
                                  fields[index + 1].decode("utf-8", "strict")))
                    index += 2
            validate_paths(paths)
            for name in paths:
                _reject_symlink_components(worktree, name)

            # Restore the exact source snapshot and then restore current CI helpers
            # before applying the candidate patch. Snapshot restoration is required
            # because the root Gradle wrapper is materialized from the preserved source.
            run_checked([sys.executable, "migration/restore_snapshot.py", "--repo-root", str(worktree)],
                        cwd=worktree, timeout=180)
            run_checked(["git", "checkout", "HEAD", "--", "app", "build.gradle.kts", "settings.gradle.kts", "gradle", ".github/workflows", "tools/ci", "tools/coding_engine"],
                        cwd=worktree, timeout=30)
            # Snapshot restoration can materialize additional tracked path components;
            # re-check them immediately before applying the candidate diff.
            for name in paths:
                _reject_symlink_components(worktree, name)

            proc = subprocess.run(["git", "apply", "--index", "--check", "--"],
                                  cwd=worktree, input=diff, text=True,
                                  capture_output=True)
            if proc.returncode != 0:
                raise ValueError("patch does not apply cleanly: " + proc.stderr[-2000:])
            subprocess.run(["git", "apply", "--index", "--"], cwd=worktree, input=diff,
                           text=True, check=True, capture_output=True)
            names = run_checked(["git", "diff", "--cached", "--name-only", "-z"],
                                cwd=worktree, timeout=30).stdout.split("\0")
            applied_paths = [p for p in names if p]
            validate_paths(applied_paths)
            if set(applied_paths) != set(paths):
                raise ValueError("applied patch paths differ from prevalidated patch paths")
            for name in applied_paths:
                _reject_symlink_components(worktree, name)

            # The reconstructed root project is the only accepted build target.
            project_root = worktree
            if not (project_root / "settings.gradle.kts").is_file() or not (
                project_root / "app" / "build.gradle.kts"
            ).is_file():
                raise ValueError("the current reconstructed root Android project is incomplete")
            wrapper = project_root / "gradlew"
            wrapper_jar = project_root / "gradle" / "wrapper" / "gradle-wrapper.jar"
            if not wrapper.is_file() or not wrapper_jar.is_file():
                properties = project_root / "gradle" / "wrapper" / "gradle-wrapper.properties"
                if not properties.is_file():
                    raise ValueError("Gradle wrapper properties are missing from the restored source snapshot")
                wrapper_url = next(
                    (line.split("=", 1)[1].strip() for line in properties.read_text(encoding="utf-8").splitlines()
                     if line.startswith("distributionUrl=")),
                    ""
                )
                version_match = re.search(r"gradle-([0-9]+(?:\.[0-9]+){1,3})-(?:bin|all)\.zip", wrapper_url)
                if not version_match or not shutil.which("gradle"):
                    raise ValueError("pinned Gradle distribution or installed Gradle command is unavailable")
                run_checked(
                    [shutil.which("gradle"), "wrapper", "--gradle-version", version_match.group(1),
                     "--distribution-type", "bin", "--no-validate-url"],
                    cwd=project_root, timeout=180
                )
            wrapper.chmod(0o755)
            # Reuse only the pinned, hash-verified assets and native sources
            # prepared by the trusted workflow; the patch cannot provide binaries.
            _copy_prepared_build_inputs(repo, worktree)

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
