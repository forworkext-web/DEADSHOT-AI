package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.knowledge.LocalKnowledgeContextProvider
import com.deadshot.ai.core.domain.ActionKind

/**
 * Read-only access to DEADSHOT's bundled capability catalogue.
 * The catalogue contains module metadata, not verified world knowledge.
 */
class LocalKnowledgeLookupSkill(
    private val knowledge: LocalKnowledgeContextProvider
) : FunctionCallableSkill {
    override val functionToolContract = FunctionToolContract(
        description = "Search the on-device capability catalogue for skill names, readiness and setup instructions.",
        actionKind = ActionKind.READ_LOCAL_FILE,
        requiresApproval = false,
        maxInstructionChars = 800
    )
    override val id: String = "local_capability_catalog_search"
    override val displayName: String = "Local capability catalogue lookup"

    override suspend fun execute(task: BrainTask): Result<String> = runCatching {
        val query = task.instruction.trim().take(MAX_QUERY_CHARS)
        require(query.isNotBlank()) { "A non-empty catalogue search query is required." }
        val result = knowledge.contextFor(query)
        result.ifBlank {
            "No matching capability metadata was found. The local catalogue is not a factual knowledge base."
        }
    }

    private companion object {
        const val MAX_QUERY_CHARS = 800
    }
}
