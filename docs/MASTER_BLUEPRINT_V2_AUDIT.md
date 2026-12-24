# DEADSHOT AI — Master Blueprint V2 implementation audit

**Audit date:** 2026-12-24  
**Integration branch:** `integration/deadshot-master-v2-sweep`  
**Release status:** Not ready for production installation or HOT 11S acceptance.

## Executive result

The V2 blueprint is not fully implemented. The repository contains real Android code for several bounded engines, but the advertised 42 Superpowers are not 42 independently executable production engines. The runtime catalog contains 17 specialist profiles; most are model-assisted text/planning roles. A capability name, screen or planning response is not treated as proof of execution.

This audit keeps the original source snapshot and existing PR branches intact. Work is staged on an integration branch until the complete branch passes CI. It does not merge unverified code into `main`.

## Branch and validation facts

- `main` is still the old baseline and does not contain the complete V2 candidate.
- PR #16 (`upgrade/master-blueprint-v3-qwen3-background`) contains the Qwen3-1.7B and background-work candidate.
- PR #17 (`feature/engine-registry-photo-repo-intelligence`) contains the repository-inspector, Engine Registry, local Photo Studio, Markdown and provider-routing candidate.
- The original PR #17 CI failure #349 exposed a stale profile-count assertion. A correction to 11 exposed a second stale exclusion assertion because GitHub Repository Intelligence had become the sixth integrated profile. Both assertions were corrected on the candidate branch.
- The integration branch adds further persistence and privacy changes. Those changes must pass their own CI before they are considered build-verified.
- A previous successful CI run for PR #16 proves only that exact older commit built and passed its unit tests. It does not prove the latest branch or physical-device behavior.

## Confirmed working foundations in source

| Capability | Evidence in source | Remaining boundary |
|---|---|---|
| Local Master Brain | Qwen3-1.7B Q4_K_M, pinned file size/SHA-256, resumable on-demand install, llama.cpp JNI runtime | No HOT 11S load, sustained RAM, Bengali/English quality or thermal acceptance |
| Online provider | Gemini model discovery and real Interactions API probe; encrypted key storage | Requires owner API key and live test; optional provider only |
| Provider routing | Privacy filter, local-first fallback and latency sorting | Qwen timing is now being persisted by model fingerprint; latest change is not yet CI-verified |
| Conversation history/memory | Encrypted project/history foundations and retrieval | Full ChatGPT-like streaming/edit/regenerate/stop and complete history UX still need acceptance |
| GitHub Repository Inspector | Public repository metadata/default-tree inspection and compatibility/licence signals | Read-only; not complete source, dependency, vulnerability or build audit |
| Engine Registry | Candidate manifest, version staging, SHA/ABI/dependency/permission/security/health gates | Candidate is not automatically downloaded, built, integrated or activated |
| Photo Studio | Local bounded crop, rotation, brightness, contrast, saturation, resize; output hash and Gallery export | No generative fill, object removal, restoration, segmentation, semantic layers or batch pipeline |
| Documentary timeline | Editable timeline materialization and narration alignment | Claim/rights and asset mapping remain owner-gated |
| Video rendering | Procedural Canvas motion and AVC/AAC MP4 preview/export pipeline | Not generative footage; current engine is a constrained review/export pipeline |
| Sound design | Real stereo PCM narration master, mix and peak measurements | Licensed music/ambience/SFX acquisition and LUFS/true-peak mastering incomplete |
| Research | Crossref/Europe PMC search with pending evidence and owner review | Not general-web Deep Research or automatic truth verification |
| Voice | Android platform TTS, Sherpa wake-word path, Whisper Tiny ASR path | Tiny-Swara/Mithi native inference adapters not integrated; device acceptance missing |
| Background execution | WorkManager unique work, encrypted project checkpoint, foreground progress, retry and resource policy | OS/OEM force-stop/Doze behavior and device resume require testing |
| YouTube | Google Identity OAuth and Data/Analytics API adapter, publishing approval journal | OAuth client/signing setup and real-account acceptance required; upload-session recovery and dashboard incomplete |

## V2 features that are not implemented as real engines

- **Autonomous Coding Engineer / Safe Code Execution:** no complete repository-aware inspect-edit-build-test-repair agent or isolated Android build worker is wired into the app.
- **Autonomous Engine Forge:** registry persistence exists, but no complete public/authorized repository intake → source/dependency/license/security audit → sandboxed build → artifact attestation → installation → health-check workflow exists.
- **42 executable Superpowers:** only 17 specialist profiles are present in the runtime catalog. Most are model-assisted text/planning only, not independently executable production engines.
- **Social Media Command Center:** YouTube foundation only. No complete TikTok, Instagram, Facebook/Threads, LinkedIn, X, Pinterest, Bluesky, Mastodon or Reddit account connector suite is integrated.
- **Advanced Photo AI:** no verified neural restoration, object-aware inpainting, background segmentation, generative editing or semantic layer engine.
- **Full documentary delivery:** the complete three-Shorts batch, final metadata/reference pack, validated thumbnail alternatives and final delivery package are not complete.
- **Tiny-Swara and Mithi Tiny TTS:** model assets are bundled, but bundled weights are not active voices. Android system TTS is the actual narration adapter.
- **Full animation suite:** procedural Canvas animation exists; a full Lottie/Rive authoring/render pipeline, character animation, map/chart data renderers and generative video are not complete.
- **Universal MCP/connector ecosystem:** not a complete dynamic MCP client/server and permissioned tool marketplace.
- **Device-verified release:** no current production-signed APK, install-over-existing migration proof or HOT 11S physical-device test is available.

## Integration changes staged on this branch

