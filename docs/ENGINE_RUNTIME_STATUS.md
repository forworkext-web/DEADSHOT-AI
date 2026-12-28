# DEADSHOT AI — Coding, media and runtime status

**Candidate:** `feature/provider-independent-voice-dual-boardroom-2026-12-28` · Draft PR #73  
**Release state:** Not production-ready. Exact-head CI, connected-account tests and Infinix HOT 11S / Android 11 acceptance are required.

## Coding Engineer

The Android runtime registers `CodingEngineerWorkerSkill` for bounded validation/status dispatch. It can request an owner-approved, exact-commit validation workflow and monitor the run. It does **not** yet generate a repair patch with Qwen, autonomously iterate on failures, verify a final diff and open a completed repair PR. The isolated local patch worker and GitHub Actions sandbox are foundations, not end-to-end autonomous coding.

## Photo Studio neural restoration

Photo Studio includes a user-triggered EDSR x4 (Apache-2.0) super-resolution path, pinned to one model revision and SHA-256. The model is staged into app-private storage and verified; LiteRT CPU compiles it on demand. Processing uses bounded overlapping tiles and output pixel limits. This is neural super-resolution/denoise, not generative fill, layer editing or guaranteed reconstruction of hidden detail. RAM, performance and thermal limits require target-device acceptance.

## Voice Intelligence

Offline Whisper Tiny remains the primary speech-recognition path. Android SpeechRecognizer is the foreground Talk fallback when the local ASR path is unavailable or fails; Android/system online-processing behavior may apply. Android's installed platform TextToSpeech is the only active speech-output/narration engine, with language selection, interruption and Normal/Dark prosody. Tiny-Swara and Mithi Tiny native TTS inference adapters and assets have been retired from this candidate; no separate neural TTS model is bundled. Bengali offline output depends on an offline Bengali voice installed in Android system settings.

## Gemini provider and local screen-sharing data flow

Qwen3-1.7B Q4_K_M remains the only local conversational Master Brain. AUTO tries local Qwen first; a saved and verified Gemini key enables PERSONAL and CONFIDENTIAL cloud fallback when local inference cannot complete. LOCAL_ONLY remains on-device. CLOUD_ONLY routes to the connected cloud provider. Gemini Interactions requests set `store=false`, but this does not mean the provider never processes the submitted request content. For PUBLIC requests, only explicitly public-source tool results may be returned to remote synthesis; local-file and connected-account results remain on-device. For PERSONAL/CONFIDENTIAL requests, saved and verified Gemini sensitive-cloud routing can receive bounded tool results. Do not include passwords, API tokens or production credentials unless the owner deliberately intends to send them.

Screen sharing requires the Android MediaProjection system prompt and a visible foreground session. The service refreshes a bounded latest frame in process memory; Chat's low-resolution frame-change detector triggers single-flight Tesseract Bengali/English OCR only after significant visual changes. Frames arriving while OCR is busy are discarded. When Qwen invokes the local screen-understanding tool, it OCRs a fresh frame and passes only extracted text to Qwen with LOCAL_ONLY. Neither the image nor OCR text is sent to Gemini or any other cloud provider. Capture is periodic (two-second frame interval) and OCR is change-triggered using a low-resolution image-difference gate; it cannot interpret non-text visual details. The retained frame is wiped after OCR and when sharing stops.

## Acceptance boundary

Hosted JVM tests and APK builds do not prove performance on the Infinix HOT 11S / Android 11. Provider model discovery and real API requests require a configured key and quota. Gemini routing requires tests for PUBLIC, PERSONAL, CONFIDENTIAL and LOCAL_ONLY requests, including the actual provider implementation (not just router candidate selection). Screen sharing requires MediaProjection lifecycle tests and confirmation that no image/OCR payload reaches cloud providers. Voice, model load, RAM, thermal behaviour, media rendering, process death and WorkManager recovery require physical-device acceptance.

## Model license and target-device limits

The Apache-2.0 `litert-community/EDSR-x4-LiteRT` model is pinned to revision `553600dfb6945c8ca2ef108eaf3b802788c64ee4` and SHA-256 `77fdb8655436844e94187ce6675f5c8c73ed5bf3080327d8ebe96e15da829bde`. Its tensor contract is NCHW float32 RGB input `[1,3,128,128]` and output `[1,3,512,512]`. On-device inference remains limited until HOT 11S performance and thermal profiles are measured. This is super-resolution, not generative fill.
