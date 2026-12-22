package com.deadshot.ai.core.workflow

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** A reusable skill is an editable workflow recipe, never generated executable code. */
data class ReusableSkillDefinition(
    val id: String,
    val name: String,
    val description: String,
    val steps: List<WorkflowStepSpec>
) {
    fun workflowPlan(runId: String = "skill-" + id + "-run"): WorkflowPlan =
        WorkflowPlan(runId, name, steps)
}

interface ReusableSkillDefinitionStore {
    fun get(id: String): ReusableSkillDefinition?
    fun list(): List<ReusableSkillDefinition>
    fun save(definition: ReusableSkillDefinition)
}

/** Authenticated encrypted storage for conversationally-created skill recipes. */
class EncryptedFileReusableSkillDefinitionStore(
    private val root: File,
    private val protector: CreatorProjectDataProtector
) : ReusableSkillDefinitionStore {
    init {
        if (!root.exists() && !root.mkdirs()) throw IOException("Cannot create custom skill storage.")
    }

    @Synchronized
    override fun get(id: String): ReusableSkillDefinition? {
        validateReusableSkillId(id)
        val file = File(root, id + ".skill")
        if (!file.isFile || file.length() > MAX_FILE_BYTES) return null
        return decode(String(protector.decrypt(file.readBytes()), Charsets.UTF_8))
    }

    @Synchronized
    override fun list(): List<ReusableSkillDefinition> =
        root.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "skill" && it.length() <= MAX_FILE_BYTES }
            .mapNotNull { file ->
                runCatching {
                    val definition = decode(String(protector.decrypt(file.readBytes()), Charsets.UTF_8))
                    require(file.nameWithoutExtension == definition.id) { "Custom skill filename does not match its definition." }
                    definition
                }.getOrNull()
            }
            .sortedBy { it.id }

    @Synchronized
    override fun save(definition: ReusableSkillDefinition) {
        validateReusableSkillDefinition(definition)
        val file = File(root, definition.id + ".skill")
        val temp = File.createTempFile(".skill-", ".tmp", root)
        try {
            val encrypted = protector.encrypt(encode(definition).toString().toByteArray(Charsets.UTF_8))
            require(encrypted.size <= MAX_FILE_BYTES) { "Custom skill definition exceeds the encrypted storage limit." }
            FileOutputStream(temp).use { output ->
                output.write(encrypted)
                output.fd.sync()
            }
            try {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun encode(definition: ReusableSkillDefinition) = JSONObject()
        .put("schema_version", SCHEMA_VERSION)
        .put("id", definition.id)
        .put("name", definition.name)
        .put("description", definition.description)
        .put("steps", JSONArray().also { array ->
            definition.steps.forEach { step ->
                array.put(JSONObject()
                    .put("id", step.id)
                    .put("skill_id", step.skillId)
                    .put("instruction", step.instruction)
                    .put("depends_on", JSONArray(step.dependsOn))
                    .put("action_kind", step.actionKind.name))
            }
        })

    private fun decode(raw: String): ReusableSkillDefinition {
        require(raw.isNotBlank() && raw.length <= MAX_FILE_BYTES) { "Custom skill file is empty or too large." }
        val json = JSONObject(raw)
        require(keys(json) == setOf("schema_version", "id", "name", "description", "steps")) {
            "Custom skill contains unsupported fields."
        }
        require(json.optInt("schema_version", -1) == SCHEMA_VERSION) { "Custom skill version is unsupported." }
        val array = json.getJSONArray("steps")
        val steps = (0 until array.length()).map { index ->
            val item = array.optJSONObject(index) ?: throw IllegalArgumentException("Invalid custom skill step " + index + ".")
            require(keys(item) == setOf("id", "skill_id", "instruction", "depends_on", "action_kind")) {
                "Custom skill step contains unsupported fields."
            }
            val dependencyArray = item.getJSONArray("depends_on")
            val dependencies = (0 until dependencyArray.length()).map { dependencyArray.getString(it) }
            val action = runCatching { ActionKind.valueOf(item.getString("action_kind")) }
                .getOrElse { throw IllegalArgumentException("Unsupported custom skill action kind.") }
            WorkflowStepSpec(item.getString("id"), item.getString("skill_id"), item.getString("instruction"), dependencies, action)
        }
        return ReusableSkillDefinition(
            json.getString("id"), json.getString("name"), json.getString("description"), steps
        ).also(::validateReusableSkillDefinition)
    }

    private fun keys(json: JSONObject): Set<String> {
        val result = mutableSetOf<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) result += iterator.next()
        return result
    }

    private companion object {
        const val SCHEMA_VERSION = 1
        const val MAX_FILE_BYTES = 1_100_000L
    }
}

/**
 * Parses a model-proposed skill recipe from the ongoing conversation. The JSON
 * can reference registered skill IDs and declared ActionKind values only.
 * Extra keys (including code and shell payloads) are rejected.
 */
object ReusableSkillDefinitionParser {
    const val START = "<DEADSHOT_SKILL_DEFINITION>"
    const val END = "</DEADSHOT_SKILL_DEFINITION>"
    private const val MAX_JSON_CHARS = 1_000_000

    fun parse(raw: String, availableSkillIds: Set<String>): ReusableSkillDefinition {
        val start = raw.indexOf(START)
        val end = raw.indexOf(END)
        require(start >= 0 && end > start && raw.indexOf(START, start + START.length) < 0 &&
            raw.indexOf(END, end + END.length) < 0) {
            "A single complete DEADSHOT_SKILL_DEFINITION block is required."
        }
        val payload = raw.substring(start + START.length, end).trim()
        require(payload.isNotBlank() && payload.length <= MAX_JSON_CHARS) {
            "Skill definition is empty or exceeds the one-megabyte proposal limit."
        }
        val json = JSONObject(payload)
        require(keys(json) == setOf("id", "name", "description", "steps")) {
            "Skill definition contains unsupported or missing top-level fields."
        }
        val id = json.getString("id").trim()
        val name = json.getString("name").trim()
        val description = json.getString("description").trim()
        val array = json.getJSONArray("steps")
        require(array.length() > 0) { "A reusable skill must contain at least one step." }
        val steps = (0 until array.length()).map { index ->
            val item = array.optJSONObject(index) ?: throw IllegalArgumentException("Skill step " + index + " is not an object.")
            require(keys(item) == setOf("id", "skill_id", "instruction", "depends_on", "action_kind")) {
                "Skill step " + index + " contains unsupported or missing fields."
            }
            val stepId = item.getString("id").trim()
            val skillId = item.getString("skill_id").trim()
            require(skillId in availableSkillIds) {
                "Skill step " + stepId + " references an unavailable or unregistered engine: " + skillId + "."
            }
            val dependenciesJson = item.getJSONArray("depends_on")
            val dependencies = (0 until dependenciesJson.length()).map { dependenciesJson.getString(it).trim() }
            val action = runCatching { ActionKind.valueOf(item.getString("action_kind")) }
                .getOrElse { throw IllegalArgumentException("Skill step " + stepId + " has an unsupported action kind.") }
            WorkflowStepSpec(stepId, skillId, item.getString("instruction").trim(), dependencies, action)
        }
        return ReusableSkillDefinition(id, name, description, steps).also(::validateReusableSkillDefinition)
    }

    private fun keys(json: JSONObject): Set<String> {
        val result = mutableSetOf<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) result += iterator.next()
        return result
    }
}

