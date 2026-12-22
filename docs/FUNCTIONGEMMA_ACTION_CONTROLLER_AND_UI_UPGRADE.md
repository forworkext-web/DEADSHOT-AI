# DEADSHOT AI — FunctionGemma Action Controller & Premium UI Upgrade

## Objective
Make FunctionGemma 270M the single on-device action router for supported offline actions, while keeping Gemini as the optional online reasoning/research provider. The chat and voice interfaces remain the user's single control surface. FunctionGemma selects registered tools; it never executes arbitrary code or grants itself permission.

## Architecture contract
1. User text or offline speech transcription enters the existing chat screen.
2. Provider routing selects Gemini only when online, configured, and allowed by privacy policy; otherwise it selects the loaded FunctionGemma action router.
3. FunctionGemma receives a compact, generated declaration list of only registered, currently callable tools.
4. A strict parser validates exactly one tool call, exact tool name, argument schema, payload size and action policy. Unknown tools and malformed calls fail closed.
5. The TaskOrchestrator executes only a registered adapter. Routine reversible local actions may run within granted permissions; external, sensitive, destructive and unknown actions require explicit owner approval.
6. The app reports the actual adapter result and never claims success based on the model's words.
7. Online-only workflows (large research, long-form writing, cloud integrations) must be clearly marked online-required rather than represented as offline FunctionGemma capability.

## Required implementation work
- [x] Replace the catalogue-only prompt with a generated allowlist sourced from registered `FunctionCallableSkill` adapters. The live registry currently includes the local capability catalogue, offline voiceover, narration sound-design and video-preview adapters.
- [ ] Add per-tool descriptions, argument contracts, action kind, risk, online/offline availability and approval policy. Default unknown tools to blocked/approval-required.
- [x] Expand native-call parsing to the registered allowlist with exact skill-ID checks, duplicate/malformed-call rejection and per-adapter instruction limits. (The tool input remains a bounded instruction string rather than a rich per-tool JSON schema.)
- [ ] Continue wiring and testing remaining offline-capable adapters. Current callable adapters are limited to catalogue lookup, offline voiceover, narration-only sound mix and local review-preview rendering; planning-only skills are not advertised.
- [ ] Keep model output separate from execution results. Execute through TaskOrchestrator and show success only after verified adapter completion.
- [ ] Add Bengali and English intent/function-call tests, negative tests, permission tests, duplicate-registration tests and no-model/no-network fallback tests.
- [ ] Audit all registered skills and classify each as offline-ready, online-required, integration-in-progress or unavailable. Preserve existing working implementations and avoid duplicate registrations.
- [ ] Complete first-launch FunctionGemma installation UX: progress, pause/cancel, retry/resume, checksum validation, atomic install, low-storage and network error recovery.
- [ ] Remove Qwen code, model metadata, vision projector, cloud provider/settings, CI bundling steps and stale docs/tests from the full source tree, migration snapshot and overlays, without removing the shared llama.cpp runtime. Verify no Qwen references remain.
- [ ] Complete the chat and home UI redesign into a consistent premium design system: clearer navigation, readable message bubbles, tool execution/approval cards, visible online/offline state, model readiness, loading/error states, accessible touch targets and compact layouts for Android 11 phones.

## UI design direction
- Dark navy/graphite foundation with restrained cyan/violet accents; use consistent spacing, typography, rounded surfaces and subtle elevation rather than excessive glow.
- Keep the Home screen's DEADSHOT identity and voice orb, but make the primary "Chat" / "Talk" action obvious and provide clear entry points to Projects, Skills and Settings.
- Chat screen: clean conversation hierarchy, compact provider/status indicator, modern input composer, mic/send controls, and distinct but understated cards for approvals, tool activity and failures.
- Use responsive Compose layouts and avoid expensive continuous animations that can heat or slow a 6 GB Android device.
- Maintain text scaling, contrast, content descriptions and minimum touch sizes.

## Release gates
- Unit tests pass for registry, parser, approval policy, provider routing and execution.
- Android CI builds the current PR head (not an older commit); inspect all job steps and APK verification output.
- Static audit confirms Qwen is absent from root sources, migration/source-snapshot, source-overlay, CI scripts, tests and documentation.
- APK installs and launches on Android 11; FunctionGemma downloads on first launch, validates, loads and routes real supported commands.
- Test offline voice input → chat → FunctionGemma → registered adapter → verified result on the owner's device.
- Test Gemini online route, invalid key/quota fallback, confidential local-only routing, approval/decline, low storage, interrupted download and app restart.
- No merge to main until owner approves after the build and device acceptance review.

## Current status
- Home screen model-status text was corrected to show FunctionGemma instead of the obsolete Qwen label. The chat palette was aligned to the premium navy/cyan visual system; the deeper layout and interaction redesign remains pending.
- FunctionGemma now discovers four registered callable adapters at runtime: read-only capability catalogue, approval-gated offline voiceover, approval-gated narration-only sound mix and approval-gated local review-preview rendering. Other specialist profiles remain non-callable planning adapters or require further integration.
- Current limitations remain: no full per-tool argument schemas, no broad arbitrary device-control execution, no first-launch auto-download UX proof, Qwen remnants remain in legacy recovery/snapshot material and runtime migration cleanup, and the deeper premium chat/navigation redesign is incomplete.
- No current-head CI or physical Android 11 acceptance has yet been confirmed.
- The prior successful CI run was for an older commit and does not validate the current PR head.
