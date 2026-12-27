DEADSHOT isolated media worker
==============================

Android APK size is kept lean: no FFmpeg, Blender, OpenCV, Whisper model weights, Natron, or Python runtime is bundled in the APK. Heavy work runs in this separate container. Android sends only owner-approved project files/packages over the authenticated HTTPS gateway. Tool use does not require registering for a third-party website or creating a vendor account; the worker is self-hosted by the owner.

Start on a private Linux host
-----------------------------
1. Generate a unique random secret of at least 32 bytes. Never put it in the APK or commit it.
2. Copy `.env.example` to `.env`; set a unique random `DEADSHOT_WORKER_SECRET`, `WORKER_DOMAIN` and `ACME_EMAIL`. Never commit `.env`. The domain must be one the owner already controls; no vendor account is needed for the worker tools themselves.
3. Point the domain's A/AAAA records to the Linux host and allow inbound TCP 80/443.
4. Run `sh deploy.sh` from `workers/media` (the GitHub file API stores text files without the executable bit). The script starts Redis/API/worker plus the optional Caddy TLS ingress and verifies HTTPS health.
5. Check /health through the TLS reverse proxy. `/v1/tools` is HMAC-authenticated and must be called from the Android Settings connection test, not from an unauthenticated browser.
6. In DEADSHOT Settings → Media Worker Connection, save the HTTPS endpoint and the same per-install HMAC secret. The app encrypts the secret with Android Keystore and performs an authenticated capability probe. Never share one fleet-wide key across production installs.
6. Mount Whisper GGML models at /models only when transcription is required. Model weights are not downloaded or bundled automatically.

Operations
----------
- render_timeline: full OTIO graph rendered by pinned Apache-2.0 Toucan, packaged as a ZIP containing one .otio/.json file plus referenced local media. Supports multiple video/audio tracks, nested stacks, image sequences, gaps, compositing, Toucan OpenFX generators/filters/transforms and transitions. Toucan produces the timeline intermediate; FFmpeg independently encodes and probes the final H.264/AAC MP4 within the 2K ceiling. The worker rejects remote media URLs, unsafe paths, excessive duration, clip count and image-sequence counts.
- transcode: FFmpeg H.264/AAC, bounded to 2K.
- denoise_audio: RNNoise stereo 48 kHz float PCM bridge, processing each channel in independent 480-sample frames.
- natron_render: headless Natron 2.5.0 rendering, installed from its pinned upstream Linux release.
- image_inspect / image_convert: OpenImageIO tools installed in the worker image.
- vmaf_compare: standalone VMAF 3.2.1 CLI, installed from a SHA-256-verified upstream release; submit a ZIP with reference.* and distorted.*.
- ocr_image: Tesseract OCR (English and Bengali language packs included).
- validate_subtitles: SRT/ASS/SSA/VTT parsing, cue timing/overlap and length checks.
- detect_scenes: PySceneDetect.
- transcribe: whisper.cpp; requires a separately mounted model.
- inspect_media: MediaInfo.
- validate_timeline: OpenTimelineIO parse/structure check.
- render_blender: headless Blender frame render.

Optional binaries
-----------------
Toucan (Apache-2.0) is pinned to source commit `8cfbaf87417d3901b6c2aeb09bacac3112aafa09`; it builds the OTIO/OpenFX compositor and plugins from source. OpenImageIO tools are a required Debian package; Natron and VMAF are installed from pinned upstream releases. CI verifies the headless Natron binary, OpenImageIO, VMAF and RNNoise smoke paths. No Android APK payload is added.

Zotero
------
The Android Zotero connector is separate from the media worker. Its API key is stored encrypted with Android Keystore. Search is read-only; creating a Zotero note requires the host owner-approval gate.

Security
--------
The API and worker are not internet-public by default. Put API behind TLS, restrict source IPs, do not expose Redis, use unique per-device credentials, enforce retention/quotas and malware scanning, and rotate keys. HMAC signs timestamp, method, path and content length; TLS protects request bodies. Job IDs and project-relative file paths are validated. Worker subprocesses use argument arrays, never a shell. Uploaded files are untrusted and should be processed on an isolated host.

Deployment and acceptance
-------------------------
Repository code and Docker Compose deployment configuration are committed. A real deployment still requires the owner to provide a Linux host, DNS/TLS endpoint and secret provisioning. Those external resources cannot be created from a repository-only change and must not be fabricated. CI container tests do not replace live host or physical-device acceptance.
