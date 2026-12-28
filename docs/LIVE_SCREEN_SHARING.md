# DEADSHOT Live Screen Sharing

## Owner-facing experience

The owner starts screen sharing from Chat and accepts Android's MediaProjection system prompt. Android displays a persistent foreground notification with a STOP action. Sharing can be stopped from Chat or the notification.

The retired One Shot Vision Card, single-frame capture service and background Gemini Vision analyzer are not part of the active runtime. There is no continuous cloud video processing.

## Capture and changed-frame processing

- MediaProjection mirrors the display into an ImageReader while sharing is active.
- Frames are compressed to bounded JPEGs and passed through a difference-hash detector.
- Only meaningfully changed frames are retained; replaced frame bytes are wiped.
- Bengali and English Tesseract OCR runs locally.
- Extracted OCR text is supplied only to local Qwen through LOCAL_ONLY routing.
- Raw frames and OCR text are never sent to Gemini, DeepSeek, MCP servers or another cloud provider.
- Stopping sharing clears the retained frame and session state. The service is foreground-visible, non-exported and permission-gated.

## Multimodal Superpower boundary

The registered `superpower_multimodal_understanding` tool accepts only the host-resolved reference `deadshot://live-screen`. It rechecks active MediaProjection state and frame freshness, runs on-device OCR and uses local Qwen text reasoning.

This adapter reads visible text only. It does **not** identify non-text icons, objects, colours, graphics or visual layouts. If OCR finds no readable text, DEADSHOT must state that limitation rather than inventing visual details.

## Release acceptance

- [ ] Exact-head tests and Android debug APK build pass.
- [ ] MediaProjection consent and persistent foreground notification work.
- [ ] Changed-frame detection suppresses unchanged frames.
- [ ] Bengali/English OCR updates locally after screen changes.
- [ ] Local Qwen answers questions about extracted visible text.
- [ ] No raw frame or OCR text is transmitted to any cloud provider.
- [ ] Stop from Chat and notification clears the frame and session.
- [ ] Permission denial, service failure and process death fail closed.
- [ ] Battery, thermal and memory behaviour pass on Infinix HOT 11S.
