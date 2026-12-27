DEADSHOT media worker
======================

This is an isolated backend service. It is not part of the Android APK and adds no Android Maven/native dependencies. The first deployment uses FFmpeg + OpenTimelineIO + Blender with Celery/Redis. Android keeps MediaCodec/MediaMuxer, Sherpa-ONNX, Tesseract4Android and WorkManager.

Start
-----
1. Set DEADSHOT_WORKER_SECRET to a random secret of at least 32 characters.
2. Run docker compose up --build -d.
3. Check GET /health and GET /v1/tools.
4. Mount a local Whisper GGML model directory at /models before using transcription. Model files are not included in this repository or image.

POST /v1/jobs and GET /v1/jobs/{task_id} require HMAC-SHA256 headers. Sign the UTF-8 string timestamp.method.path.content-length, separated by periods, using the worker secret; send the hex digest as X-Deadshot-Signature and Unix seconds as X-Deadshot-Timestamp. TLS is mandatory outside localhost. The signature binds the method, path and body length; TLS protects the body contents in transit.

Only allowlisted operations run. Uploads are capped at 2 GiB, jobs use isolated directories, subprocesses use argument arrays (never a shell), and input paths cannot escape the job directory.

Current operations
------------------
- transcode: FFmpeg H.264/AAC MP4 output, capped to 2560x1440 while preserving aspect ratio.\n- inspect_media: MediaInfo JSON probe.
- detect_scenes: PySceneDetect.
- transcribe: whisper.cpp; requires a separately supplied model mounted under /models.
- validate_timeline: OpenTimelineIO parse and structural summary.
- render_blender: render a selected frame from an uploaded .blend file.

FFmpeg and Blender are available in the worker image. The current worker does not yet materialize arbitrary OTIO timelines into final documentary videos: media-reference packaging, transition mapping, audio mixing, licensed-asset checks, final 2K rendering and VMAF acceptance remain required integration work. RNNoise is compiled as a native library but has no PCM bridge in this iteration. Natron, OpenImageIO and VMAF are optional and not installed in the lean image. Audacity and Subtitle Edit remain desktop authoring tools; the Android app does not bundle either.

Security and deployment
-----------------------
Expose the API only behind TLS and a trusted reverse proxy. Use a unique high-entropy secret, rotate it, restrict inbound network access, and mount a persistent private volume. Do not expose Redis publicly. Use a separate worker host for untrusted uploads; add malware scanning, quotas, retention policy and per-user authorization before public deployment. Do not embed a shared secret in the APK as the final production auth design; provision per-device credentials through secure enrollment.