private fun validateReusableSkillId(id: String) {
    require(id.matches(Regex("[a-z][a-z0-9_-]{2,39}"))) {
        "Custom skill ID must be 3–40 lowercase letters, digits, underscores or hyphens."
    }
}

private fun validateReusableSkillDefinition(definition: ReusableSkillDefinition) {
    validateReusableSkillId(definition.id)
    require(definition.name.isNotBlank() && definition.name.length <= 100) { "Custom skill name is invalid." }
    require(definition.description.isNotBlank() && definition.description.length <= 2_000) { "Custom skill description is invalid." }
    require(definition.steps.isNotEmpty()) { "A reusable skill must contain at least one step." }
    val ids = definition.steps.map { it.id }
    require(ids.all { it.matches(Regex("[A-Za-z0-9._-]{1,64}")) }) { "A custom skill step ID is invalid." }
    require(ids.size == ids.toSet().size) { "Custom skill contains duplicate step IDs." }
    definition.steps.forEach { step ->
        require(step.skillId.isNotBlank()) { "Custom skill step has no engine ID." }
        require(step.instruction.isNotBlank() && step.instruction.length <= 6_000) {
            "Custom skill step instruction is empty or too long."
        }
        require(step.dependsOn.distinct().size == step.dependsOn.size) { "Custom skill step repeats a dependency." }
        require(step.dependsOn.all { it in ids && it != step.id }) { "Custom skill step has an unknown or self dependency." }
    }
    val completed = mutableSetOf<String>()
    val remaining = definition.steps.toMutableList()
    while (remaining.isNotEmpty()) {
        val ready = remaining.filter { step -> step.dependsOn.all { it in completed } }
        require(ready.isNotEmpty()) { "Custom skill workflow contains a dependency cycle." }
        ready.forEach { completed += it.id; remaining.remove(it) }
    }
}

data class SkillWorkshopPreview(
    val definition: ReusableSkillDefinition,
    val simulation: WorkflowSimulationResult
)

