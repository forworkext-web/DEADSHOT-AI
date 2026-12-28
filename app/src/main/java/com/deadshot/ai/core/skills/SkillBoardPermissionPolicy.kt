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

    fun isAllowed(boardMode: String, skillId: String): Boolean = when (boardMode.uppercase()) {
        NORMAL_BOARD -> skillId !in darkBoardOnlySkillIds
        // The caller must still verify that the skill is registered and execution-ready.
        DARK_BOARD -> true
        else -> false
    }

    fun isDarkBoardOnly(skillId: String): Boolean = skillId in darkBoardOnlySkillIds
}
