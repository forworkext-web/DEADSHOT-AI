DEADSHOT isolated media worker
==============================

Android APK size is kept lean: no FFmpeg, Blender, OpenCV, Whisper model weights, Natron, or Python runtime is bundled in the APK. Heavy work runs in this separate container. Android sends only owner-approved project files/packages over the authenticated HTTPS gateway. Tool use does not require registering for a third-party website or creating a vendor account; the worker is self-hosted by the owner.

Start on a private Linux host
-----------------------------
1. Install Docker Engine + Compose plugin, OpenSSL and curl on a Linux x86_64 host connected to the same trusted LAN/Wi-Fi as the Android phone.
2. Copy `.env.example` to `.env`; set `WORKER_DOMAIN` to the host's private LAN IP (for example `192.168.1.10`). The deployment script generates a unique random HMAC secret automatically. Never commit `.env`.
3. Run `sh deploy.sh` from `workers/media`. It generates and saves a unique HMAC secret plus a local self-signed TLS certificate, starts Redis/API/worker/Caddy, verifies the HTTPS health endpoint and prints the secret and certificate's SHA-256 fingerprint. No public DNS, domain purchase, ACME registration or vendor account is required.
4. Open DEADSHOT Settings → Media Worker Connection. Enter `https://<LAN-IP>`, the printed TLS SHA-256 fingerprint and the same HMAC secret. The app pins the exact certificate and encrypts the HMAC secret with Android Keystore.
5. Keep the phone and worker host on the same trusted LAN. If the host IP or certificate changes, update the endpoint/fingerprint and test the connection again.
6. `/v1/tools` is HMAC-authenticated; use the in-app Settings connection test rather than an unauthenticated browser.

Operations
----------
- render_timeline: full OTIO graph rendered by pinned Apache-2.0 Toucan, packaged as a ZIP containing one .otio/.json file plus referenced local media. Supports multiple video/audio tracks, nested stacks, image sequences, gaps, compositing, Toucan's bundled OpenFX generators/filters/transforms and transitions; arbitrary proprietary third-party OFX plugins are not included. Toucan produces the timeline intermediate; FFmpeg independently encodes and probes the final H.264/AAC MP4 within the 2K ceiling. The worker rejects remote media URLs, unsafe paths, excessive duration, clip count and image-sequence counts.
- transcode: FFmpeg H.264/AAC, bounded to 2K.
- denoise_audio: RNNoise stereo 48 kHz float PCM bridge, processing each channel in independent 480-sample frames.
- natron_render: headless Natron 2.5.0 rendering, installed from its pinned upstream Linux release.
- image_inspect / image_convert: OpenImageIO tools installed in the worker image.
- vmaf_compare: standalone VMAF 3.2.1 CLI, installed from a SHA-256-verified upstream release; submit a ZIP with reference.* and distorted.*.
- ocr_image: Tesseract OCR (English and Bengali language packs included).
- validate_subtitles: SRT/ASS/SSA/VTT parsing, chronological order, overlaps, empty text, control characters, media-duration bounds and a JSON QA report.
- detect_scenes: PySceneDetect.
- transcribe: whisper.cpp with a bundled multilingual Whisper Tiny model (77.7 MB, MIT licence, pinned upstream revision and SHA-256 verified); optional custom models can be mounted at `/models/custom` without an external account.
- inspect_media: MediaInfo.
- validate_timeline: OpenTimelineIO parse/structure check.
- render_blender: headless Blender frame render.

Worker toolchain
-----------------
Toucan (Apache-2.0) is pinned to source commit `8cfbaf87417d3901b6c2aeb09bacac3112aafa09`; it builds the OTIO/OpenFX compositor and plugins from source. OpenImageIO tools are a required Debian package; Natron and VMAF are installed from pinned upstream releases. The Docker image build executes real OpenImageIO inspect/convert, Tesseract OCR, bundled Whisper Tiny transcription, Blender frame rendering and a Natron 2.5 headless project. Final CI also runs full Toucan OTIO, RNNoise duration, VMAF and API-to-artifact E2E checks. No Android APK payload is added.

Security
--------
The API and worker are not internet-public by default. Keep the worker on a trusted private LAN or behind an owner-controlled VPN, restrict source IPs, do not expose Redis, use a unique random HMAC secret per worker deployment (do not reuse it across worker hosts), enforce retention/quotas and malware scanning, and rotate keys. The self-signed leaf certificate is pinned by its SHA-256 fingerprint in Android; HMAC signs timestamp, method, path and content length, while TLS protects request bodies. Job IDs and project-relative file paths are validated. Worker subprocesses use argument arrays, never a shell. Uploaded files are untrusted and should be processed on an isolated host.

Deployment and acceptance
-------------------------
Repository code and Docker Compose deployment configuration are committed. A real deployment still requires the owner to provide a Linux x86_64 host on the same trusted LAN and a unique HMAC secret. The deployment script creates a self-signed certificate and the Android app pins its fingerprint; no public DNS, domain or vendor account is needed. The host hardware and LAN reachability cannot be created from a repository-only change and must not be fabricated. CI container tests do not replace live host or physical-device acceptance.