/**
 * Conversation-facing workshop: update a draft after each spoken/text turn,
 * simulate it, then save and activate only after explicit owner confirmation.
 */
class ConversationalSkillWorkshop(
    private val registry: SkillRegistry,
    private val workflow: WorkflowOrchestrator,
    private val store: ReusableSkillDefinitionStore,
    private val availableSkillIds: () -> Set<String>
) {
    private val drafts = LinkedHashMap<String, ReusableSkillDefinition>()

    @Synchronized
    fun acceptConversationProposal(rawModelOutput: String): ReusableSkillDefinition {
        val definition = ReusableSkillDefinitionParser.parse(rawModelOutput, availableSkillIds())
        val runtimeId = runtimeSkillId(definition.id)
        require(registry.find(runtimeId) == null || drafts.containsKey(definition.id)) {
            "A skill with this ID already exists. Choose a new ID or edit its draft."
        }
        drafts[definition.id] = definition
        return definition
    }

    @Synchronized
    fun draft(id: String): ReusableSkillDefinition? = drafts[id]

    @Synchronized
    fun discardDraft(id: String): Boolean = drafts.remove(id) != null

    @Synchronized
    fun preview(id: String): SkillWorkshopPreview {
        val definition = drafts[id] ?: throw IllegalArgumentException("No active skill draft exists for " + id + ".")
        return SkillWorkshopPreview(definition, workflow.simulate(definition.workflowPlan("skill-" + id + "-preview")))
    }

    @Synchronized
    fun saveAndActivate(id: String, ownerConfirmed: Boolean): ReusableSkillDefinition {
        require(ownerConfirmed) { "Explicit owner confirmation is required before saving and activating a custom skill." }
        val definition = drafts[id] ?: throw IllegalArgumentException("No active skill draft exists for " + id + ".")
        val available = availableSkillIds()
        require(definition.steps.all { it.skillId in available }) {
            "A referenced engine is no longer registered; refresh the skill draft before saving."
        }
        val preview = workflow.simulate(definition.workflowPlan("skill-" + id + "-check"))
        require(preview.validPlan && preview.canStart && !preview.requiresApproval) {
            "A reusable skill must contain only non-sensitive actions. Run sensitive account or external actions as a direct workflow so each step receives its own fresh owner approval. Blockers: " + preview.blockers.joinToString("; ")
        }
        val runtimeId = runtimeSkillId(id)
        require(registry.find(runtimeId) == null) { "A skill with this ID is already active." }
        store.save(definition)
        registry.register(ReusableWorkflowSkill(definition, workflow))
        drafts.remove(id)
        return definition
    }

    /** Rehydrates only encrypted, structurally valid recipes whose engines still exist. */
    @Synchronized
    fun loadSavedSkills(): Int {
        var loaded = 0
        val available = availableSkillIds()
        store.list().forEach { definition ->
            val runtimeId = runtimeSkillId(definition.id)
            if (registry.find(runtimeId) != null || definition.steps.any { it.skillId !in available }) return@forEach
            val preflight = runCatching {
                workflow.simulate(definition.workflowPlan("skill-" + definition.id + "-load"))
            }.getOrNull()
            if (preflight?.validPlan == true && preflight.canStart && !preflight.requiresApproval) {
                registry.register(ReusableWorkflowSkill(definition, workflow))
                loaded++
            }
        }
        return loaded
    }

    @Synchronized
    fun savedSkills(): List<ReusableSkillDefinition> = store.list()

    private fun runtimeSkillId(id: String): String = "custom_" + id
}

private class ReusableWorkflowSkill(
    private val definition: ReusableSkillDefinition,
    private val workflow: WorkflowOrchestrator
) : DeadshotSkill {
    override val id: String = "custom_" + definition.id
    override val displayName: String = definition.name

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task was routed to the wrong custom skill." }
        val preflight = workflow.simulate(definition.workflowPlan("skill-" + definition.id + "-run-check"))
        require(preflight.validPlan && preflight.canStart && !preflight.requiresApproval) {
            "Saved custom skill contains a blocked or sensitive action. Run that action as a direct workflow with its own approval."
        }
        val result = workflow.execute(
            plan = definition.workflowPlan("skill-" + definition.id + "-" + task.id.take(12)),
            sensitivity = task.sensitivity
        )
        if (result.status == WorkflowStatus.COMPLETED ||
            result.status == WorkflowStatus.COMPLETED_WITH_TEXT_ONLY_STEPS
        ) {
            Result.success(result.summary() + "\n" + result.steps.joinToString("\n") {
                it.stepId + " [" + it.status + "]: " + it.message.take(1_000)
            })
        } else {
            Result.failure(IllegalStateException(result.summary()))
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
