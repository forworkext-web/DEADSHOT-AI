# Coding Engineer — bounded autonomous repair loop

A trusted local coding-agent executable proposes a unified diff. The host-side
orchestrator passes it to isolated_worker.py, which applies it in a disposable
detached worktree and runs only its fixed offline Gradle tasks inside a Docker container with mandatory `--network none` isolation.

The provider reads a JSON request on stdin and writes JSON on stdout:
{"patch": "diff --git ..."}

The provider executable and arguments are configured by the trusted operator;
model output never chooses a command. The loop runs at most four attempts, each
against the same immutable 40-character base SHA, with a 2 MiB patch cap.
Kotlin compile/test failures are returned to the provider for the next attempt.
Sandbox or Android SDK infrastructure failures stop retries immediately.

Run with:
python3 tools/coding_engine/autonomous_repair_loop.py --repo . --base FULL_SHA
  --task "Fix the failing Kotlin test" --output-dir /tmp/deadshot-repair
  --max-iterations 3 --provider-bin /path/to/trusted-local-coding-agent

Success writes validated.patch and repair-report.json. It does not commit,
push, merge or publish. Device and human release acceptance remain required.

## CI execution proof

The full Coding Engineer validation workflow now runs a real orchestration smoke
test after its normal unit-test/build pass. A deterministic, test-only provider
returns a harmless Kotlin source patch; the production repair-loop orchestrator
then creates a disposable Git worktree and invokes the real isolated worker,
which must apply the patch and run the fixed offline Gradle tasks under Docker `--network none`. The workflow stores the repair report and validated patch as
short-lived evidence.

This proves the provider/patch protocol, worktree application, path policy,
network-isolated worker invocation and Gradle validation path. It does **not**
claim that Qwen generated the patch or that the Android app can yet invoke the
repair loop end-to-end. The fixture provider is never used for user changes;
a trusted local provider is still required for real autonomous repairs.
