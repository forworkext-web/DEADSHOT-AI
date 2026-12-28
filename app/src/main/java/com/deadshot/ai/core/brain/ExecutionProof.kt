package com.deadshot.ai.core.brain

import java.security.MessageDigest

/** Host-issued digest binding a successful skill result to its exact task and skill identity. */
data class ExecutionProof(
    val taskId: String,
    val skillId: String,
    val outputSha256: String,
    val issuedAtEpochMillis: Long,
    val issuer: String = ISSUER,
    val schemaVersion: Int = 1
) {
    companion object { const val ISSUER = "deadshot-host-execution-proof-v1" }
}

object ExecutionProofChecker {
    fun issue(taskId: String, skillId: String, output: String, issuedAtEpochMillis: Long = System.currentTimeMillis()): ExecutionProof {
        require(taskId.isNotBlank() && taskId.length <= 256) { "Execution proof task ID is invalid." }
        require(skillId.matches(Regex("[a-z][a-z0-9_]{2,79}"))) { "Execution proof skill ID is invalid." }
        require(output.isNotBlank() && output.length <= 256_000) { "Execution proof output is empty or too large." }
        require(issuedAtEpochMillis > 0L) { "Execution proof timestamp is invalid." }
        return ExecutionProof(taskId, skillId, sha256(output), issuedAtEpochMillis)
    }

    fun verify(taskId: String, skillId: String, output: String, proof: ExecutionProof?): Boolean {
        if (proof == null || output.isBlank() || proof.schemaVersion != 1) return false
        if (proof.issuer != ExecutionProof.ISSUER || proof.taskId != taskId || proof.skillId != skillId) return false
        if (proof.issuedAtEpochMillis <= 0L || !proof.outputSha256.matches(Regex("[a-f0-9]{64}"))) return false
        return proof.outputSha256 == sha256(output)
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
