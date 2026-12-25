# Coding Engineer — bounded autonomous repair loop

A trusted local coding-agent executable proposes a unified diff. The host-side
orchestrator passes it to isolated_worker.py, which applies it in a disposable
detached worktree and runs only its fixed offline Gradle tasks under mandatory
unshare --net isolation.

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
