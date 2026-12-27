DEADSHOT isolated media worker
==============================

Android APK size is kept lean: no FFmpeg, Blender, OpenCV, Whisper model weights, Natron, or Python runtime is bundled in the APK. Heavy work runs in this separate container. Android sends only project files/packages over the authenticated HTTPS gateway.

Start on a private Linux host
-----------------------------
1. Generate a unique random secret of at least 32 bytes. Never put it in the APK or commit it.
2. Set DEADSHOT_WORKER_SECRET in the host environment.
3. Run: docker compose -f workers/media/compose.yaml up --build -d
4. Check /health and /v1/tools through a TLS reverse proxy.
5. Enroll the same per-install key and HTTPS endpoint into AndroidKeystoreMediaWorkerConfig; never share a single fleet-wide key in a production rollout.
6. Mount Whisper GGML models at /models only when transcription is required. Model weights are not downloaded or bundled automatically.

Operations
----------
- render_timeline: OTIO timeline with local media references, packaged as a ZIP containing exactly one .otio/.json file plus referenced media. Renders H.264/AAC up to 2560x1440. One video track plus up to four audio tracks are supported, including timeline gaps and audio mixing. Multi-video compositing and transitions must be pre-rendered in Blender/Natron.
- transcode: FFmpeg H.264/AAC, bounded to 2K.
- denoise_audio: RNNoise stereo 48 kHz float PCM bridge, processing each channel in independent 480-sample frames.
- natron_render: headless Natron project rendering when Natron is available in the host image.
- image_inspect / image_convert: OpenImageIO tools when available.
- vmaf_compare: FFmpeg libvmaf filter when that build provides it.
- ocr_image: Tesseract OCR (English and Bengali language packs included).
- validate_subtitles: SRT/ASS/SSA/VTT parsing, cue timing/overlap and length checks.
- detect_scenes: PySceneDetect.
- transcribe: whisper.cpp; requires a separately mounted model.
- inspect_media: MediaInfo.
- validate_timeline: OpenTimelineIO parse/structure check.
- render_blender: headless Blender frame render.

Optional binaries
-----------------
Natron, OpenImageIO and libvmaf are installed only when packages are available in the selected Debian base repository. Their operations fail closed with a clear missing-tool error if unavailable. CI reports package/tool availability; it does not silently substitute a different renderer.

Zotero
------
The Android Zotero connector is separate from the media worker. Its API key is stored encrypted with Android Keystore. Search is read-only; creating a Zotero note requires the host owner-approval gate.

Security
--------
The API and worker are not internet-public by default. Put API behind TLS, restrict source IPs, do not expose Redis, use unique per-device credentials, enforce retention/quotas and malware scanning, and rotate keys. HMAC signs timestamp, method, path and content length; TLS protects request bodies. Job IDs and project-relative file paths are validated. Worker subprocesses use argument arrays, never a shell. Uploaded files are untrusted and should be processed on an isolated host.

Deployment and acceptance
-------------------------
Repository code and Docker Compose deployment configuration are committed, but a real deployment requires a user-controlled Linux host, DNS/TLS endpoint and secret provisioning. These are not present in the GitHub repository and must not be fabricated. A successful container build and live end-to-end acceptance must be recorded by CI/host before marking deployment complete.
