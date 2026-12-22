# DEADSHOT AI — Hybrid Brain and Creator Setup Status

## Current implementation target

This change is isolated on `feature/hybrid-brain-creator-skills`. It does not change `main` and does not delete or overwrite the existing Qwen3.5-2B model file.

### Brain routing

| Condition | Selected provider |
|---|---|
| Android reports validated internet, Gemini key is saved, and the request is permitted for cloud processing | Gemini `gemini-3.8-flash` first |
| Gemini request fails and a local FunctionGemma model is loaded | FunctionGemma fallback |
| No validated internet | FunctionGemma only |
| Request is confidential | Local provider only |
| Personal request and personal-data transfer is not explicitly enabled | Local provider only |
| Image request in AUTO mode | No automatic upload; FunctionGemma is text-only |

The app calls the Gemini Developer API Interactions REST endpoint `/v1beta/interactions` with `store:false`. API keys remain in the Android Keystore-backed encrypted settings store. Billing is not enabled or configured by this change.

### FunctionGemma local model pack

- Model: FunctionGemma 270M IT, GGUF Q4_K_M.
- Download: pinned Hugging Face repository commit `4a5a319daa2c9a128837167025da7a088c0ea1f0`.
- Model file: `functiongemma-270m-it-Q4_K_M.gguf`.
- Approximate download size: 253 MB.
- SHA-256: `7474135cf63b5de86bd29d2feb92c644d48e9df5e1ac31550662af373c67d0fc`.
- Model files are downloaded on demand into app-private storage. They are not embedded in the APK.
- GGUF header, file-size bounds and SHA-256 are checked before accepting the model.
- The llama.cpp runtime loads only one model at a time. Loading FunctionGemma unloads the active Qwen model from RAM, but does not delete the Qwen model file or its saved selection.

**Capability boundary:** FunctionGemma is a small function-calling model, not a general-purpose conversational/reasoning model. The live FunctionGemma registry currently exposes four callable adapters: read-only local capability-catalogue lookup, offline voiceover WAV generation, narration-only sound mixing, and local owner-review video-preview rendering. These are narrow registered operations; the other specialist profiles remain non-callable planning/text profiles or need further integration. FunctionGemma does not provide general Q&A, broad autonomous device control, general-web research, full soundtrack mastering, final video export or YouTube publishing by itself. Each additional operation needs its own allowlisted adapter, schema/policy tests, owner approval where appropriate and Android 11 validation. The exact runtime callable list is generated from `FunctionCallableSkill` registrations, not from the design catalogue.

- FunctionGemma's tool declaration is supplied through a native `developer`-role prompt path (the role required by its model card); Qwen continues using the existing `system`-role prompt path.
- The offline provider rejects general Q&A rather than passing through unsupported FunctionGemma free-form answers as factual responses. General offline chat is not enabled in this hybrid routing branch. Qwen remains separately stored and manually loadable as a recovery model, but it is not included in automatic routing.

Qwen remains available as a recovery model and can be loaded manually from Local Model Core. It is not in the default online/offline provider list.

## Creator / video-production skill audit

The current repository already registers several real local creator adapters. The entries below describe the implementation contract and source audit; they are not a claim that the target phone has passed physical testing.

| Skill | Current real operation | Remaining limitation / setup |
|---|---|---|
| Voiceover | Android platform TTS writes offline WAV narration chunks and a manifest | Test Bengali/English pronunciation, voice quality, long narration and lifecycle on Android 11 |
| Research verification | Crossref and Europe PMC scholarly metadata intake with a reviewed evidence ledger | Not a general web-search engine; claims still need review and additional trusted sources |
| Timeline materializer | Creates a saved, editable, sentence/phrase-level timeline with procedural motion and kinetic-typography treatments | Needs approved script/storyboard inputs and stronger scene-level visual assets |
| Professional video editor | Creates a real H.264/AAC review MP4 from the local procedural timeline and narration | Current review path is not a full photorealistic AI-video editor; verify output resolution, codec and sync on target device |
| Sound designer | Creates a peak-normalized narration-only PCM WAV | Full music/ambience/SFX sourcing, multitrack mix, rights checks and LUFS/true-peak mastering remain incomplete |
| YouTube API adapter | Supports account/channel/video data and publishing operations through OAuth and API client | Complete Studio dashboard, durable WorkManager upload orchestration/recovery and end-to-end account/device acceptance remain incomplete |
| Other specialist profiles | Model-assisted text/planning adapters | These are not real media engines unless a concrete adapter and verified artifact pipeline are registered |

The creator workflow should use Gemini online for substantial writing, research synthesis and multi-step planning. FunctionGemma is not suitable for those multi-step workflows. If Gemini is unavailable, the app must report the unavailable workflow stages instead of pretending that the small local action model created a documentary.

AI video generation through Omni/Veo, automated licensed-footage acquisition, full soundtrack mixing, Shorts generation, thumbnail export and final delivery packaging are separate capabilities and are not made available for free merely by saving the Gemini API key.

## Owner actions still required

1. In Google AI Studio, create a Gemini API key and save it in DEADSHOT AI → Security → Online Provider. Never paste the key into chat or source code.
2. Keep billing disabled. The Gemini API Free Tier and its quota are account/project-dependent; if the project returns a billing-required or quota error, stay on the local route rather than enabling billing.
3. In Local Model Core, download FunctionGemma (approximately 253 MB), then load it. The app checks available RAM before loading. Keep at least 1 GiB storage headroom; close other apps if the low-memory check blocks loading.
4. Before using the model, sign in to Hugging Face and accept Google's Gemma Terms of Use on the FunctionGemma model page. The APK does not accept model terms on the owner's behalf. The chosen Q4_K_M file is pinned to revision `4a5a319daa2c9a128837167025da7a088c0ea1f0`, is 253 MB, and has SHA-256 `7474135cf63b5de86bd29d2feb92c644d48e9df5e1ac31550662af373c67d0fc`.
5. Leave “Allow personal prompts to be sent to Gemini” off unless you explicitly consent to sending personal chat context to Google's cloud. Public prompts can use Gemini without this opt-in; confidential prompts remain local.
6. Physically test: (a) Wi-Fi/mobile data on, (b) network disabled, (c) Gemini API key removed/invalid, (d) Gemini quota exhausted, (e) low RAM, and (f) FunctionGemma model missing. Confirm the provider shown in the app matches the actual route.
7. For the creator pipeline, connect YouTube through the app's OAuth screen only when ready to test publishing. Provide/import footage, music and SFX only when you have rights to use them; test preview before any final export.

## Acceptance status

- Repository integration and unit tests: pending CI run.
- FunctionGemma download, local inference, developer-role prompt formatting and actual function-call quality: requires APK/runtime test.
- Gemini API call and account-specific Free Tier eligibility: requires the owner's own API key and quota.
- Android 11 / Helio G88 thermal, RAM and performance acceptance: requires physical-device testing.
- End-to-end documentary production and final delivery package: not yet accepted.
