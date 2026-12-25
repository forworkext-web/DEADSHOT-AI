# DEADSHOT AI Dual Character — Implementation Tracker

Current PR: #52
Branch: feature/dual-character-success-plan
Base: integration/master-execution-2026-12-25
Latest observed head when this tracker was authored: ce72a8631164b47625c148c92431d59d4c471048
Main branch: unchanged.

## Implemented in this increment (CI/device verification pending)

| Area | Implementation | Status |
|---|---|---|
| Voice-only switching | Bangla/English deterministic command parser, persisted Normal/Dark mode | IMPLEMENTED |
| Voice routing | Existing local wake-word + Whisper transcript path intercepts mode command before device/chat routing | IMPLEMENTED |
| Context continuity | Mode change does not reload Qwen or recreate the audio coordinator | IMPLEMENTED |
| Root theme | Compose accent colors and typography family derive from shared mode StateFlow | IMPLEMENTED |
| Orb identity | Character palette and motion profile derive from the same mode state | IMPLEMENTED |
| Voice delivery | Existing offline neural TTS output gets per-character playback speed/pitch shaping | IMPLEMENTED, listening test pending |
| Debate skill | Four bounded role-conditioned Qwen passes, all LOCAL_ONLY | IMPLEMENTED |
| Voice debate intent | Explicit two-character + debate phrase is routed to the debate skill | IMPLEMENTED |
| Durable plan | Success plan and JSON capability/agent/presentation registries committed | IMPLEMENTED |

## Verification

- Focused JVM tests added for command recognition, ambiguous command rejection, voice profile difference, orb motion and four-round local-only debate.
- PR #52 Android CI run #1197 was observed queued at the exact head above; no test/build success is claimed yet.
- Target Infinix HOT 11S / Android 11 test remains pending.
- Bengali neural voice currently uses the existing Tiny-Swara voice identity for both characters; playback pitch/rate distinguish delivery only. A separate trained Dark speaker is not yet integrated.
- Character-specific font assets are not bundled yet; current implementation uses Android Compose sans-serif/monospace families. Bengali font shaping and device readability remain to be accepted.

## Not yet implemented

- Dedicated Normal and Dark Agent rosters registered and task-routed through the existing Qwen specialist infrastructure.
- Debate pause/resume/stop voice intents and chat-history transcript persistence.
- Rich debate UI transcript and speaker-labelled live voice turn playback.
- Separate TTS speaker assets / distinct male timbres for both characters.
- Full character-specific typography assets and per-component typography refinement.
- Expanded Dark capability adapters; catalog entries must not be marked executable until a real backend tool and tests exist.
- Measured 4–5x Dark mission throughput/coverage benchmark.
- Physical device battery, thermal, latency and memory acceptance.

## Next execution order

1. Fix all CI failures on the exact PR head and rerun.
2. Add persistent debate session state and bounded pause/resume/cancel protocol.
3. Add role-specific agent profiles using existing QwenLocalSpecialistAgent and shared inference mutex; no second LLM.
4. Wire debate and agent receipts into chat history.
5. Add component-level theme and accessible Bengali font assets with license notices.
6. Add Dark-only capability adapters only after host permission and sandbox contracts are implemented.
7. Run exact-head CI and physical-device acceptance; update each status with evidence.
