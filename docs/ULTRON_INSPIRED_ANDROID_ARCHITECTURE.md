# ULTRON-Inspired DEADSHOT Android Architecture

## Decision

Adopt useful engineering patterns from ProjectJarvisTech/ULTRON-main, but do not copy its Python/PyQt desktop implementation into the Android APK. DEADSHOT remains a Kotlin + Jetpack Compose Android application.

ULTRON's useful separation is: actions/tools, agent profiles, task planning/execution, provider adapters, persistent memory, voice, UI and tests. DEADSHOT already has equivalents and should extend them rather than add a second parallel framework.

## Target Android package structure

    app/src/main/java/com/deadshot/ai/
      app/                  # Android application composition and lifecycle
      ui/
        home/               # Home, orb and mission status
        chat/               # Conversation, history and composer
        studio/             # Documentary creator screens
        settings/           # Provider, model and permissions settings
        components/         # Shared Compose components and motion tokens
      core/
        brain/              # Model-neutral request/response and routing contracts
        agents/             # Agent profiles, role policy and delegation
        tasks/              # Persistent task queue, checkpoints and recovery
        tools/              # Tool schemas, discovery, invocation and result checks
        providers/
          local/            # FunctionGemma runtime adapter
          cloud/            # Gemini API adapter and model discovery
        memory/             # Encrypted conversation and project memory
        workflow/           # Durable workflows and approval gates
        audio/              # Wake word, ASR, TTS and audio session lifecycle
        vision/             # On-demand screen understanding
        device/             # Android native and Accessibility integrations
        research/           # Source intake, evidence and verification
        media/              # Timeline, audio, video and export engines
        security/           # Key storage, risk policy and audit events
      data/
        local/              # Room/SQLite data sources and migrations
        remote/             # API transport and remote DTOs
      di/                   # Dependency/composition wiring

This is the target organization, not a claim that every package already exists. Move code incrementally with imports and tests updated in the same change. Avoid bulk file moves before CI is green.

## Dual-intelligence policy

1. FunctionGemma 270M is the sole on-device Master Brain for local intent classification, function routing and structured local tool calls. It is not the general-purpose online chat model.
2. Gemini is the primary online conversation and reasoning provider when the owner has connected a valid API key and the request is eligible.
3. Gemini model availability is account-specific. Discover models using the owner's API key, recommend the strongest available candidate, and let the owner choose another available model.
4. Both brains use the same model-neutral skill/tool registry, workflow executor and approval policy. Neither model can grant itself permissions.
5. Credentials, confidential data and explicit local-only requests stay on-device. External publishing and consequential device/account actions require owner approval.
6. The online provider may not widen the request's data-sensitivity permissions. FunctionGemma remains the offline fallback.

## FunctionGemma runtime boundary and verified model asset

Google positions FunctionGemma as a Gemma 3 270M model specialized for translating natural language into function/API actions. It is an edge action router, not a replacement for a general-purpose chat model. DEADSHOT therefore uses Gemini for online conversation and FunctionGemma for local function routing/offline action intent; free-form offline answers should be treated as limited rather than advertised as Gemini-equivalent.

The pinned GGUF used by the current Android runtime is:
- Repository: `ggml-org/functiongemma-270m-it-GGUF`
- File: `functiongemma-270m-it-q8_0.gguf`
- Size: 291,557,792 bytes (about 292 MB)
- SHA-256: `83940d4dd9676710856f43523bed096164a595a96f6b34771610a03937de5270`
- Pinned Hugging Face revision: `431053ca8d1ee5a7150e27ddae4aea27b4a6c797`
- GGUF architecture: Gemma 3; Q8_0 quantization.


Current execution is intentionally constrained: `FunctionGemmaOutputAdapter` normalizes only one approved read-only `lookup_local_capabilities` call, then the strict skill parser validates it. Multiple, oversized, unknown or malformed calls are rejected. This is a safety baseline, not yet ULTRON-style unrestricted multi-tool execution. The next expansion must add typed tool contracts, risk metadata, idempotency, approval gates, and per-tool execution/result verification before exposing more actions.

## Gemini model selection and connection

- Query the Gemini models catalogue with the saved or newly entered API key.
- Filter to Gemini text-generation-capable models and show ID plus short description.
- Recommend Gemini 4 Carbon as the strongest reasoning candidate when the account actually exposes it; otherwise recommend the strongest discovered candidate.
- Keep a selectable list so the owner can choose a faster or lower-cost model.
- Run a real cloud-only test request before reporting the connection as successful.
- Keep the API key encrypted with Android Keystore; never put it in source, logs, crash reports or the APK.
- Treat quotas, pricing, model access and regional availability as account-dependent.

## ULTRON patterns to adopt

| Reference pattern | Android implementation |
|---|---|
| Agent profiles | Kotlin agent profiles with explicit capability policy |
| Task engine and task store | Persistent task queue with atomic checkpoint writes |
| Planner / executor / error handler | Plan validation, bounded execution, retry classification and recovery |
| Action/plugin loader | Typed tool registry with schema validation and readiness checks |
| Provider registry | FunctionGemma + Gemini provider adapters |
| Research plan/review/verify | Evidence ledger and claim-level verification |
| Voice provider pipeline | Independent ASR, TTS, wake-word and audio-session adapters |
| Screen awareness | Android MediaProjection/Accessibility only after user consent |
| Undo and outcome checks | Idempotency keys, action receipts and reversible-operation support |
| HUD | Compose mission status, orb state, micro-animations and accessible interactions |

## Device constraints

- Target: Infinix HOT 11S, Android 11, arm64-v8a, 6 GB RAM, non-root.
- Use WorkManager for deferrable persistent work; foreground services only for user-visible ongoing microphone/recording tasks.
- Keep inference, downloads, media work and network requests off the main thread.
- Keep FunctionGemma small and enforce RAM budgets; load other heavy components only when needed.
- Do not package ULTRON's PyQt6, PyAutoGUI, Playwright or desktop-only dependencies in the APK.
- Respect Android permission boundaries; do not promise unrestricted system control.

## Verification gates

- FunctionGemma checksum, GGUF header, tokenizer/chat template and native llama.cpp support.
- Tool-call parser tests for valid, malformed, unknown and prompt-injected calls.
- Approval-required tools must never execute without owner approval.
- Gemini model discovery tests for invalid key, valid key, empty list, unsupported model and network/quota failures.
- Live inference test for the selected Gemini model before showing Connected.
- Router tests for online Gemini priority and local FunctionGemma fallback; confidential requests never leave the device.
- Checkpoint recovery, cancellation, retry limits and duplicate-action prevention.
- Compose UI tests for model selection, loading/error states, touch feedback and accessibility labels.
- CI build/tests followed by real device acceptance on the target phone.

## Implementation status

The FunctionGemma Master Brain migration is already present on the base branch and its CI run succeeded. This upgrade adds account-aware Gemini model discovery and selection on top of that branch. The new model list and architecture document do not claim that every model is enabled for every API key; the live connection test is the final access check. Package moves remain staged to avoid destabilizing the existing APK before the next CI pass.