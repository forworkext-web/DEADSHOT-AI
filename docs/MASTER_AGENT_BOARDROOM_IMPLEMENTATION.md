# Master Agent Boardroom Implementation Contract

## Locked decisions
- Local Master Brain: Qwen 3 1.7B; no model migration.
- Primary repository: forworkext-web/DEADSHOT-AI.
- Reuse the existing Android project and source-overlay reconstruction pipeline.

## Profiles
Normal Board: N1 Intelligence & Operations; N2 Engineering & Production; N3 Communications & Publishing.
Dark Board: D1 Cyber Intelligence; D2 Security Engineering; D3 Forensics & Defense.
These are six logical skill profiles, not six concurrently loaded LLMs. The owner is final authority; no permanent boss agent.

## Runtime
- Meeting modes NORMAL and DARK with isolated tool/permission scopes.
- Lifecycle: CREATED, ACTIVE, PAUSED, ENDING, ENDED, FAILED. Meeting pause/resume is voice/text controlled and persisted; pausing blocks new assignments but does not cancel already-running durable tasks. A paused meeting must be resumed or ended before another board meeting can start.
- Agent task history persists WorkManager retry attempts and the latest retry reason as `RETRYING`; terminal failures are recorded separately from retry state.
- Queue user-facing speech turns serially; permit bounded parallel internal analysis.
- Parse exact voice/text commands before ordinary Master Brain chat.
- Persist tasks with owner, objective, acceptance criteria, state, dependencies, logs, artifacts, approvals and verification evidence.
- Closing a meeting ends only the session; persisted tasks continue.
- Reports derive from persisted task state and artifacts, never fabricated completion.
- Publishing, external messages, destructive changes, device settings and sensitive operations require approval.
- Dark Board is deny-by-default and restricted to owner-authorized targets.

## Voice commands after DEADSHOT wake-word
- "Normal Board Meeting শুরু করো" / "Start normal board meeting"
- "Dark Board Meeting শুরু করো" / "Start dark board meeting"
- "Meeting শেষ করো" / "End meeting"
Parser recognition alone must never claim a meeting lifecycle transition; only the meeting runtime may confirm it.

## Acceptance gates
Do not call complete until both boards start/stop by voice and text, all three profiles participate, serialized discussion works, tasks persist across app restart and meeting closure, evidence-based reports work, approvals are enforced, board scopes are isolated, and Android build/unit/device tests pass.
