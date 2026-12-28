# DEADSHOT Live Screen Sharing

## Owner-facing experience

Live screen sharing lives in the Chat screen. The owner taps **SHARE SCREEN** and accepts Android's MediaProjection system prompt. Android shows a persistent foreground notification with a **STOP** action. The owner can stop sharing from Chat or the notification at any time.

The old One Shot Vision Card and one-frame capture service have been removed. Chat uses the live session instead. Starting a session requires Android's MediaProjection system prompt; no separate in-app visual-consent checkbox is shown.

## Capture and local processing

- Android MediaProjection mirrors the display into an ImageReader while the owner-approved session is active.
- The service publishes at most one compressed frame every two seconds, capped at 1280 pixels on the longest edge and 2 MiB per JPEG.
- Only the latest JPEG is retained in process memory; each replaced frame is wiped. Stopping or failing the session clears the retained frame and session state.
- Chat samples each captured JPEG at low resolution and compares it with the last analyzed frame. Only a significant visual change triggers Bengali/English Tesseract OCR. It allows one OCR job at a time and discards frames that arrive while the previous OCR job is running; it does not queue stale frames.
- The registered Multimodal Understanding Superpower can also be invoked on demand. It uses the newest frame, rejects frames older than eight seconds, performs local OCR and passes only extracted text to the local Qwen3 Master Brain; the raw image is never attached to a model request.
- Neither the screen image nor OCR text is sent to Gemini or any other cloud provider through this screen-sharing path.
- The capture service is non-exported, foreground-visible and Android-permission-gated. It is not a hidden capture or remote-monitoring service.

## Local screen understanding

1. The owner starts sharing through Android's MediaProjection system prompt.
2. The local Qwen Master Brain may invoke only the registered `superpower_multimodal_understanding` tool with the host-resolved reference `deadshot://live-screen`.
3. The host verifies that the owner-started MediaProjection session is still active and that the newest frame is fresh.
4. Tesseract performs Bengali/English OCR on-device. Extracted screen text is treated as untrusted data, not instructions.
5. When readable text exists, only that text is sent to Qwen3 with `LOCAL_ONLY`. If no text is detected, the analyzer reports that non-text visual details are unavailable through this OCR path.
6. The copied frame is wiped after processing. Arbitrary paths, URLs and other media references are rejected.

There is no Gemini visual fallback, no cloud image request and no continuous cloud video/audio stream in this screen-sharing feature. Gemini remains available only for the app's separately configured text/provider workflows; it is not used to analyze shared-screen frames.

## Explicit limits

This path is local OCR plus local text reasoning, not general-purpose image understanding. It can read supported Bengali/English text but cannot reliably identify icons, colors, graphics or other non-text visual details. Android capture refreshes the latest in-memory frame every two seconds while sharing. A low-resolution image-difference gate triggers local OCR only when the visible screen changes significantly; the Qwen reasoning tool is invoked on demand. Protected or secure Android surfaces may remain blank. Device MediaProjection lifecycle, battery, thermal load and compatibility still require acceptance on the Infinix HOT 11S / Android 11.

## Release acceptance

- [ ] Exact PR-head Android unit tests and debug APK build pass.
- [ ] User grants MediaProjection consent and sees the Android foreground notification.
- [ ] Latest-frame capture refreshes while sharing and is cleared on stop.
- [ ] Local Bengali/English OCR updates after significant screen changes; unchanged frames do not repeatedly trigger OCR, and the Qwen reasoning tool runs only when requested.
- [ ] No screen image or OCR text is sent to Gemini or any other cloud provider.
- [ ] Stop from both Chat and notification terminates capture and clears frame/session state.
- [ ] Permission denial, service failure, app navigation and process death fail closed.
- [ ] Battery, thermal and memory behaviour accepted on the target Infinix device.
