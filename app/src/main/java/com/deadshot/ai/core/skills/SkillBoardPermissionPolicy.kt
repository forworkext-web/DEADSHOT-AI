package com.deadshot.ai.core.skills

/** Normal Board excludes Dark-only tools; Dark Board inherits shared skills plus defensive extensions. */
object SkillBoardPermissionPolicy {
    const val NORMAL_BOARD = "NORMAL"
    const val DARK_BOARD = "DARK"

    private val darkBoardOnlySkillIds = setOf(
        "defensive_threat_intelligence",
        "defensive_static_security_review",
        "defensive_incident_evidence_triage",
        "dark_capability_bridge"
    )

    private val darkBoardAllowedSkillIds = darkBoardOnlySkillIds + setOf(
        "coding_engineer_worker",
        "intelligent_data_analyst",
        "project_memory_archivist"
    )

    fun isAllowed(boardMode: String, skillId: String): Boolean = when (boardMode.uppercase()) {
        NORMAL_BOARD -> skillId !in darkBoardOnlySkillIds
        // Dark Board receives only defensive tools and explicitly shared local-analysis tools.
        // Registration and execution readiness are still checked by the host.
        DARK_BOARD -> skillId in darkBoardAllowedSkillIds
        else -> false
    }

    fun isDarkBoardOnly(skillId: String): Boolean = skillId in darkBoardOnlySkillIds
}
