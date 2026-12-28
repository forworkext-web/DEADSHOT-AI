package com.deadshot.ai.core.skills

/** Central fail-closed boundary between Normal Board tools and Dark Board evidence tools. */
object SkillBoardPermissionPolicy {
    const val NORMAL_BOARD = "NORMAL"
    const val DARK_BOARD = "DARK"

    private val darkBoardOnlySkillIds = setOf(
        "defensive_threat_intelligence",
        "defensive_static_security_review",
        "defensive_incident_evidence_triage"
    )

    fun isAllowed(boardMode: String, skillId: String): Boolean = when (boardMode) {
        NORMAL_BOARD -> skillId !in darkBoardOnlySkillIds
        DARK_BOARD -> skillId in darkBoardOnlySkillIds
        else -> false
    }

    fun isDarkBoardOnly(skillId: String): Boolean = skillId in darkBoardOnlySkillIds
}
