# DEADSHOT Live Screen Sharing

## Owner-facing lifecycle

The owner starts screen sharing from Chat and accepts Android's MediaProjection system prompt. Android displays a persistent foreground notification with a Stop action. Sharing can be stopped from Chat or from the notification. The service is non-exported and is not a hidden/background monitoring service.

## Changed-frame capture and local analysis

- MediaProjection captures at most one frame every two seconds.
- Frames are compressed to JPEG, capped at 1280 pixels on the longest edge and 2 MiB.
- A 64-bit difference-hash gate suppresses visually similar frames. The first frame is always accepted; fingerprint failure fails open rather than silently hiding an update.
- Only the latest changed frame is retained in memory. Replaced frame bytes are wiped.
- A bounded latest-frame-wins coordinator serializes local OCR. It does not build an unbounded frame queue: if another change arrives during OCR, the older result is discarded and the newest retained frame is analysed next.
- Bengali/English Tesseract OCR runs locally. The input JPEG copy is wiped after analysis.
- OCR text is published to the active screen-share state. Voice questions about the shared screen use only a completed current OCR result and route reasoning through local Qwen with LOCAL_ONLY provider mode.
- The chat multimodal adapter also uses the local OCR engine and local-only Qwen text reasoning. Raw screen frames and OCR text are not sent to Gemini or another cloud provider.

## Gemini screen analyzer removal

The former background Gemini Vision screen-share analyzer is removed. It is not registered as a fallback and is not used for automatic frame analysis. Gemini remains an optional provider for unrelated cloud text interactions; it is not part of the screen-share analysis path.

## Privacy and cleanup

- Raw screen frames are memory-only and are never persisted to disk by the screen-share session.
- The latest retained frame is replaced and wiped when a newer changed frame arrives.
- OCR workers check that sharing remains active before publishing results. A result that completes after sharing stops cannot restore screen text.
- Stopping or failing the MediaProjection session clears the retained frame, change-detector baseline and published OCR state.
- Screen-derived voice reasoning uses CONFIDENTIAL sensitivity and LOCAL_ONLY provider mode.

## Explicit limits

This is local changed-frame OCR, not continuous cloud video streaming. OCR can read visible Bengali/English text but does not reliably identify icons, illustrations, photographs or other non-text visual details. If no readable text is detected, DEADSHOT must say so rather than claim visual understanding. Protected Android surfaces may remain inaccessible. Frame cadence, OCR latency, memory, battery and thermal behaviour still require acceptance on the Infinix HOT 11S / Android 11.

## Release acceptance

- [ ] Android MediaProjection consent is required before capture starts.
- [ ] The foreground notification exposes a working Stop action.
- [ ] Similar frames are suppressed and materially changed frames reach the local OCR coordinator.
- [ ] A newer frame arriving during OCR supersedes the older result without growing a backlog.
- [ ] Voice screen questions use completed OCR text and local-only Qwen reasoning.
- [ ] No screen frame or OCR text is sent to Gemini or another cloud provider.
- [ ] Stopping or failing sharing clears frame and OCR state.
- [ ] Permission denial, lifecycle changes and process death fail closed.
- [ ] Battery, thermal, memory and OCR latency are accepted on the target Infinix device.
