# DEADSHOT AI — Android 11 Device Acceptance Test

**Target:** Infinix HOT 11S, Android 11, ARM64, 6 GB RAM, 128 GB storage, no root.  
**Candidate branch:** `feature/superpower-upgrade-roadmap`.  
**Baseline only:** CI run #72 passed on the parent feature commit `1556518294557c0e5db405ad3e99c5525a43bbdb` and produced a 141,758,063-byte debug APK artifact. It is not evidence for the later upgrade-branch commits. Record the fresh current-branch run and artifact before installation.  
**Purpose:** Validate the real APK on the owner's phone. A green CI run is not a physical-device pass.

> Do not call the app release-ready until this record is completed. Do not test destructive operations on real projects.

## Result labels

- **PASS:** completed exactly as described and evidence is recorded.
- **FAIL:** incorrect behavior, crash, data loss, privacy problem or failed output.
- **BLOCKED:** missing model terms, Google account setup, permission, network, API quota or unsupported feature.
- **NOT AVAILABLE:** the feature is not implemented in this APK; do not treat as a pass.
- **NOT RUN:** intentionally skipped.

Record exact messages, app version, build fingerprint and relevant logs. Never share API keys, private scripts, screen contents or account tokens in a bug report.

## A. Install and basic stability

1. Install the fresh debug APK from the current upgrade-branch CI artifact.
2. Launch DEADSHOT and confirm the app opens without crashing.
3. Visit Home/Chat, History, Studio and Security.
4. Background/foreground the app; then force-stop and relaunch it.
5. Check that project history remains intact.
6. Review Android Settings → Apps → DEADSHOT → Permissions. Grant only permissions when the related feature is intentionally started.
7. Record free storage before and after installation.

**Pass:** no launch/navigation crash, unexpected permission grant, lost history or false success state.

## B. Local FunctionGemma model lifecycle

FunctionGemma 270M IT GGUF Q4_K_M is an **offline action router**, not a general conversational/reasoning model. The pinned file is approximately 253 MB with SHA-256 `7474135cf63b5de86bd29d2feb92c644d48e9df5e1ac31550662af373c67d0fc`. It is downloaded on demand and is not bundled in the APK.

1. Confirm the app displays model name, size, required storage and current readiness.
2. Accept the Google Gemma terms in the official model flow using the owner's own account, if prompted.
3. Start the model download explicitly from the app.
4. Interrupt/cancel and retry only where the UI supports it.
5. Verify checksum validation completes before the model can be loaded.
6. Load FunctionGemma; confirm the UI shows its actual loaded state.
7. Check the registered offline tool catalogue. The documented current allowlist contains local capability-catalogue lookup, offline voiceover WAV generation, narration-only sound mixing and local review-preview rendering.
8. Test only the supported tool intents. Confirm arbitrary shell/code, unknown tool names, unregistered agents and general knowledge questions are rejected or reported unavailable.
9. Unload the model if a control exists; reload and repeat one supported action.
10. Test low storage/low RAM handling without repeatedly forcing an out-of-memory load.
11. Disable network after installation and confirm the local action route does not silently switch to cloud.

**Pass:** correct model identity and hash; no false success; only registered allowlisted adapters execute; errors are recoverable.  
**Blocked:** model terms are not accepted, or the model cannot be downloaded due to network/region/account restrictions.

## C. Gemini online provider and privacy routing

1. Configure the owner's Gemini API key in DEADSHOT → Security. Never paste the key into chat or source code.
2. Keep billing disabled; test only the account's available free quota.
3. Run a permitted public research/planning request while validated internet is active.
4. Remove/clear the key and retry; verify the UI reports the offline route and its narrower capabilities.
5. Test invalid key and quota-exhausted responses.
6. Turn off network and repeat.
7. Keep personal-data transfer disabled and verify personal/confidential prompts remain local.
8. Verify no private script, audio, screen capture or project data is silently uploaded.

**Pass:** visible provider state matches the actual route; quota/auth failures do not trigger billing or false completion; confidential requests remain local.

## D. Wake word, microphone, VAD and offline speech

