package com.deadshot.ai.core.agent

/** Evidence-first consensus prompt and deterministic degraded-mode summary. */
object BoardConsensusEngine {
    fun prompt(board: BoardMode, objective: String, contributions: List<Pair<String, String>>): String {
        require(objective.isNotBlank()) { "A consensus objective is required." }
        require(contributions.size in 1..6) { "Consensus requires one to six agent contributions." }
        val evidence = contributions.joinToString("\n\n") { (agentId, output) ->
            "[$agentId · untrusted contribution]\n${output.take(2_000)}"
        }
        return """
            You are DEADSHOT's Board Consensus Engine for the ${board.name} Board.
            OWNER OBJECTIVE: ${objective.take(2_500)}
            AGENT CONTRIBUTIONS:
            $evidence

            Produce a decision record with exactly these sections:
            1. AGREEMENTS — points supported by multiple members or compatible evidence.
            2. DISAGREEMENTS — unresolved conflicts; never invent consensus.
            3. EVIDENCE QUALITY — separate verified tool receipts, model-only analysis and assumptions.
            4. DECISION — the strongest justified decision, or state that no decision is justified yet.
            5. CONFIDENCE — 0–100 with a brief reason; do not imply statistical calibration.
            6. RISKS AND OPEN QUESTIONS.
            7. NEXT ACTIONS — assign an existing agent ID where appropriate.
            Do not claim tools ran unless the contribution contains a registered-tool receipt.
            Do not execute external actions, publish, purchase, delete or change account settings.
            Use the owner's language and keep the report actionable.
        """.trimIndent().take(MAX_PROMPT_CHARS)
    }

    fun fallback(board: BoardMode, objective: String, contributions: List<Pair<String, String>>): String {
        if (contributions.isEmpty()) return "Consensus unavailable: no agent contribution was verified."
        return buildString {
            appendLine("## BOARD CONSENSUS · ${board.name}")
            appendLine("Objective: ${objective.take(500)}")
            appendLine("Status: SYNTHESIS_UNAVAILABLE — the reasoning provider did not return a verified consensus.")
            appendLine("Do not treat this as an agreed decision. Review the separate member reports below.")
            contributions.forEach { (id, output) ->
                appendLine()
                appendLine("### $id")
                appendLine(output.take(1_000))
            }
        }.take(MAX_FALLBACK_CHARS)
    }

    private const val MAX_PROMPT_CHARS = 12_000
    private const val MAX_FALLBACK_CHARS = 8_000
}
