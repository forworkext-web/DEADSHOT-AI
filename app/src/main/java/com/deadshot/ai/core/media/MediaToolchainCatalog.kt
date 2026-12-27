package com.deadshot.ai.core.media

/**
 * Metadata-only catalog for optional media tools.
 * No native libraries, Maven dependencies, model weights or third-party source
 * are bundled into the Android application by this catalog.
 */
enum class MediaExecutionTarget { ANDROID_EXISTING_RUNTIME, REMOTE_WORKER, EXTERNAL_API, DESKTOP_AUTHORING }
enum class MediaIntegrationState { EXISTING_RUNTIME_REUSE, CATALOGED_NOT_INSTALLED, API_CONNECTOR_ONLY, DEFERRED_PENDING_WORKER }

data class MediaToolSpec(
    val id: String,
    val role: String,
    val repositoryUrl: String?,
    val executionTarget: MediaExecutionTarget,
    val integrationState: MediaIntegrationState,
    val apkPayload: Boolean = false,
    val note: String
)

object MediaToolchainCatalog {
    val tools = listOf(
        MediaToolSpec("ffmpeg", "Core media processing and final encoding", "https://github.com/FFmpeg/FFmpeg", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "Worker build only; use a minimal LGPL-compatible build and audit codecs/filters."),
        MediaToolSpec("opentimelineio", "Timeline interchange and project structure", "https://github.com/AcademySoftwareFoundation/OpenTimelineIO", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "Timeline data model/adapters; not a renderer."),
        MediaToolSpec("blender", "3D, animation and compositing", "https://github.com/blender/blender", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "Headless worker only; never package Blender in the APK."),
        MediaToolSpec("pyscenedetect", "Shot and scene boundary detection", "https://github.com/Breakthrough/PySceneDetect", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "Install only required detector modules and FFmpeg integration."),
        MediaToolSpec("opencv", "Computer vision and tracking", "https://github.com/opencv/opencv", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "Worker-only initially; prefer existing Android ML Kit features on device."),
        MediaToolSpec("whisper_cpp", "Speech transcription worker", "https://github.com/ggml-org/whisper.cpp", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "No bundled weights; reuse existing Sherpa-ONNX ASR on Android."),
        MediaToolSpec("rnnoise", "Speech denoising", "https://github.com/xiph/rnnoise", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "Optional worker filter; benchmark against existing PCM repair first."),
        MediaToolSpec("audacity", "Desktop waveform repair and authoring", "https://github.com/audacity/audacity", MediaExecutionTarget.DESKTOP_AUTHORING, MediaIntegrationState.DEFERRED_PENDING_WORKER, note = "Do not embed desktop app; use FFmpeg/RNNoise for automated jobs."),
        MediaToolSpec("natron", "Node-based VFX compositing", "https://github.com/NatronGitHub/Natron", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "Optional worker image; defer until Blender compositor coverage is tested."),
        MediaToolSpec("subtitle_edit", "Subtitle authoring and synchronization", "https://github.com/SubtitleEdit/subtitleedit", MediaExecutionTarget.DESKTOP_AUTHORING, MediaIntegrationState.DEFERRED_PENDING_WORKER, note = "Desktop authoring tool; automate subtitles with ASR and worker muxing."),
        MediaToolSpec("tesseract", "OCR for frames and documents", "https://github.com/tesseract-ocr/tesseract", MediaExecutionTarget.ANDROID_EXISTING_RUNTIME, MediaIntegrationState.EXISTING_RUNTIME_REUSE, apkPayload = true, note = "Tesseract4Android is already declared; do not add another OCR copy."),
        MediaToolSpec("mediainfo", "Media metadata and stream validation", "https://github.com/MediaArea/MediaInfo", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "Worker-side QA; use current Android media probe for local checks."),
        MediaToolSpec("vmaf", "Perceptual video quality scoring", "https://github.com/Netflix/vmaf", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "Optional final-render QA; compute intensive."),
        MediaToolSpec("openimageio", "VFX image and texture processing", "https://github.com/AcademySoftwareFoundation/OpenImageIO", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.CATALOGED_NOT_INSTALLED, note = "Add only if a worker format/texture requirement needs it."),
        MediaToolSpec("celery_redis", "Remote worker job queue", "https://github.com/celery/celery", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.DEFERRED_PENDING_WORKER, note = "Preferred first queue if a Python worker is provisioned; Redis is broker/backend."),
        MediaToolSpec("temporal", "Durable long-running workflow orchestration", "https://github.com/temporalio/temporal", MediaExecutionTarget.REMOTE_WORKER, MediaIntegrationState.DEFERRED_PENDING_WORKER, note = "Do not deploy alongside Celery initially; reconsider only if justified."),
        MediaToolSpec("zotero", "Research library and citation management", "https://github.com/zotero/zotero", MediaExecutionTarget.DESKTOP_AUTHORING, MediaIntegrationState.DEFERRED_PENDING_WORKER, note = "Do not bundle desktop client; integrate supported exports/API if needed."),
        MediaToolSpec("crossref", "Publication metadata lookup", null, MediaExecutionTarget.EXTERNAL_API, MediaIntegrationState.API_CONNECTOR_ONLY, note = "Use public REST API; no source clone required."),
        MediaToolSpec("openalex", "Scholarly work and author metadata lookup", null, MediaExecutionTarget.EXTERNAL_API, MediaIntegrationState.API_CONNECTOR_ONLY, note = "Use public API with rate limits; no source clone required.")
    )

    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (tools.map { it.id }.distinct().size != tools.size) errors += "Duplicate media tool IDs."
        tools.forEach { tool ->
            if (!tool.id.matches(Regex("^[a-z][a-z0-9_]{2,39}$"))) errors += "Invalid tool ID: ${tool.id}"
            if (tool.role.isBlank() || tool.note.isBlank()) errors += "Missing role/note: ${tool.id}"
            if (tool.repositoryUrl != null && !tool.repositoryUrl.startsWith("https://github.com/")) errors += "Untrusted repository URL: ${tool.id}"
            if (tool.apkPayload && tool.executionTarget != MediaExecutionTarget.ANDROID_EXISTING_RUNTIME) errors += "Only existing Android runtime entries may declare APK payload: ${tool.id}"
        }
        return errors
    }

    fun apkRuntimeTools(): List<MediaToolSpec> = tools.filter { it.apkPayload }
    fun remoteWorkerTools(): List<MediaToolSpec> = tools.filter { it.executionTarget == MediaExecutionTarget.REMOTE_WORKER }
}