1. Grant microphone permission only after an owner-started voice action.
2. Complete 20 positive “Deadshot” wake phrase attempts in a quiet room; record accepts/misses.
3. Complete 20 negative attempts using similar-sounding words and ordinary conversation; record false accepts.
4. Test short Bengali and English commands, long speech, background noise, silence, interruption and cancellation at least three times each.
5. Deny microphone permission and repeat; the app must show an error, not a false listening state.
6. Disable microphone permission from Android settings and verify listening stops.
7. Confirm no raw microphone audio is stored in ordinary project history.
8. Verify Whisper/VAD model readiness appears only after required assets pass validation.
9. Disable network after the offline model pack is installed and test offline transcription.

**Pass:** bounded capture, correct permission state, recovery after interruption, accurate readiness and no unrequested audio upload.

## E. Voice output and narrator consistency

1. Generate a short approved English narration sample.
2. Generate a short Bengali sample only where the selected engine/profile supports Bengali.
3. Check scientific names, numbers, acronyms and pronunciation corrections.
4. Generate a multi-paragraph sample and confirm one primary narrator identity remains consistent throughout.
5. Verify the produced WAV exists, is non-empty, plays correctly and has a matching manifest/hash.
6. Confirm a second voice is not introduced automatically for every chapter or topic.

**Pass:** real playable output and consistent voice. A text narration plan is not a voice artifact.

## F. Creator History and project memory

Use a disposable test project.

1. Save a project and verify it appears in History.
2. Create at least one new version and compare the version list.
3. Archive the project; confirm it leaves the active list but remains recoverable.
4. Restore it and open the correct version.
5. Soft-delete it and verify the expected deleted/archive state.
6. Recover it if the UI provides recovery.
7. Permanently delete only the disposable project after explicit confirmation.
8. Verify its project-linked text, timeline, narration, evidence, assets, previews and final files follow the documented deletion policy.
9. Create a separate project and ensure memory/results are not accidentally mixed between projects.

**Pass:** correct persisted state, version identity, project isolation and deletion audit. Never permanently delete a real documentary as a test.

## G. Research, script and Story Studio

1. Start a workflow using an owner-selected topic; verify the exact topic is retained.
2. Search scholarly metadata and confirm the source name, title, publication date and URL are real.
3. Confirm retrieved abstracts/excerpts remain provisional until reviewed.
4. Add a claim and verify its evidence/claim ID is preserved.
5. Generate a script draft and check the hook, chronology, uncertainty, source mapping and originality.
6. Confirm a text-only skill result is labelled text/planning-only, not as verified research or rendered media.
7. Verify competitor metrics are labelled with source and date; private CTR/impressions must not be invented.

**Current limitation:** Crossref/Europe PMC scholarly metadata intake is implemented; this is not a general-web research engine or automatic truth verifier.

## H. Workflow Simulation and orchestration

1. Run a dry-run simulation for a multi-step local draft plan.
2. Confirm the simulation reports step order, missing adapters, partial/text-only warnings and owner-approval gates.
3. Confirm simulation does not execute skills, write files, call account APIs or change project state.
4. Add a dependency on a missing/planning-only production adapter; confirm downstream work is blocked or marked waiting.
5. Add a publish/destructive action; confirm it is marked approval-required.
6. Execute an approved local workflow and verify progress/checkpoints are saved.
7. Close/reopen the app and resume only from verified successful checkpoints.
8. Confirm failed/unfinished steps are not silently treated as successful.

**Pass:** no side effects during simulation; real execution reports true adapter results; approval gates and checkpoint restore are respected.

## I. Timeline, visual engine, preview and export

1. Generate an approved narration and storyboard.
2. Verify each narration unit maps to the intended scene/visual beat.
3. Open the editable timeline and check order, duration, overlays, typography, transitions and voice sync.
4. Use only owner-imported assets with recorded provenance for footage/image tests.
5. Check chart/map placeholders remain visibly marked as data-required and cannot pass final export without structured verified data.
6. Render an actual owner-review MP4 preview and play it from start to end.
7. Check no accidental static-image slideshow replaces meaningful motion.
8. Verify the preview is bound to its timeline hash.
9. Make a change after approval; verify the prior approval is invalidated.
10. Test cancellation, low storage, corrupt asset, unsupported codec and process interruption.
11. Test final export only after required research/rights gates and owner approval pass. Keep output at or below 2K.

