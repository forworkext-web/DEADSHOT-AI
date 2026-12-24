package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.engines.EngineMavenDependency
import com.deadshot.ai.core.engines.BundledMavenDependencyInventory
import com.deadshot.ai.core.engines.OsvDependencyScanner
import kotlinx.coroutines.CancellationException

/**
 * Qwen-callable, bounded OSV audit over an explicitly supplied resolved Maven
 * dependency inventory. It never downloads or executes source and never treats
 * a clean response as proof that an engine is safe.
 *
 * Input:
 * DEPENDENCIES:
 * USE_BUNDLED_GRADLE_INVENTORY
 *
 * Or provide explicit owner-reviewed group:artifact:version coordinates.
 */
class EngineForgeDependencyAuditSkill(
    private val profile: ProfessionalSkillProfile,
    private val scanner: OsvDependencyScanner = OsvDependencyScanner(),
    private val bundledInventory: BundledMavenDependencyInventory? = null
) : DeadshotSkill {
    override val id: String = profile.id
    override val displayName: String = profile.displayName

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match Engine Forge dependency audit." }
        require(task.instruction.length <= MAX_INPUT_CHARS) { "Dependency audit input is too large." }
        val section = SECTION.find(task.instruction)?.groupValues?.get(1)
            ?: throw IllegalArgumentException(
                "Use DEPENDENCIES: USE_BUNDLED_GRADLE_INVENTORY or provide explicit pinned Maven coordinates."
            )
        val lines = section.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .toList()
        val usingBundledInventory = lines.size == 1 &&
            lines.single().equals("USE_BUNDLED_GRADLE_INVENTORY", ignoreCase = true)
        val dependencies = if (usingBundledInventory) {
            requireNotNull(bundledInventory) {
                "The trusted Gradle dependency inventory is not installed in this build."
            }.load()
        } else {
            require(lines.isNotEmpty() && lines.size <= OsvDependencyScanner.MAX_DEPENDENCIES) {
                "Provide 1 to ${OsvDependencyScanner.MAX_DEPENDENCIES} pinned Maven coordinates."
            }
            lines.map(EngineMavenDependency::parse)
        }
        val report = scanner.scan(dependencies)
        val output = buildString {
            appendLine("[ENGINE FORGE · OSV DEPENDENCY AUDIT]")
            appendLine("Inventory source: ${if (usingBundledInventory) "Gradle-resolved app runtime graph (debug + release)" else "Owner-supplied pinned coordinates"}")
            appendLine("Resolved Maven dependencies queried: ${report.scannedCount}")
            appendLine("Dependencies with known OSV matches: ${report.vulnerableCount}")
            appendLine("OSV advisory IDs returned: ${report.vulnerabilityCount}")
            appendLine("Queried at: ${java.time.Instant.ofEpochMilli(report.queriedAtEpochMillis)}")
            report.findings.forEach { finding ->
                appendLine()
                appendLine("${finding.dependency.group}:${finding.dependency.artifact}:${finding.dependency.version}")
                if (finding.vulnerabilities.isEmpty()) appendLine("No matching OSV IDs returned for this exact version.")
                else finding.vulnerabilities.forEach { vuln ->
                    appendLine("- ${vuln.id} · modified ${vuln.modified ?: "not supplied"}")
                }
            }
            appendLine()
            append("Scope: OSV package-version lookup only. It does not inspect source code, transitive dependencies omitted from input, licences, malware, build scripts or runtime behaviour. A clean result is not a security certification.")
        }.take(MAX_OUTPUT_CHARS)
        Result.success(output)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private companion object {
        const val MAX_INPUT_CHARS = 16_000
        const val MAX_OUTPUT_CHARS = 12_000
        val SECTION = Regex(
            "(?is)^.*?^DEPENDENCIES:[ \\t]*\\r?\\n(.*?)(?=^[A-Z_]{2,32}:[ \\t]*|\\z)",
            setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL)
        )
    }
}
