package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.workflow.WorkflowCheckpointCodec
import com.deadshot.ai.core.workflow.WorkflowPlan
import com.deadshot.ai.core.workflow.WorkflowStepResult
import java.security.MessageDigest

/**
 * Durable mission checkpoints built on the existing Android-Keystore-backed
 * ProjectMemoryStore. The manifest is written last, so an incomplete chunk set
 * is never mistaken for a committed checkpoint.
 *
 * A step is marked RUNNING before its adapter is invoked. If the process dies
 * before the terminal result is committed, the next mission load reports that
 * exact interrupted step and refuses to replay it automatically.
 */
data class ProjectMissionCheckpoint(
    val completedSteps: List<WorkflowStepResult>,
    val inProgressStepId: String? = null
)

class ProjectMissionCheckpointStore(
    private val memory: ProjectMemoryStore
) {
    fun save(
        projectId: String,
        plan: WorkflowPlan,
        completedSteps: List<WorkflowStepResult>,
        inProgressStepId: String? = null
    ) {
        validateProjectId(projectId)
        require(inProgressStepId == null || plan.steps.any { it.id == inProgressStepId }) {
            "Interrupted mission step is not part of this plan."
        }
        require(inProgressStepId == null || completedSteps.none { it.stepId == inProgressStepId }) {
            "A completed mission step cannot also be marked as running."
        }
        val encoded = WorkflowCheckpointCodec.encode(plan, completedSteps)
        val checksum = sha256(encoded)
        val generation = checksum.take(GENERATION_CHARS)
        val prefix = missionPrefix(projectId, plan.id)
        val chunks = encoded.chunked(CHUNK_CHARS)
        require(chunks.size in 1..MAX_CHUNKS) { "Mission checkpoint exceeds its chunk budget." }

        // Write all immutable generation chunks first.
        chunks.forEachIndexed { index, chunk ->
            val text = buildString {
                appendLine("MISSION_ID=${plan.id}")
                appendLine("GENERATION=$generation")
                appendLine("INDEX=$index")
                appendLine("COUNT=${chunks.size}")
                appendLine("SHA256=$checksum")
                appendLine("IN_PROGRESS_STEP=${inProgressStepId.orEmpty()}")
                appendLine("PAYLOAD")
                append(chunk)
                append("\nEND_PAYLOAD")
            }
            memory.save(
                ProjectMemoryNote(
                    id = chunkId(prefix, generation, index),
                    projectId = projectId,
                    text = text,
                    tags = setOf(CHUNK_TAG)
                )
            )
        }

        // Commit point: update the stable manifest only after every chunk is durable.
        val manifest = buildString {
            appendLine("MISSION_ID=${plan.id}")
            appendLine("GENERATION=$generation")
            appendLine("COUNT=${chunks.size}")
            appendLine("SHA256=$checksum")
            append("IN_PROGRESS_STEP=${inProgressStepId.orEmpty()}")
        }
        memory.save(
            ProjectMemoryNote(
                id = manifestId(prefix),
                projectId = projectId,
                text = manifest,
                tags = setOf(MANIFEST_TAG)
            )
        )

        // Old generations are now unreachable and can be removed best-effort.
        runCatching {
            memory.search(projectId, "MISSION_ID=${plan.id}", setOf(CHUNK_TAG), SEARCH_LIMIT, 0)
                .filter { it.id.startsWith(prefix + "_g") && !it.id.startsWith(prefix + "_g$generation") }
                .forEach { memory.delete(projectId, it.id) }
        }
    }

    /**
     * Returns null only when this mission has never been checkpointed.
     * An orphan generation, missing/corrupt chunk, checksum mismatch, or changed
     * plan fails closed rather than silently rerunning a possibly completed write.
     */
    fun load(
        projectId: String,
        plan: WorkflowPlan,
        allowedSkillIds: Set<String>
    ): ProjectMissionCheckpoint? {
        validateProjectId(projectId)
        val prefix = missionPrefix(projectId, plan.id)
        val manifestNote = memory.search(
            projectId, "MISSION_ID=${plan.id}", setOf(MANIFEST_TAG), SEARCH_LIMIT, 0
        ).firstOrNull { it.id == manifestId(prefix) }

        if (manifestNote == null) {
            val orphaned = memory.search(
                projectId, "MISSION_ID=${plan.id}", setOf(CHUNK_TAG), SEARCH_LIMIT, 0
            ).any { it.id.startsWith(prefix + "_g") }
            require(!orphaned) {
                "An incomplete mission checkpoint exists without a committed manifest. Owner recovery is required; the mission was not restarted."
            }
            return null
        }

        val manifest = parseFields(manifestNote.text, setOf(
            "MISSION_ID", "GENERATION", "COUNT", "SHA256", "IN_PROGRESS_STEP"
        ))
        require(manifest.getValue("MISSION_ID") == plan.id) { "Mission checkpoint ID does not match the requested plan." }
        val generation = manifest.getValue("GENERATION")
        require(generation.matches(Regex("^[a-f0-9]{$GENERATION_CHARS}$"))) {
            "Mission checkpoint generation is invalid."
        }
        val count = manifest.getValue("COUNT").toIntOrNull()
            ?: throw IllegalArgumentException("Mission checkpoint chunk count is invalid.")
        require(count in 1..MAX_CHUNKS) { "Mission checkpoint chunk count is outside policy." }
        val checksum = manifest.getValue("SHA256")
        require(checksum.matches(Regex("^[a-f0-9]{64}$"))) { "Mission checkpoint checksum is invalid." }
        val inProgress = manifest.getValue("IN_PROGRESS_STEP").ifBlank { null }

        val matchingChunks = memory.search(
            projectId, "MISSION_ID=${plan.id}", setOf(CHUNK_TAG), SEARCH_LIMIT, 0
        ).filter { it.id.startsWith(prefix + "_g$generation") }
        require(matchingChunks.size == count) {
            "Mission checkpoint is missing one or more committed chunks. Owner recovery is required."
        }
        val indexed = matchingChunks.map { note ->
            val split = note.text.indexOf("\nPAYLOAD\n")
            require(split > 0) { "Mission checkpoint chunk has an invalid payload boundary." }
            val payloadStart = split + "\nPAYLOAD\n".length
            val payloadEnd = note.text.lastIndexOf("\nEND_PAYLOAD")
            require(payloadEnd >= payloadStart) { "Mission checkpoint chunk terminator is missing." }
            val fields = parseFields(note.text.substring(0, split), setOf(
                "MISSION_ID", "GENERATION", "INDEX", "COUNT", "SHA256", "IN_PROGRESS_STEP"
            ))
            require(fields.getValue("MISSION_ID") == plan.id) { "Mission checkpoint chunk belongs to a different mission." }
            require(fields.getValue("GENERATION") == generation) { "Mission checkpoint chunk generation mismatch." }
            require(fields.getValue("COUNT").toIntOrNull() == count) { "Mission checkpoint chunk count mismatch." }
            require(fields.getValue("SHA256") == checksum) { "Mission checkpoint chunk checksum metadata mismatch." }
            require(fields.getValue("IN_PROGRESS_STEP") == (inProgress ?: "")) {
                "Mission checkpoint interruption marker mismatch."
            }
            val index = fields.getValue("INDEX").toIntOrNull()
                ?: throw IllegalArgumentException("Mission checkpoint chunk index is invalid.")
            require(index in 0 until count) { "Mission checkpoint chunk index is outside policy." }
            index to note.text.substring(payloadStart, payloadEnd)
        }
        require(indexed.map { it.first }.distinct().size == count) {
            "Mission checkpoint repeats a chunk index."
        }
        val encoded = indexed.sortedBy { it.first }.joinToString("") { it.second }
        require(sha256(encoded) == checksum) { "Mission checkpoint checksum verification failed." }

        val decoded = WorkflowCheckpointCodec.decode(encoded, allowedSkillIds)
        require(decoded.plan == plan) {
            "Mission plan changed since the checkpoint was saved. It will not reuse old results."
        }
        require(inProgress == null || plan.steps.any { it.id == inProgress }) {
            "Mission checkpoint references an unknown interrupted step."
        }
        require(inProgress == null || decoded.completedSteps.none { it.stepId == inProgress }) {
            "Mission checkpoint marks a completed step as interrupted."
        }
        return ProjectMissionCheckpoint(decoded.completedSteps, inProgress)
    }

    /**
     * Explicit host-only recovery operation. The caller must first obtain owner
     * approval for replaying this exact interrupted step; it is never called by Qwen.
     */
    fun approveReplayOfInterruptedStep(
        projectId: String,
        plan: WorkflowPlan,
        allowedSkillIds: Set<String>,
        exactStepId: String
    ): ProjectMissionCheckpoint {
        val checkpoint = load(projectId, plan, allowedSkillIds)
            ?: throw IllegalStateException("No saved mission checkpoint exists.")
        require(checkpoint.inProgressStepId == exactStepId) {
            "Owner recovery approval does not match the exact interrupted step."
        }
        save(projectId, plan, checkpoint.completedSteps, inProgressStepId = null)
        return checkpoint.copy(inProgressStepId = null)
    }

    private fun parseFields(text: String, expected: Set<String>): Map<String, String> {
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        val values = linkedMapOf<String, String>()
        lines.forEach { line ->
            val separator = line.indexOf('=')
            require(separator in 1 until line.length) { "Mission checkpoint metadata line is invalid." }
            val key = line.substring(0, separator)
            val value = line.substring(separator + 1)
            require(key in expected && key !in values) { "Mission checkpoint contains an unknown or duplicate field." }
            values[key] = value
        }
        require(values.keys == expected) { "Mission checkpoint metadata is incomplete." }
        return values
    }

    private fun missionPrefix(projectId: String, workflowId: String): String =
        "mission_" + sha256("$projectId\n$workflowId").take(32)

    private fun manifestId(prefix: String): String = "${prefix}_manifest"

    private fun chunkId(prefix: String, generation: String, index: Int): String =
        "${prefix}_g${generation}_part_$index"

    private fun validateProjectId(id: String) {
        require(id.matches(Regex("^[A-Za-z0-9._-]{4,64}$"))) { "Host-selected project ID is invalid." }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private companion object {
        const val CHUNK_CHARS = 8_000
        const val MAX_CHUNKS = 6
        const val GENERATION_CHARS = 24
        const val SEARCH_LIMIT = 100
        const val CHUNK_TAG = "mission_checkpoint_chunk"
        const val MANIFEST_TAG = "mission_checkpoint_manifest"
    }
}
