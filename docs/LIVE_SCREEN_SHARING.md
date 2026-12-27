# DEADSHOT Live Screen Sharing

## Owner-facing experience

Live screen sharing lives in the Chat screen. The owner taps **SHARE SCREEN** and accepts Android's MediaProjection system prompt. Android shows a persistent foreground notification with a **STOP** action. The owner can stop sharing from Chat or the notification at any time.

The old One Shot Vision Card and one-frame capture service have been removed. Chat uses the live session instead.

## Capture and local processing

- Android MediaProjection mirrors the display into an ImageReader while the session is active.
- The service emits at most one compressed frame every two seconds, capped at 1280 pixels on the longest edge and 2 MiB per JPEG.
- Frames are held in memory only. The most recent JPEG is replaced and the previous byte array is wiped.
- Bengali and English Tesseract OCR runs locally. Only extracted text is added to the local Qwen3 conversation context.
- The raw frame supplied to the OCR consumer is wiped after processing. Stopping sharing clears the retained frame and session consent.
- The capture service is non-exported, foreground-visible and Android-permission-gated. It is not a hidden capture or remote-monitoring service.

## Visual understanding with Gemini

Qwen3-1.7B remains the only active local Master Brain and is text-only. The owner may explicitly enable **Allow Gemini visual understanding** for the current screen-sharing session.

When enabled:
1. The local Qwen Master Brain still receives the chat turn and decides whether visual details require the Multimodal Superpower.
2. Qwen can invoke only the registered \`superpower_multimodal_understanding\` tool with the host-resolved reference \`deadshot://live-screen\`.
3. The host checks that sharing is still active and that this exact session's visual-consent flag remains enabled.
4. The analyzer obtains one latest in-memory JPEG frame and sends it to Gemini using \`CLOUD_ONLY\`, \`PERSONAL\`, and the stateless \`store=false\` Interactions request.
5. The copied frame is wiped after the request. The adapter rejects arbitrary paths, URLs and all other media references.

The UI consent is off by default and is reset when sharing stops. The provider's separate personal-data permission must also be enabled. If the owner does not enable visual consent, the screen remains local-only and Qwen uses OCR text; it must not claim to see icons, graphics or other non-text details.

## Explicit limits

This is turn-based visual inspection of the latest frame, not a continuous cloud video/audio stream. Android continues local capture and OCR while sharing; Gemini receives a single current frame only when the owner has enabled visual consent and Qwen actually invokes the specific Multimodal Superpower. Protected or secure Android surfaces may remain blank. The device's actual MediaProjection lifecycle, battery, thermal load and compatibility still require acceptance on the Infinix HOT 11S / Android 11.

## Release acceptance

- [ ] Exact PR-head Android unit tests and debug APK build pass.
- [ ] User grants MediaProjection consent and sees the Android foreground notification.
- [ ] Local Bengali/English OCR updates as the screen changes.
- [ ] With Gemini visual consent off, no screen image leaves the device.
- [ ] With explicit visual consent on, the Multimodal Superpower sends only one latest frame when invoked.
- [ ] Stop from both Chat and notification terminates capture and clears frame/consent state.
- [ ] Permission denial, service failure, app navigation and process death fail closed.
- [ ] Battery, thermal and memory behaviour accepted on the target Infinix device.