**Pass:** actual decodable MP4, correct A/V streams, scene coverage, dimensions, duration and sync report. A storyboard or generated prompt is not a video.

## J. Sound design

1. Generate the verified narration WAV manifest.
2. Run the current local sound-design stage.
3. Verify a real stereo 48 kHz PCM narration-master WAV exists and its hash/peak/RMS/clipping report is correct.
4. Verify cancellation does not publish a partial output.
5. Record clearly that this is a narration-only master.

**Not yet available:** licensed music/ambience/SFX sourcing, full multitrack soundtrack, noise repair and integrated LUFS/true-peak mastering. Do not mark these as passed.

## K. Assets and copyright

1. Import a test image/video/audio asset that the owner has permission to use.
2. Verify hash, type, metadata and source record.
3. Record the licence and attribution fields available in the asset library.
4. Test an asset with unknown or rejected rights; it must be blocked from final export.
5. Replace/delete a test asset and confirm timeline references and rights warnings update.
6. Verify generated content does not automatically receive a commercial-use licence merely because it was generated.

**Pass:** provenance/rights state is visible and uncertain or restricted assets cannot pass the release gate. This is a metadata/policy check, not legal advice or an automatic copyright clearance guarantee.

## L. YouTube OAuth, metadata and publishing

1. Configure the owner's Google Cloud OAuth Android client for application ID `com.deadshot.ai` and the exact signing certificate of this APK.
2. Connect the owner's channel through the app's Google authorization flow; never enter a Google password into DEADSHOT.
3. Confirm the connected channel identity.
4. Read channel/video/analytics data only after granting the displayed scopes.
5. Prepare metadata separately for the documentary and each Short.
6. Confirm title/description/hashtags/references match the final approved content.
7. Confirm video SHA, metadata SHA, thumbnail and visibility are bound to owner approval.
8. Test an initial **Private** upload only. Verify YouTube returns a real video ID before declaring success.
9. Do not test public/scheduled publishing until the exact visibility change receives a separate approval.
10. Test upload interruption and record whether the same resumable session is recovered.

**Current limitation:** OAuth/API adapter and encrypted publishing-job journal exist, but the complete Studio dashboard, persisted upload-session URL/offset recovery and full real-account/device acceptance remain incomplete. If recovery cannot be demonstrated, mark it BLOCKED—not PASS.

## M. Resource, battery and thermal behavior

1. Begin with a cool phone; record free storage, available RAM if surfaced, battery and current temperature if available.
2. Run chat and a short voice session.
3. Load FunctionGemma once and execute supported local actions.
4. Render a short preview; do not immediately stress-render long 2K footage.
5. Monitor battery/heat and app stability.
6. Stop if the phone overheats, Android repeatedly kills the app or storage becomes critically low.
7. Record observations after each test.

## Evidence record

| Field | Result |
|---|---|
| Device / Android build | |
| APK version / commit / CI run | |
| Available storage before / after | |
| A. Install and navigation | |
| B. FunctionGemma terms / download / SHA / load | |
| B. Allowed tool routing / unknown tool rejection | |
| C. Gemini routing / invalid key / quota / no network | |
| C. Local-only privacy routing | |
| D. Wake phrase positives / 20 | |
| D. False accepts / 20 | |
| D. Bengali / English ASR and cancellation | |
| E. Narration identity / playable WAV | |
| F. Save / version / archive / restore / delete | |
| G. Research source and claim review | |
| H. Simulation / approval / checkpoint resume | |
| I. Timeline / preview / export / media QA | |
| J. Narration mix metrics | |
| K. Asset provenance / rights gate | |
| L. OAuth / channel / private upload / recovery | |
| M. RAM / battery / thermal observations | |
| Crashes / logs / repeated defects | |
| Overall result | |

## Release gate

A crash, data loss, permission/privacy failure, false success, unverified artifact, hash mismatch or approval bypass is a **FAIL**. Missing third-party setup is **BLOCKED**. A feature absent from the APK is **NOT AVAILABLE**. Only a recorded physical-device PASS counts as acceptance.
