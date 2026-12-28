package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.domain.ActionRisk

enum class TaskStatus { QUEUED, NEEDS_APPROVAL, RUNNING, SUCCEEDED, FAILED, BLOCKED }

data class BrainTask(
    val id: String,
    val instruction: String,
    val skillId: String,
    val actionKind: ActionKind = ActionKind.UNKNOWN,
    val requiresApproval: Boolean = false,
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
    val boardMode: String? = null
)

data class BrainTaskResult(
    val taskId: String,
    val status: TaskStatus,
    val message: String,
    /** Total attempts permitted only by a registered SafeRetryDeadshotSkill; defaults to one. */
    val safeRetryLimit: Int = 1,
    /** A success receipt is VERIFIED only when a trusted host skill supplies evidence. */
    val verification: ActionVerification = ActionVerification.UNVERIFIED
)

enum class DataSensitivity { PUBLIC, PERSONAL, CONFIDENTIAL }

/** One owner-approved, bounded image attached to a single in-memory request. */
data class ModelImage(val mimeType: String, val bytes: ByteArray) {
    init {
        require(mimeType == "image/jpeg") { "Only compressed JPEG images are supported." }
        require(bytes.isNotEmpty() && bytes.size <= MAX_BYTES) { "Image payload exceeds the mobile safety limit." }
    }
    companion object { const val MAX_BYTES: Int = 2 * 1024 * 1024 }
}

data class ModelFileAttachment(
    val fileName: String,
    val mimeType: String,
    val purpose: String,
    val bytes: ByteArray
) {
    init {
        require(fileName.matches(Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$"))) {
            "Document filename is invalid."
        }
        require(mimeType.matches(Regex("^[A-Za-z0-9.+-]+/[A-Za-z0-9.+-]+$"))) {
            "Document MIME type is invalid."
        }
        require(purpose in setOf("user_data", "text_recognition", "rich_layout_recognition")) {
            "DeepSeek file purpose is invalid."
        }
        val layoutDocumentMimes = setOf(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        )
        if (mimeType in layoutDocumentMimes) {
            require(purpose == "text_recognition" || purpose == "rich_layout_recognition") {
                "PDF, Word and PowerPoint files require a document-recognition purpose."
            }
        }
        require(bytes.isNotEmpty() && bytes.size <= MAX_BYTES) {
            "DeepSeek document must be between 1 byte and 16 MiB."
        }
    }

    companion object {
        const val MAX_BYTES = 16 * 1024 * 1024
    }
}

enum class ProviderMode { AUTO, LOCAL_ONLY, CLOUD_ONLY }

data class ModelRequest(
    val prompt: String,
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
    val image: ModelImage? = null,
    /** Explicit provider boundary for owner-approved local-only or cloud-only operations. */
    val providerMode: ProviderMode = ProviderMode.AUTO,
    /** Optional token callbacks used only for foreground chat streaming. */
    val onToken: ((String) -> Unit)? = null,
    val onStreamReset: (() -> Unit)? = null,
    /** Board scope carried through every local Qwen host-tool invocation. */
    val boardMode: String? = null,
    /** Pins explicit multimodal requests to one owner-selected provider. */
    val requiredProviderId: String? = null,
    /** Owner-selected document uploads; only a provider advertising file support may receive them. */
    val fileAttachments: List<ModelFileAttachment> = emptyList(),
    /** Recent DeepSeek user/assistant message JSON pairs; only the provider may append these to its request. */
    val deepSeekConversationHistory: List<String> = emptyList()
)

data class PendingSkillApproval(
    val id: String,
    val skillId: String,
    val skillName: String,
    val instruction: String,
    val actionKind: ActionKind,
    val risk: ActionRisk,
    val reason: String
)

data class ModelResponse(
    val text: String,
    val providerId: String,
    val pendingApprovals: List<PendingSkillApproval> = emptyList(),
    /** Raw assistant message JSON, including DeepSeek server_tool_calls signatures for safe follow-up turns. */
    val deepSeekAssistantMessageJson: String? = null
)

sealed class ModelRouteResult {
    data class Available(val provider: ModelProvider) : ModelRouteResult()
    data class Unavailable(val reason: String) : ModelRouteResult()
}

interface ModelProvider {
    val id: String
    val supportsPersonalData: Boolean

    /** True only when the provider can genuinely interpret attached image bytes. */
    val supportsImages: Boolean get() = false

    /** True only when the provider supports secure, explicit file uploads. */
    val supportsFiles: Boolean get() = false

    /** True only when inference stays on this Android device. */
    val isLocal: Boolean get() = false

    /** Dynamic readiness: a local provider is available only while a model is loaded. */
    val isReady: Boolean get() = true

    suspend fun generate(request: ModelRequest): Result<ModelResponse>

    /** Requests cancellation of the provider's active generation, if supported. */
    fun cancelCurrentGeneration() {}
}
