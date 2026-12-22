package com.deadshot.ai.core.skills

import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.domain.ActionRiskPolicy

/**
 * Explicit opt-in contract for tools that FunctionGemma may call while offline.
 * A skill is not callable merely because it appears in the specialist catalogue.
 */
data class FunctionToolContract(
    val description: String,
    val actionKind: ActionKind,
    val requiresApproval: Boolean = ActionRiskPolicy.decision(actionKind).required,
    val maxInstructionChars: Int = 4_000
) {
    init {
        require(description.isNotBlank() && description.length <= 600)
        require(maxInstructionChars in 1..12_000)
    }
}

/**
 * A real, registered adapter that can be safely invoked through FunctionGemma.
 * Complex/cloud-only/planning-only specialists must not implement this interface.
 */
interface FunctionCallableSkill : DeadshotSkill {
    val functionToolContract: FunctionToolContract
}
