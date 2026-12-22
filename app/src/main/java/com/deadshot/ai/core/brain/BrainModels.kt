package com.deadshot.ai.core.brain

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.domain.ActionRisk
import java.security.MessageDigest

enum class TaskStatus { QUEUED, NEEDS_APPROVAL, RUNNING, SUCCEEDED, FAILED, BLOCKED }

data class BrainTask(
    val id: String,
    val instruction: String,
    val skillId: String,
    val actionKind: ActionKind = ActionKind.UNKNOWN,
    val requiresApproval: Boolean = false,
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
    /** Host-created receipt; TaskOrchestrator discards caller-supplied values and issues its own. */
    val ownerApproval: TaskOwnerApprovalReceipt? = null
)

/** Short-lived, in-memory proof that the owner approved this exact task instruction. */
data class TaskOwnerApprovalReceipt(
    val instructionSha256: String,
    val approvedAtEpochMillis: Long,
    val expiresAtEpochMillis: Long,
    val ownerConfirmed: Boolean
) {
    fun matches(instruction: String, nowEpochMillis: Long = System.currentTimeMillis()): Boolean =
        ownerConfirmed &&
            instructionSha256.equals(sha256(instruction), ignoreCase = true) &&
            approvedAtEpochMillis in 1L..nowEpochMillis &&
            expiresAtEpochMillis >= nowEpochMillis && expiresAtEpochMillis > approvedAtEpochMillis &&
            expiresAtEpochMillis <= approvedAtEpochMillis + MAX_AGE_MILLIS

    companion object {
        const val MAX_AGE_MILLIS = 10L * 60L * 1000L
        fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

data class BrainTaskResult(
    val taskId: String,
    val status: TaskStatus,
    val message: String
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

enum class ProviderMode { AUTO, LOCAL_ONLY, CLOUD_ONLY }

data class ModelRequest(
    val prompt: String,
    val sensitivity: DataSensitivity = DataSensitivity.PERSONAL,
    val image: ModelImage? = null,
    /** Explicit provider boundary for owner-approved local-only or cloud-only operations. */
    val providerMode: ProviderMode = ProviderMode.AUTO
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
    val pendingApprovals: List<PendingSkillApproval> = emptyList()
)

sealed class ModelRouteResult {
    data class Available(val provider: ModelProvider) : ModelRouteResult()
    data class Unavailable(val reason: String) : ModelRouteResult()
}

interface ModelProvider {
    val id: String
    val supportsPersonalData: Boolean
    val supportsImages: Boolean get() = false
    /** False for narrow tool routers that should never answer general reasoning tasks. */
    val supportsGeneralReasoning: Boolean get() = true
    val isLocal: Boolean get() = false
    val isReady: Boolean get() = true
    suspend fun generate(request: ModelRequest): Result<ModelResponse>
}
