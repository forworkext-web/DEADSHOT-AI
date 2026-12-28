# Coding Engineer isolated patch worker

## What this adds

`tools/coding_engine/isolated_worker.py` is a fail-closed worker for a proposed
unified diff. It creates a disposable detached Git worktree at an immutable
40-character commit, checks and applies the patch, enforces a strict Kotlin
source/test path allowlist, rejects binary/signing files and runs only the
fixed Gradle tasks `testDebugUnitTest` and `assembleDebug`.

The worker does not accept shell commands, Gradle task names, arbitrary
executables, environment overrides or network destinations from the model.
It uses `unshare --net` and Gradle offline mode. If the host cannot create a
network namespace, execution fails rather than silently falling back to a
network-connected build. CPU time, output-file size and open-file limits are
bounded. The temporary worktree is removed on success or failure.

## Invocation

Run from a checked-out repository after Gradle/Android dependencies have been
prefetched by a trusted setup step:

```bash
git diff --binary BASE..HEAD | python3 tools/coding_engine/isolated_worker.py --base BASE
```

The base must be a full commit SHA. The diff is read from stdin. Only changes
under `app/src/main/java/com/deadshot/ai/` and
`app/src/test/java/com/deadshot/ai/` are accepted. Build scripts, workflows,
model assets, native binaries, signing material and documentation are
intentionally outside this first worker's write scope.

## Current limitations (not production completion)

- This is a bounded patch-validation worker, not yet a continuously running
  autonomous planner/repair agent. A trusted host orchestrator must generate
  candidate diffs, inspect failures and request a new attempt.
- The GitHub Actions workflow tests policy enforcement and runs its existing
  validation build, but GitHub-hosted runner support for `unshare --net` is
  environment-dependent. The isolated build must be run on a compatible Linux
  worker with dependencies already cached; failure to isolate is a hard stop.
- This worker does not publish, merge, sign releases or access production
  credentials. Owner approval remains required for those actions.
- Android device acceptance remains separate from hosted unit tests and APK
  assembly.

## Acceptance evidence

The policy unit tests cover allowed paths, denied paths, traversal, signing
material and patch file-count bounds. Passing those tests does not by itself
prove that a Linux runner permits network namespace creation or that an APK
works on a physical Android device.
