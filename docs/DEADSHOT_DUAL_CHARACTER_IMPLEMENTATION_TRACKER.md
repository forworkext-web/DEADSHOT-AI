# DEADSHOT AI Dual Character — Implementation Tracker

Current PR: #52
Branch: feature/dual-character-success-plan
Base: integration/master-execution-2026-12-25
Main branch: unchanged. PR remains draft and unmerged.

## Implemented in source (exact-head CI and device verification still required)

| Area | Implementation | Status |
|---|---|---|
| Voice-only switching | Bangla/English deterministic parser, persisted Normal/Dark mode; no switch UI | IMPLEMENTED |
| Switch latency | Shared Qwen, shared audio coordinator and context; no model reload on mode change | IMPLEMENTED, device latency pending |
| Fast voice playback | Normal and Dark both use 1.08x playback speed; mode changes persist asynchronously and do not reload Qwen | IMPLEMENTED, listening test pending |
| Debate speaker contrast | Bengali debate sections are parsed and synthesized in order through one Tiny-Swara session; Normal/Dark pitch shifts differ, with equal fast playback speed | IMPLEMENTED, audio quality test pending |
| Theme and orb | Animated palette transition, Normal sans / Dark serif typography fallback, mode-specific orb palette and motion | IMPLEMENTED, Bengali glyph/device review pending |
| Debate lifecycle | Voice Pause/Resume/Stop; pause gates between safe rounds; Stop cancels active debate coroutine | IMPLEMENTED, device voice test pending |
| Debate transcript | Each completed round saved in encrypted memory; Chat History restores the latest checkpoint per topic without duplicating every round | IMPLEMENTED, latest CI pending |
| Debate engine | Four bounded LOCAL_ONLY Qwen rounds; one shared model, not independent LLMs | IMPLEMENTED |
| Agent team | Separate Normal/Dark prompt-role catalogues; up to three sequential role passes plus synthesis; hard-enforces local Qwen provider identity; deterministic MODEL_REVIEW_ONLY/tool-receipt disclosure | IMPLEMENTED, exact-head CI and quality benchmark pending |
| Dark terminal | Fixed read-only Android diagnostics via ProcessBuilder; no arbitrary shell or root | IMPLEMENTED, device test pending |
| Dark cyber | Dark bridge delegates to existing OSV dependency audit; read-only public repository audit also available | IMPLEMENTED |
| Dark engineering | Dark bridge delegates exact-SHA Coding Engineer status; existing approval gate remains required for full validation dispatch | IMPLEMENTED |
| Security boundaries | Dark bridge only works in Dark mode; delegates only to existing allowlisted adapters | IMPLEMENTED, security review pending |

## Verification and blockers

- The last completed Android CI run on prior head `3697849482a68ea0ec4a0fabc16f721461931020` failed at Kotlin compilation because Material3 `Typography` has no `defaultFontFamily` constructor parameter. The source was corrected to use supported per-style `Typography.copy`; new CI on the current head is still required.
- The prior CI also showed external pinned-source fetch retries, but the fatal Gradle error was the Typography constructor. Confirm on the next exact-head run.
- Unit tests cover mode commands, fast equal playback speed, debate round order, debate session controls, speech-segment attribution, Dark bridge allowlisting and orb motion. New agent tests also assert MODEL_REVIEW_ONLY receipts and reject non-Qwen provider responses. None of the changes after the failing run are yet confirmed passing on CI.
- Tiny-Swara Bengali TTS speaker identity remains shared. Debate sections now receive distinct per-character pitch shaping in one model session; this is not a separately trained male voice.
- Character typography currently selects Android system sans-serif/serif families; dedicated bundled Bengali font assets are not yet present.
- The 4–5x Dark mission throughput/coverage target has not been measured and is not claimed. Normal and Dark share one serialized Qwen model, so raw token generation is not 4–5x faster.
- Infinix HOT 11S / Android 11 physical testing remains pending. A CI build is not a substitute for device acceptance.

## Remaining acceptance gates

1. Run tests and assemble APK on the exact latest PR head; fix every source failure. Confirm encrypted debate transcript restore and per-round speech output.
2. Review the current Android SDK/Gradle API compatibility and verify native asset packaging.
3. Add a true per-speaker Bengali TTS identity only if a compatible, licensed voice asset is available and can be loaded without breaking the 6 GB RAM budget.
4. Bundle licensed Bengali fonts only after validating glyph coverage, APK size and license notices.
5. Benchmark identical tasks on Normal and Dark with equal quality/resource limits; report measured throughput, latency, RAM, thermal and battery.
6. Install and test on the actual Infinix HOT 11S (Android 11, ARM64, 6 GB RAM), including mode switch, voice controls, history restore and terminal diagnostics.

## Invariants

- Qwen3-1.7B remains the only active local Master Brain.
- No mode button, selector or separate Creator/Content Studio destination is added.
- No arbitrary shell, root, unauthorized cyber activity or owner-approval bypass.
- Main remains untouched; no merge, publish, signing or deployment is performed.
