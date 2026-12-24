package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.engines.BundledMavenDependencyInventory
import com.deadshot.ai.core.engines.EngineMavenDependency
import com.deadshot.ai.core.engines.OsvDependencyScanner
import kotlinx.coroutines.CancellationException

/**
 * Qwen-callable, bounded OSV audit over the build-generated Gradle runtime
 * inventory by default. An explicit DEPENDENCIES block can be supplied for a
 * separately pinned candidate. The scanner never downloads or executes source
 * and never treats a clean response as proof that an engine is safe.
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
        val suppliedSection = SECTION.find(task.instruction)?.groupValues?.get(1)
        val (dependencies, inventorySource) = if (suppliedSection != null) {
            val lines = suppliedSection.lineSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .toList()
            require(lines.isNotEmpty() && lines.size <= OsvDependencyScanner.MAX_DEPENDENCIES) {
                "Provide 1 to ${OsvDependencyScanner.MAX_DEPENDENCIES} pinned Maven coordinates."
            }
            lines.map(EngineMavenDependency::parse) to "Explicit coordinates supplied in the owner task"
        } else {
            val inventory = bundledInventory
                ?: throw IllegalArgumentException(
                    "No DEPENDENCIES section was supplied and this runtime has no trusted Gradle inventory."
                )
            inventory.load() to "Build-generated, Gradle-resolved Android runtime dependency inventory"
        }
        val report = scanner.scan(dependencies)
        val output = buildString {
            appendLine("[ENGINE FORGE · OSV DEPENDENCY AUDIT]")
            appendLine("Inventory source: $inventorySource")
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
