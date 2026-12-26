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
| Character speaker identity | Bengali chat replies and alternating debate speech route Normal to Tiny-Swara BF and Dark to Tiny-Swara BM; the same bundled ONNX model exposes both trained speaker IDs, with per-mode channel locks and pitch shaping | IMPLEMENTED, physical listening test pending |
| Theme and orb | Animated palette transition, Normal sans / Dark monospace typography fallback, mode-specific orb palette and motion | IMPLEMENTED, Bengali glyph/device review pending |
| Debate lifecycle | Voice Pause/Resume/Stop; pause gates between safe rounds; Stop cancels active debate coroutine | IMPLEMENTED, device voice test pending |
| Debate transcript | Each completed round saved in encrypted memory; Chat History restores the latest checkpoint per topic without duplicating every round | IMPLEMENTED, latest CI pending |
| Debate engine | Four bounded LOCAL_ONLY Qwen rounds; one shared model, not independent LLMs | IMPLEMENTED |
| Agent team | Separate Normal/Dark prompt-role catalogues; up to three sequential role passes plus synthesis; local Qwen identity enforced; evidence/uncertainty/receipt envelope; explicit Dark CAPABILITY requests dispatch one allowlisted host tool | IMPLEMENTED, exact-head CI and quality benchmark pending |
| Dark terminal | Fixed read-only Android diagnostics via ProcessBuilder; no arbitrary shell or root | IMPLEMENTED, device test pending |
| Dark cyber | Dark bridge delegates to existing OSV dependency audit; read-only public repository audit also available | IMPLEMENTED |
| Dark engineering | Dark bridge delegates exact-SHA Coding Engineer status; existing approval gate remains required for full validation dispatch | IMPLEMENTED |
| Security boundaries | Dark bridge only works in Dark mode; delegates only to existing allowlisted adapters | IMPLEMENTED, security review pending |

## Verification and blockers

- Android CI run #1241 on `963f256391f052eb64303ff88f99ada25a232479` reached unit tests; 629 tests ran and two Bengali command tests failed because normalization removed Unicode combining marks. The parser now preserves `\p{M}` and has regression tests for Bengali vowel marks and punctuation.
- Android CI #1278 and Coding Engineer run #522 on `0996df69b7f973cc9195a5e70446ac41483de6a8` were cancelled by later branch updates before tests/build began. Current code head `d029065ab761c611ce323e812c8122feafd2fbce` has no exact-head CI run/result available yet.
- Unit tests cover mode commands, fast equal playback speed, debate round order, debate session controls, speech-segment attribution, Dark bridge allowlisting and orb motion. New agent tests also assert MODEL_REVIEW_ONLY receipts and reject non-Qwen provider responses. None of the changes after the failing run are yet confirmed passing on CI.
- Tiny-Swara now selects distinct bundled speaker IDs (BF for Normal, BM for Dark) from the same ONNX model, including Bengali chat replies and segmented debate speech. No second TTS model is loaded; actual perceived voice quality still needs listening tests on the target phone. Non-Bengali Mithi/system speech still uses its existing speaker with character playback shaping; distinct trained non-Bengali speakers are not claimed.
- Character typography currently selects Android system sans-serif/serif families; dedicated bundled Bengali font assets are not yet present.
- The 4–5x Dark mission throughput/coverage target has not been measured and is not claimed. Normal and Dark share one serialized Qwen model, so raw token generation is not 4–5x faster.
- Infinix HOT 11S / Android 11 physical testing remains pending. A CI build is not a substitute for device acceptance.

## Agent scope clarification

- The 12 Normal and 15 Dark entries are prompt-role templates, not independent background processes. A task runs at most three selected role-conditioned passes and one synthesis pass, sequentially through the single Qwen3-1.7B model.
- The 10 shared council roles are now executable prompt-role templates included in both Normal and Dark selection pools; they are not independent background processes or separate LLMs.
- In Dark mode, an explicit allowlisted `CAPABILITY:` line can dispatch exactly one request through `dark_capability_bridge`; the runtime preserves host skill ID, `TaskStatus` and result. Normal mode never dispatches Dark capabilities. Downstream approval gates remain authoritative.
- The shared 10 role templates are task-keyword routable alongside the 12 Normal and 15 Dark role templates. Per task the runtime still selects at most three sequential role passes to protect the 6 GB device budget.
- Model-only findings are labelled `MODEL_REVIEW_ONLY`; only actual host output is carried as a tool receipt. This council does not claim independent multi-model consensus.

## Remaining acceptance gates

1. Run tests and assemble APK on exact latest PR head `d029065ab761c611ce323e812c8122feafd2fbce`; fix every source failure. Confirm encrypted debate transcript restore, Bengali BF/BM voice routing and neural chat playback callback/cancellation.
2. Review the current Android SDK/Gradle API compatibility and verify native asset packaging.
3. Listen-test the bundled BF/BM Bengali identities on the Infinix HOT 11S; investigate distinct Mithi speakers for other supported languages only if the pinned model actually provides them.
4. Bundle licensed Bengali fonts only after validating glyph coverage, APK size and license notices.
5. Benchmark identical tasks on Normal and Dark with equal quality/resource limits; report measured throughput, latency, RAM, thermal and battery.
6. Install and test on the actual Infinix HOT 11S (Android 11, ARM64, 6 GB RAM), including mode switch, voice controls, history restore and terminal diagnostics.

## Invariants

- Qwen3-1.7B remains the only active local Master Brain.
- No mode button, selector or separate Creator/Content Studio destination is added.
- No arbitrary shell, root, unauthorized cyber activity or owner-approval bypass.
- Main remains untouched; no merge, publish, signing or deployment is performed.
