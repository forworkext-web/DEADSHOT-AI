# ULTRON-Inspired DEADSHOT Android Architecture

## Decision

Adopt useful engineering patterns from ProjectJarvisTech/ULTRON-main, but do not copy its Python/PyQt desktop implementation into the Android APK. DEADSHOT remains a Kotlin + Jetpack Compose Android application.

The reference repository separates action/tool modules, agent profiles, task planning/execution, provider adapters, persistent memory, voice, UI, and tests. DEADSHOT already has several equivalent foundations under app/src/main/java/com/deadshot/ai/core/. Strengthen those boundaries instead of creating a second parallel framework.

## Target package structure

    app/src/main/java/com/deadshot/ai/
      app/                  # Android application composition and lifecycle
      ui/
        home/               # Home, orb and mission status
        chat/               # Conversation, history and composer
        studio/             # Documentary creator screens
        settings/           # Provider, model and permissions settings
        components/         # Shared visual components and motion tokens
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
        vision/             # On-demand screen capture and visual interpretation
        device/             # Android native and Accessibility integrations
        research/           # Source intake, evidence and verification
        media/              # Timeline, audio, video and export engines
        security/           # Key storage, risk policy and audit events
      data/
        local/              # Room/SQLite data sources and migrations
        remote/             # API transport and remote DTOs
      di/                   # Dependency/composition wiring

This is a target organization, not a claim that every package already exists. Move code incrementally with imports/tests updated in the same change. Do not do a mass file move before CI is green.

## Dual-intelligence policy

1. FunctionGemma 270M is the intended on-device Master Brain for local intent classification, tool selection and structured action requests. It is not treated as a general-purpose conversational model: Google's model card says it is intended to be fine-tuned for the target function-calling task.
2. Gemini is the primary online chat/reasoning provider whenever a valid API key is connected and the request is eligible. The selected model is account-specific and must be discovered and tested with that key.
3. Offline/local requests and confidential data stay on-device. Personal data can use Gemini only after explicit owner opt-in.
4. Both brains call the same model-neutral tool registry and task executor. Neither model can grant itself permissions.
5. Sensitive device operations, account operations and publishing remain behind explicit approval.
6. No cloud fallback may widen a request's sensitivity policy. Images remain local in AUTO mode unless the owner explicitly selects a cloud route.

## FunctionGemma model and responsibility boundary

Google describes FunctionGemma as a Gemma 3 270M model tuned for function calling and local agents, not as a general-purpose dialogue model. The intended split is therefore:
- Gemini handles normal online conversation and complex reasoning.
- FunctionGemma handles local intent-to-action routing against DEADSHOT's explicitly declared tool surface.
- Offline general conversation must not be falsely represented as FunctionGemma's strength; if a separate local conversational model is later considered, it requires a separate owner decision.

A reproducible candidate GGUF was verified:
- Repository: `bartowski/google_functiongemma-270m-it-GGUF`
- File: `google_functiongemma-270m-it-Q4_K_M.gguf`
- Approximate size: 253 MB
- SHA-256: `321e83ac555d43b7d045f563413acef9e094ba26290360e656e7fd9ae6c6bb94`
- Model architecture: Gemma 3
- The GGUF card documents the FunctionGemma turn format and says the quantization was produced with llama.cpp b7429. The repository's pinned llama.cpp source is newer, but still needs an actual FunctionGemma load test on the target Android device.

FunctionGemma's native calls use markers such as `<start_function_call>`, `call:tool_name{...}`, `<escape>`, and `<end_function_call>`. DEADSHOT now has a standalone `FunctionGemmaToolCallParser` with strict single-call parsing, escaped-string argument handling, tool/argument allowlists and fail-closed rejection tests. It is not yet wired to the active local model runtime or SkillRegistry. Do not enable FunctionGemma execution until the FunctionGemma GGUF is loaded, a matching tool-schema prompt builder is connected, proposals are validated against real skill contracts, and approval/adversarial tests pass.

## Gemini model selection

- Discover the model list using the configured API key; do not assume every publicly documented model is enabled for the account.
- Present discovered models in a selectable list, including model ID and short capability description.
- Recommend the strongest accessible model for high-reasoning work, but allow the owner to select a faster or less expensive model.
- Test the selected model with a real request before reporting the provider as connected.
- Keep the API key encrypted with Android Keystore and never put it in source, logs, crash reports or the APK.
- Model availability, rate limits, pricing and regional access are account-dependent.

## ULTRON patterns to adopt

| Reference pattern | Android implementation |
|---|---|
| Agent profiles | Kotlin agent profile data and explicit capability policy |
| Task engine and task store | Persistent task queue with atomic checkpoint writes |
| Planner / executor / error handler | Plan validation, bounded execution, retry classification and recovery |
| Action/plugin loader | Typed tool registry with schema validation and readiness checks |
| Provider registry | ModelProvider adapters and account-aware Gemini discovery |
| Research plan/review/verify | Evidence ledger and claim-level verification |
| Voice provider pipeline | Independent ASR, TTS, wake-word and audio-session adapters |
| Screen awareness | Android MediaProjection/Accessibility only after user consent |
| Undo and outcome checks | Idempotency keys, action receipts, reversible-operation support |
| GUI/HUD | Compose mission status, orb state, motion and micro-interactions |

## Runtime and device constraints

- Target remains Android 11, arm64-v8a, non-root.
- Use WorkManager for deferrable persistent work; foreground services only for user-visible ongoing microphone/recording tasks.
- Keep long inference, downloads, media work and network requests off the main thread.
- Load heavyweight models on demand and enforce a memory budget; FunctionGemma should remain small and resident only when useful.
- Do not package ULTRON's PyQt6, PyAutoGUI, Playwright or desktop-only dependencies in the APK.
- Respect Android permission boundaries; do not promise unrestricted system control.

## Required verification before declaring complete

- FunctionGemma GGUF checksum, tokenizer/chat template, llama.cpp architecture support and native tool-call parsing.
- Offline tool-routing tests covering valid calls, malformed output, unknown tools, prompt injection and approval-required actions.
- Gemini model discovery with invalid key, valid key, empty model list, unsupported model and quota/network failures.
- Live Gemini request for every selectable model before it is marked connected.
- Router tests proving Gemini is preferred for eligible online chat, while confidential/local-only requests never leave the device.
- Checkpoint recovery after process death, retry limits, cancellation, pause/resume and duplicate-action protection.
- Compose UI tests for model dropdown, loading/error states, pressed/selected animations and accessibility labels.
- APK build and unit tests, followed by target-device tests on the Infinix HOT 11S (Android 11, 6 GB RAM).

## Current implementation note

The existing repository has a useful starting point: model router, local llama.cpp runtime, Gemini provider/configuration, skill registry, workflow checkpoint codec, encrypted memory, audio modules, screen-capture service and Compose home/orb. The current checked-in local runtime is still explicitly Qwen-specific. It must not be relabeled as FunctionGemma until a verified FunctionGemma GGUF, its native prompt/template path, structured tool-call parser and device tests are integrated.

The online model settings in this branch add account-specific model discovery and a real connection test. The router change makes an eligible connected cloud provider preferred in AUTO mode while retaining existing privacy filters. These changes do not, by themselves, complete the FunctionGemma migration or prove an APK build.