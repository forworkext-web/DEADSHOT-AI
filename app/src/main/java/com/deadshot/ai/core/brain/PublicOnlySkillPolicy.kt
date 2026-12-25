package com.deadshot.ai.core.brain

/** One host-owned privacy boundary shared by direct tool calls and workflow plans. */
object PublicOnlySkillPolicy {
    private val publicSourceSkills = setOf(
        "github_repository_intelligence",
        "research_verification",
        "github_tool_acquisition"
    )

    fun requiresPublicData(skillId: String): Boolean = skillId in publicSourceSkills

    fun allows(skillId: String, sensitivity: DataSensitivity): Boolean =
        !requiresPublicData(skillId) || sensitivity == DataSensitivity.PUBLIC
}