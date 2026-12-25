# DEADSHOT AI — Remaining Major Work Execution Plan

This is an execution and acceptance plan, not a claim that the listed work is complete.
The Mermaid diagrams render directly in GitHub Markdown.

## Execution order and dependencies

```mermaid
flowchart TD
    A["Shared baseline: preserve main/backups; inspect active integration branch"]
    A --> B1["Coding Engineer: OAuth, Keystore, owner-approved app dispatch"]
    A --> B2["Tiny-Swara: Bengali frontend + ONNX CPU inference adapter"]
    A --> B3["Mithi Tiny: native model/runtime compatibility + inference adapter"]
    A --> B4["Creator Studio: research → verification → script → scene mapping"]
    A --> B5["Image engines: genuine Real-ESRGAN + generative inpainting"]
    A --> B6["YouTube: OAuth + private upload + processing verification"]
    A --> B7["Existing Superpowers: execution-depth audit + real tool wiring"]
    B1 --> C1["Isolated worker dispatch, bounded repair and PR acceptance"]
    B2 --> C2["Golden phoneme/tensor/WAV fixtures; Bengali + code-mix tests"]
    B3 --> C3["Tokenizer, graph/state tensors, audio framing and WAV fixtures"]
    B4 --> C4["Visuals + one narrator + sound + timeline + 2K render + QC"]
    C4 --> C5["Owner review, rights/evidence gate, three Shorts + metadata/thumbnails"]
    B5 --> C6["Real model inference, provenance, memory and failure tests"]
    B6 --> C7["Private test upload of approved rendered artifact"]
    C5 --> D["Integrated regression and APK artifact"]
    C1 --> D
    C2 --> D
    C3 --> D
    C6 --> D
    C7 --> D
    B7 --> D
    D --> E["Physical acceptance on Infinix HOT 11S"]
```

## Work packages and completion gates

| Work package | Required implementation | Acceptance gate |
|---|---|---|
| Coding Engineer | OAuth consent/grant, least-privilege Actions permission, Keystore token lifecycle, app dispatch, isolated worker result retrieval and bounded repair loop | App dispatches only after explicit approval; worker validates immutable SHA; tests/build pass; no automatic merge or publish |
| Tiny-Swara + Mithi Tiny | Confirm actual model formats and runtime compatibility; implement model-specific Android inference adapters, asset verification and lifecycle | Both models load and synthesize through the app adapter; cancellation/error paths and memory limits tested |
| Creator Studio | Connect research, source verification, script, visual planning/generation, voice, editing/render, QC and approval | A real sample project completes end-to-end and produces a playable render plus source/asset metadata |
| Image engines | Integrate genuine Real-ESRGAN and generative inpainting runtimes; do not label EDSR or deterministic fill as equivalent | Model/runtime provenance, real inference test images, bounded memory and failure behavior |
| YouTube | OAuth consent, secure token lifecycle, resumable private upload, metadata, processing-state polling and verification | Test channel upload is private and retrievable; public publishing remains behind explicit approval |
| Existing Superpowers | Audit all currently registered engines; connect each to an executable tool/action; remove placeholder success paths | Per-engine integration test demonstrates real execution, outputs and failure handling |
| Device release | Build APK, install and test on target hardware | Infinix HOT 11S Android 11: install, startup, model loading, voice, background work, storage/RAM and crash checks pass |

## Execution rules

1. Work on feature branches and reviewable pull requests; do not overwrite `main` or source backups.
2. Do not add new Superpowers while existing registered engines remain placeholders or untested.
3. Never claim a model/runtime is integrated based only on model files being present.
4. Never claim Creator Studio or YouTube is complete without a real end-to-end acceptance run.
5. Keep device acceptance open until the APK is physically tested on the Infinix HOT 11S.
6. Report each work package as **implemented**, **CI-verified**, **end-to-end verified**, or **device-verified**. These states are not interchangeable.

## Mermaid release-state overview

```mermaid
flowchart LR
    I["Implemented"] --> C["CI verified"]
    C --> E["End-to-end verified"]
    E --> D["Device verified"]
    I -. "not enough to claim complete" .-> D
```


## GitHub App connection prerequisite

The Android device-flow client now uses GitHub App device authorization (no client
secret in the APK), polls according to GitHub's interval, handles pending/slow-down/
denial/expiry responses, and stores the resulting short-lived token through the
Android Keystore token store. The remaining app integration is the owner-facing
connection UI and build-time/public GitHub App client ID configuration.

Before dispatch is usable, the GitHub App must have Actions: write permission and
must be installed on `forworkext-web/DEADSHOT-AI`. The dispatch workflow itself
must exist on the repository default branch: GitHub's workflow-dispatch API cannot
run a workflow that exists only on an unmerged feature branch. PR #28 must therefore
be reviewed and merged before the app can dispatch its isolated workflow from
`main`; this is not an instruction to merge without review.


## Stacked PR validation

The Android CI pull-request branch filter now includes the integration branch
`work/deadshot-unified-final-2026-12-24`, so this stacked Coding Engineer PR can
receive its own Android unit-test/lint/APK validation without retargeting it to
`main` or bypassing the integration dependency.


## Coding Engineer app connection slice

The Android Security screen now provides a GitHub App client-ID field, device-code
authorization, explicit browser handoff, owner-triggered completion, encrypted token
storage, disconnect/clear, and a separate exact-SHA approval dialog before FULL
isolated validation dispatch. The device code stays in memory; the access token is
stored through Android Keystore. Dispatch is still gated by GitHub App installation,
Actions: write permission, and the sandbox workflow being present on the default
branch. No automatic merge/publish/sign/deploy action is exposed.


## Exact-SHA worker result tracking

The app-side Coding Engineer flow now has a read-only run monitor. After owner-approved
dispatch, the owner can query the fixed `coding-engine-sandbox.yml` workflow using the
same 40-character source SHA; the monitor rejects mutable refs, uses the short-lived
Keystore token, and returns queued/in-progress/completed state plus the verified
GitHub run URL. The UI does not treat HTTP 204 dispatch acceptance as build success.


The isolated workflow sets its GitHub Actions run title to include the requested
source SHA. The app monitor correlates by that explicit run title rather than
GitHub's run head_sha, because the workflow itself is dispatched on main while
checking out the requested immutable source SHA as an input.