1. Engine candidates now retain immutable versions; active version is a separate pointer. A failed candidate must not replace the active version.
2. Engine Registry metadata and active-version pointers now have an app-private persistence adapter. Persistence errors roll back candidate/activation mutations.
3. Copyleft, source-available, commercial and unknown licences now require review rather than being automatically classified as prohibited or automatically approved. The narrow permissive allowlist is the only automatic approval path.
4. Qwen's first successful inference latency is stored locally against the pinned model SHA-256 with a 30-minute expiry. Expired or mismatched measurements are ignored. No benchmark is sent before every prompt.
5. Gemini personal-data forwarding now defaults to disabled. The Security screen contains an explicit owner opt-in. Confidential content remains local-only even with opt-in.
6. Regression tests cover Engine Registry persistence/rollback, version activation, license review and provider-cache freshness.

## Release gates before calling it Ready-to-use

- The exact integration commit passes all Android unit tests and `assembleDebug`.
- The APK payload and all bundled model/audio asset hashes verify.
- The release package ID/signing certificate is stable and install-over-existing upgrade is tested.
- Qwen3 loads and responds in Bengali and English on the Infinix HOT 11S (Android 11); sustained RAM, temperature, battery, crash/restart and unload behavior are measured.
- Wake word, Whisper, system TTS and any claimed Tiny-Swara/Mithi native voice are actually played/recognized on the phone.
- Photo edit, Gallery export, MediaCodec preview/export, permissions, Accessibility and screen capture are exercised on the phone.
- YouTube OAuth is completed using the exact Android package/signing certificate; an authorized test upload is staged Private and exact-payload approval is exercised.
- Each claimed Superpower has an actual invocation, output artifact/API receipt, independent verification and error-path test.
- No private media, credentials or model files are uploaded to cloud storage or source control.

Until these gates pass, the honest status is **implementation in progress**, not Ready-to-use.


## Qwen3 callable-tool integration update — 2026-12-24

- The sole local conversational model is Qwen3-1.7B Q4_K_M. Optional Gemini remains a separate cloud provider; it cannot issue host tool calls.
- The Qwen system prompt receives a live inventory generated from the host SkillRegistry. Only registered IDs are advertised.
- A single strict `execute_skill` envelope is parsed by the Qwen output adapter. Extra fields, unknown IDs, malformed payloads and multiple calls are rejected.
- The host checks registration, bounds instruction size, applies the task risk policy and dispatches through TaskOrchestrator. The model cannot set owner approval, permissions or risk level.
- Public GitHub repository inspection and scholarly evidence intake are PUBLIC-only tool calls; personal and confidential data is blocked from those external connectors.
- Specialist text generation uses a tool-disabled path so a text adapter cannot recursively call the same tool bridge.
- A regression test covers registered tool dispatch, unknown IDs, PUBLIC-only connectors and bounded input. Qwen parser tests cover strict single-call parsing and rejection of extra arguments/multiple calls.
- The current host registry has 17 specialist profiles (plus the local knowledge lookup skill), not 42 independently verified production Superpower engines. Tool-call readiness means callable registered adapters; it does not upgrade a text/planning adapter into a production media, coding, analytics or publishing engine.
- CI run #391 is the current integration validation for this merged head; do not treat earlier successful PR #16/#17 CI as proof for this new commit. HOT 11S physical-device acceptance remains a separate release gate.


### Final tool-registry hardening — 2026-12-24
- The 17 runtime specialist profiles break down as: 5 `INTEGRATED_NOT_DEVICE_VERIFIED`, 1 `ENGINE_INTEGRATION_IN_PROGRESS`, and 11 `MODEL_ASSISTED_TEXT_ONLY`. The local knowledge lookup skill is an additional registered host tool, giving 18 current callable registry entries.
- `Brain.health()` now returns the live callable tool inventory, ID, description and readiness. The inventory comes from registered adapters, not a static blueprint list.
- `SPECIFIED_ONLY` and `DISABLED` profiles fail closed even if a skill ID is registered accidentally. Model-assisted text adapters remain callable as text/planning functions, but are not represented as production media or device engines.
- The Chat prompt now passes only the live registry's actual IDs. For local Qwen, direct `execute_skill` calls use the host bridge. Cloud-provider planning uses the validated workflow-plan protocol; cloud output is never interpreted as a direct host command.
- Direct tool receipts are displayed as terminal results and are not re-parsed as new workflow plans or nested tool calls.
- Active app/test/CI patch review found no remaining references to the retired local-model name. The original source backup remains preserved as an immutable historical snapshot per the backup-preservation requirement.


### Public-research routing update
- Chat classifies a request as PUBLIC only when it explicitly asks for public research/lookup and contains no first-person/personal-context marker.
- Credentials or explicit local-only requests are CONFIDENTIAL; all other prompts remain PERSONAL by default.
- Public requests do not receive recent chat context or retrieved personal memory. The direct research and GitHub audit tools also independently require PUBLIC sensitivity.
- Regression tests cover public lookup, personal-context blocking, credential/local-only confidentiality and the default PERSONAL classification.


### End-to-end public-data boundary hardening
- `PublicOnlySkillPolicy` is the single host-owned allow/deny rule shared by direct Qwen tool dispatch and `WorkflowOrchestrator`.
- Both `github_repository_intelligence` and `research_verification` are denied for PERSONAL and CONFIDENTIAL tasks, even when selected inside a model-generated multi-step workflow.
- PUBLIC routing requires an explicit public research or Creator Studio request. Chat history and retrieved personal memory are omitted from PUBLIC prompts.
- Credentials, local-only instructions, email addresses, Bangladeshi mobile-number patterns, street addresses and related identity markers prevent PUBLIC classification.
- Regression tests cover direct tool restrictions, multi-step workflow restrictions, explicit Creator Studio public topics and personal-identifier blocking.
