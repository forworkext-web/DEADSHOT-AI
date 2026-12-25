package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask

/** Host-only bridge used after one explicit approval for the exact four preview hashes. */
interface CreatorVideoFinalizationEngine {
    suspend fun approvePreview(projectId: String, previewSha256: String): Result<String>
    suspend fun finalizeApprovedExport(projectId: String): Result<String>
}

/** Separate-file delivery bridge; implementation must independently verify all final artifacts. */
interface CreatorDeliveryFinalizationEngine {
    val id: String
    suspend fun packageFinalized(task: BrainTask): Result<String>
}

/** Independent four-project post-render QA gate; must pass before separate-file delivery. */
interface CreatorFourVideoQualityGate {
    suspend fun auditFourVideos(
        documentaryProjectId: String,
        documentarySha256: String,
        shorts: List<Pair<String, String>>
    ): Result<String>
}
