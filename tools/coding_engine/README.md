# DEADSHOT Coding Engineer worker

The repair loop is split into a provider and a trusted validation worker.

## Provider protocol

`autonomous_repair_loop.py` sends one JSON request on stdin using protocol
`deadshot-coding-repair-v1`. A provider must return JSON containing a unified
Git patch in the `patch` field. The provider is a trusted executable selected
by the host; the patch itself is treated as untrusted input.

The loop is bounded, records each attempt, and accepts success only when the
worker report proves all of the following:
- phase is `isolated_build`;
- tasks are exactly `testDebugUnitTest` and `assembleDebug`;
- network isolation is exactly `docker --network none`;
- at least one changed path is reported.

Infrastructure failures stop the loop rather than being misreported as a
repairable source error.

## Isolated worker

`isolated_worker.py` validates the patch against the file allowlist, rejects
symlink escapes and oversized/unsafe changes, applies the patch in a disposable
Git worktree, and executes only the fixed offline Gradle task list under a
Docker `--network none` sandbox. It does not commit, push, merge, publish or receive secrets.

## CI smoke provider

`ci_fixture_provider.py` is a deterministic test-only provider. It creates one
harmless Kotlin source file in the disposable worktree so CI can exercise the
real provider protocol, Git worktree, patch policy, network-isolated worker and
Gradle validation. It is not a user-facing provider and does not claim that
Qwen generated the patch.

## Integration boundary

The Android app's current GitHub action dispatch path validates an exact source
SHA after owner approval. The Qwen3-to-provider patch-generation adapter is
not yet connected end-to-end to this CLI loop; do not describe the current
validation button as autonomous code editing until that host integration is
implemented and tested.
