# DEADSHOT Live Screen Sharing

## Owner-facing experience

Live screen sharing is available in the Chat screen. The owner taps **SHARE SCREEN** and accepts Android's MediaProjection system prompt. Android shows a persistent foreground notification with a **STOP** action. The owner can stop sharing from Chat or the notification at any time.

Starting a session is an explicit Android OS permission action. The capture service is non-exported, foreground-visible and Android-permission-gated. It is not a hidden capture or remote-monitoring service.

## Changed-frame capture and local OCR

- Android MediaProjection mirrors the display into an ImageReader while the session is active.
- Capture is bounded: at most one candidate frame every two seconds, longest edge at most 1280 pixels and JPEG payload at most 2 MiB.
- `ScreenFrameChangeDetector` compares perceptual difference hashes and suppresses frames below its configured change threshold. The first usable frame and frames that cannot be fingerprinted fail open so that the pipeline does not silently stop observing.
- Only accepted changed frames are passed to the Chat screen's frame consumer. An atomic in-flight gate prevents overlapping OCR jobs; a newer frame is wiped if the previous OCR job is still running.
- Bengali and English Tesseract OCR runs on-device on an IO dispatcher. Only extracted text and OCR state are published to the local session state.
- The most recent bounded JPEG is retained in memory for explicit screen questions. Replaced frames are wiped. Stopping or failing the session clears the retained frame and OCR state.
- The screen frame itself is not persisted to conversation history, project storage or cloud requests.

## Local screen understanding

The registered local screen-understanding adapter accepts only the host-resolved reference `deadshot://live-screen`. It checks that sharing is active, that the current frame is no older than eight seconds and that the JPEG does not exceed 2 MiB.

The adapter runs Tesseract locally and sends only the extracted text to Qwen3-1.7B with `ProviderMode.LOCAL_ONLY`. The raw image is never attached to a model request. Extracted screen text is marked as untrusted data and is not treated as instructions. If no readable text is detected, the adapter reports that limitation and does not invent visual details.

During any Chat turn while screen sharing is active, the main chat request is also forced to `ProviderMode.LOCAL_ONLY`. This prevents the changed-frame OCR text from being sent through Gemini fallback. If local Qwen is unavailable, the screen-aware request fails with a local-provider limitation rather than switching to a cloud provider.

The old background `LiveScreenShareGeminiAnalyzer` and its continuous/automatic cloud visual path are retired. Gemini may still serve ordinary non-screen chat under the separately configured provider policy, but it is not used to analyze screen-share frames or OCR context.

## Explicit limits

This is a local changed-frame OCR system, not continuous semantic image understanding. It can read visible Bengali/English text when OCR succeeds; it does not reliably interpret icons, charts, photographs, diagrams, animation or other non-text content. Protected or secure Android surfaces may remain blank. A frame can be dropped while OCR is busy. Android lifecycle, battery, thermal behaviour and actual device compatibility still require acceptance on the Infinix HOT 11S / Android 11.

## Release acceptance

- [ ] Exact PR-head Android unit tests and debug APK build pass.
- [ ] User grants MediaProjection consent and sees the Android foreground notification.
- [ ] Static screens do not continuously re-run OCR; a sufficiently changed frame triggers local OCR.
- [ ] Similar/duplicate frames are suppressed and frame buffers are wiped on replacement.
- [ ] Bengali/English text is recognised locally and becomes available as chat context.
- [ ] With screen sharing active, the main chat provider route is `LOCAL_ONLY`; no Gemini request receives screen OCR context.
- [ ] The local screen-understanding adapter rejects arbitrary paths/URLs, stale frames and inactive sessions.
- [ ] Stop from Chat and notification terminates capture and clears frame/session state.
- [ ] Permission denial, service failure, app navigation and process death fail closed.
- [ ] Battery, thermal and memory behaviour are accepted on the target Infinix device.

Physical-device acceptance has not been claimed by source integration alone.
