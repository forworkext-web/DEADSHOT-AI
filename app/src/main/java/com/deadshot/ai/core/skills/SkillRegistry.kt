package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask

interface DeadshotSkill {
    val id: String
    val displayName: String

    /** Dynamic skills may declare additional host-enforced approval requirements. */
    fun requiresOwnerApproval(task: BrainTask): Boolean = false

    suspend fun execute(task: BrainTask): Result<String>
}

class SkillRegistry {
    private val skills = LinkedHashMap<String, DeadshotSkill>()

    @Synchronized
    fun register(skill: DeadshotSkill) {
        require(skill.id.isNotBlank()) { "Skill id cannot be blank." }
        require(!skills.containsKey(skill.id)) { "A skill with id '${skill.id}' is already registered." }
        skills[skill.id] = skill
    }

    @Synchronized
    fun find(id: String): DeadshotSkill? = skills[id]

    @Synchronized
    fun all(): List<DeadshotSkill> = skills.values.toList()
}
