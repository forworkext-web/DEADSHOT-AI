# DEADSHOT AI — Dual Character Success Plan V2.0

Status: implementation baseline, not a completion claim.
Target branch: feature/dual-character-success-plan
Base: integration/master-execution-2026-12-25
Protected product invariants:
- Qwen3-1.7B remains the only active local Master Brain.
- Normal and Dark are two identity/policy/presentation profiles over the same brain, memory and conversation context; they are not separate LLMs.
- Character switching is voice-command-only. Do not add a mode switch button, selector, tab or controller UI.
- No Content Studio/Creator Studio/Documentary Studio top-level destination. Existing production engines remain backend tools.
- Preserve existing capabilities, model/runtime assets, security gates, and original source backups.
- Do not merge to main, publish, sign, deploy, or mutate external accounts without the user's separate approval.

## Success definition

A release is successful only when every applicable acceptance gate has a reproducible test/evidence receipt. Planned or mocked capabilities remain PLANNED and cannot be reported as complete.

### Gate 0 — Baseline and preservation
- Record exact base commit and branch ancestry.
- Inventory existing UI, voice, chat, memory, Qwen tool registry, 15 Meta-Intelligence engines, 23 specialist profiles, creator engines and source overlays.
- Reconcile the approved 42 Superpowers against source/audit evidence; never invent missing names or silently replace the inventory.
- Verify Qwen3-1.7B is the sole active local LLM and cloud use remains explicit/supplementary.
- Keep main untouched; work on integration feature branches and PRs.

### Gate 1 — Voice-only Character Switching
- Deterministic local intent parser recognizes explicit Bangla, English and Bangla-English mixed commands for Normal/Dark.
- No switch UI exists.
- Character state persists across process restart.
- Switch does not reload/unload Qwen, discard chat context, interrupt a mission or reset wake-word capture.
- Ambiguous speech does not switch; repeat/clarify.
- Unit tests cover positive, negative, ambiguous, repeated and oversized transcripts.
- Physical Android 11 / Infinix HOT 11S tests cover wake-word, Whisper transcript, switch latency, background operation and battery behavior.

### Gate 2 — Character identity and voice
- Profiles define independent personality prompt, response style, speech rate/pitch/voice identity, language behavior and fallback.
- Voice identity changes with character; do not claim a distinct voice until the installed neural/system TTS adapter actually supports and passes it.
- Avoid loading a second speech model while idle; use existing installed Tiny-Swara/Mithi assets and shared audio pipeline.
- Prevent DEADSHOT's own spoken output from retriggering wake-word commands.

### Gate 3 — Dynamic UI and typography
- Theme, palette, typography, chat surface, status labels, orb motion and transition all derive from the same CharacterMode state.
- Normal uses clean rounded sans typography; Dark uses sharper/condensed technical typography.
- Bengali glyph shaping, conjuncts, punctuation, accessibility contrast, font scaling and code readability must pass.
- No change to approved app icon or approved home background; only in-app character presentation changes.
- UI tests verify switching both ways without activity restart.

### Gate 4 — Character agents and shared reasoning
- Agent roles are lightweight prompt/tool contracts executed through the existing Qwen host runtime; no extra local LLM.
- Qwen inference remains serialized by the shared mutex on this 6 GB Android device unless a measured safe design proves otherwise.
- Normal and Dark have separate role catalogs and task policies but share evidence, mission IDs and context.
- Agent outputs carry role, inputs, evidence references, uncertainty, tool receipts and status.
- Disagreement is retained; consensus is not forced.

### Gate 5 — Debate Council
- Voice commands can start, pause, resume, stop and finalize a debate; no separate Debate button is required.
- Independent first-pass proposals precede argument exchange.
- Cross-examination must cite evidence or clearly label assumptions.
- A moderator enforces bounded rounds, token/time budgets, cancellation and device-resource limits.
- Final report separates agreement, disagreement, verified facts, assumptions, risks and recommendation.
- Tests cover debate intent, turn order, cancellation, malformed outputs, no-evidence claims and deterministic stopping.

### Gate 6 — Capability registry and Dark expansion
- Every existing and proposed capability has stable ID, character availability, owner agent, concrete adapter, dependencies, permission/risk, tests and evidence.
- Dark includes all Normal capabilities plus additional advanced research, coding, terminal, defensive security, forensics, system diagnostics, orchestration and recovery tools.
- Security testing is scoped to owner-authorized targets; sandbox and audit requirements remain host-enforced.
- No unrestricted bypass, unauthorized access, credential theft, persistence, destructive automation or hidden policy bypass.
- 4–5x Dark advantage is a benchmark target for defined complex-mission throughput/coverage, not a guaranteed claim or raw model-speed multiplier. Benchmark same hardware, task set, quality threshold and resource budget.

### Gate 7 — Reliability and release
- Unit tests, Android instrumentation, JVM tests, APK assembly, native payload/hash verification and regression suite pass on exact PR head.
- No existing feature regression; no duplicate engines or second master model.
- Target-device acceptance on Infinix HOT 11S / Android 11 includes RAM, thermal, battery, latency, wake-word and voice output.
- Every blocker has owner, reproducible evidence and recovery path.
- Only verified gates are marked VERIFIED.

## Implementation sequence
1. Baseline audit and permanent spec/registry.
2. Voice-only mode parser + persistent state + tests.
3. Wire voice parser into existing wake/Whisper transcript path.
4. Root Compose theme and typography derive from mode state.
5. Character voice profiles and actual TTS adapter selection.
6. Debate intent protocol and bounded council orchestration.
7. Agent role catalogs and evidence-backed review workflow.
8. Register additional Dark capabilities only when a real host adapter exists.
9. Integration, regression, CI and physical-device acceptance.

## Status vocabulary
PLANNED -> IMPLEMENTED -> INTEGRATED -> TESTED -> VERIFIED.
BLOCKED is used when a real external/platform/device prerequisite prevents a gate.
A code file or design document alone never makes a capability VERIFIED.
