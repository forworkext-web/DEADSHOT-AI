package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.SkillExecutionStatusException
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.brain.SkillExecutionProof
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.domain.ActionRiskPolicy
import com.deadshot.ai.core.skills.ActionKindAwareDeadshotSkill
import com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill
import com.deadshot.ai.core.skills.DescribedDeadshotSkill
import com.deadshot.ai.core.skills.ProofAwareDeadshotSkill
import com.deadshot.ai.core.skills.ReadinessAwareDeadshotSkill
import com.deadshot.ai.core.workflow.WorkflowPlan
import com.deadshot.ai.core.workflow.WorkflowStepSpec
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Bridges one audited SuperpowerEngine to Qwen's existing host-allowlisted SkillRegistry.
 * The model can supply task data only; approvals, permissions, network state, telemetry,
 * and cloud-provider readiness are always supplied by the Android host.
 */
class SuperpowerSkillAdapter(
    private val engineId: SuperpowerId,
    private val hub: SuperpowerEngineHub,
    private val contextFor: (SuperpowerRequest) -> SuperpowerContext
) : DescribedDeadshotSkill, ReadinessAwareDeadshotSkill, ApprovalAwareDeadshotSkill,
    ActionKindAwareDeadshotSkill, ProofAwareDeadshotSkill {
    override val id: String = "superpower_${engineId.key}"
    override val displayName: String = engineId.key.split("_").joinToString(" ") {
        it.replaceFirstChar { character -> character.uppercase() }
    }
    override val actionKind: ActionKind = ActionKind.CREATE_LOCAL_DRAFT

    override fun actionKindFor(task: BrainTask): ActionKind {
        require(task.skillId == id) { "Task skill ID does not match the selected Superpower." }
        val request = SuperpowerRequestJsonParser.parse(task.instruction, task.id, task.sensitivity)
        return when (engineId) {
            SuperpowerId.PROJECT_MEMORY -> when (request.memoryOperation) {
                MemoryOperation.SEARCH -> ActionKind.READ_LOCAL_FILE
                MemoryOperation.DELETE -> ActionKind.DELETE_OR_OVERWRITE_DATA
                MemoryOperation.SAVE, null -> ActionKind.CREATE_LOCAL_DRAFT
            }
            SuperpowerId.WORKFLOW_BRIDGE ->
                if (request.connectorMutatesExternalState) ActionKind.UNKNOWN else hubActionKindFor(request)
            SuperpowerId.SELF_EVOLUTION ->
                if (request.codeProposal != null) ActionKind.INSTALL_CODE_OR_APP
                else ActionKind.CREATE_LOCAL_DRAFT
            // Mission steps run through the nested WorkflowOrchestrator, which applies
            // this same host policy, controller and proof contract to every step.
            else -> ActionKind.CREATE_LOCAL_DRAFT
        }
    }

    private fun hubActionKindFor(request: SuperpowerRequest): ActionKind =
        hub.workflowActionKind(request.connectorId, request.connectorAction)

    override fun executionProof(task: BrainTask, output: String): SkillExecutionProof? {
        if (engineId == SuperpowerId.PROJECT_MEMORY) {
            val request = SuperpowerRequestJsonParser.parse(task.instruction, task.id, task.sensitivity)
            if (request.memoryOperation != MemoryOperation.DELETE ||
                !Regex("(?m)^deleted: true$").containsMatchIn(output)
            ) return null
            val digest = proofDigest(task.id, request.memoryQuery, "delete-confirmed")
            return SkillExecutionProof(task.id, "superpower-memory:$digest", javaClass.name)
        }
        if (engineId != SuperpowerId.WORKFLOW_BRIDGE ||
            !Regex("(?m)^state_verified: true$").containsMatchIn(output)
        ) return null
        val request = SuperpowerRequestJsonParser.parse(task.instruction, task.id, task.sensitivity)
        if (!request.connectorMutatesExternalState &&
            hub.isReadOnlyWorkflowAction(request.connectorId, request.connectorAction)
        ) return null
        val receiptReference = Regex("(?m)^receipt_reference: ([^\\r\\n]{8,180})$")
            .find(output)?.groupValues?.get(1) ?: return null
        val digest = proofDigest(
            task.id, request.connectorId, request.connectorAction, request.connectorPayload, receiptReference
        )
        return SkillExecutionProof(task.id, "superpower-connector:$digest", javaClass.name)
    }

    private fun proofDigest(vararg values: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(values.joinToString("\\u0000").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    override val executionReadiness: String get() = hub.readiness().getValue(engineId).name
    override val description: String
        get() = if (engineId == SuperpowerId.MULTIMODAL) {
            """Run the on-device Multimodal Understanding Superpower. To inspect the owner's currently shared Android screen, supply media_references as ["deadshot://live-screen"] and put the owner's question in text. Screen sharing must already be active through Android MediaProjection. The capture pipeline dispatches only changed frames; Bengali/English OCR and Qwen text reasoning stay on the phone. No screen frame or OCR text is sent to Gemini or any other cloud model through this feature. This adapter reads visible text only; it does not claim to identify non-text icons, colours or visual objects. Without active sharing, refuse the request. Do not invent file references or use this route for files."""
        } else {
            "Run the ${engineId.key} Superpower. Supply a JSON object with task data only: text, proposed_steps, workflow_plan, claim_id, evidence, decision_options, failure, memory_operation, memory_text, memory_query, memory_tags, media_references, source_language, target_language, research_query, connector_id, connector_action, connector_payload, code_proposal. Project scope, approvals, permissions, sensitivity, network state and cloud-provider readiness are host-controlled."
        }

    override fun requiresOwnerApproval(task: BrainTask): Boolean {
        require(task.skillId == id) { "Task skill ID does not match the selected Superpower." }
        val request = SuperpowerRequestJsonParser.parse(task.instruction, task.id, task.sensitivity)
        return when (engineId) {
            SuperpowerId.DIGITAL_TWIN -> request.proposedSteps.any {
                it.risk in setOf(SuperpowerActionRisk.EXTERNAL_WRITE, SuperpowerActionRisk.DESTRUCTIVE, SuperpowerActionRisk.CODE_CHANGE)
            }
            SuperpowerId.PROJECT_MEMORY -> request.memoryOperation == MemoryOperation.DELETE
            // Ask the host connector policy about this exact action. Unknown actions
            // remain approval-required because the connector default is fail-closed.
            SuperpowerId.WORKFLOW_BRIDGE -> hub.requiresOwnerApproval(engineId, request)
            SuperpowerId.MISSION_EXECUTOR -> hub.requiresOwnerApproval(engineId, request)
            SuperpowerId.SELF_EVOLUTION -> request.codeProposal != null
            else -> false
        }
    }

    override suspend fun execute(task: BrainTask): Result<String> =
        executeWithOwnerApproval(task, ownerApproved = false)

    override suspend fun executeWithOwnerApproval(
        task: BrainTask,
        ownerApproved: Boolean
    ): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the selected Superpower." }
        val request = SuperpowerRequestJsonParser.parse(
            raw = task.instruction,
            requestId = task.id,
            sensitivity = task.sensitivity
        )
        val baseContext = contextFor(request)
        val context = baseContext.copy(
            ownerApproved = ownerApproved,
            approvedActionIds = if (ownerApproved) approvedActionIdsFor(request) else emptySet()
        )
        val receipt = hub.execute(engineId, context, request)
        val rendered = buildString {
            appendLine("[SUPERPOWER EXECUTION RECEIPT]")
            appendLine("Engine: ${receipt.superpowerId.key}")
            appendLine("Status: ${receipt.status.name}")
            appendLine("Request: ${receipt.requestId}")
            appendLine(receipt.summary)
            receipt.output.toSortedMap().forEach { (key, value) -> appendLine("$key: $value") }
            receipt.warnings.forEach { appendLine("WARNING: $it") }
        }.trim()
        when (receipt.status) {
            SuperpowerStatus.COMPLETED -> Result.success(rendered)
            SuperpowerStatus.NEEDS_APPROVAL -> Result.failure(
                SkillExecutionStatusException(TaskStatus.NEEDS_APPROVAL, rendered)
            )
            SuperpowerStatus.BLOCKED, SuperpowerStatus.NEEDS_SETUP, SuperpowerStatus.NEEDS_PROVIDER ->
                Result.failure(SkillExecutionStatusException(TaskStatus.BLOCKED, rendered))
            SuperpowerStatus.FAILED ->
                Result.failure(SkillExecutionStatusException(TaskStatus.FAILED, rendered))
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun approvedActionIdsFor(request: SuperpowerRequest): Set<String> = buildSet {
        when (engineId) {
            SuperpowerId.DIGITAL_TWIN -> request.proposedSteps
                .filter { it.risk in setOf(SuperpowerActionRisk.EXTERNAL_WRITE, SuperpowerActionRisk.DESTRUCTIVE, SuperpowerActionRisk.CODE_CHANGE) }
                .forEach { add(it.id) }
            SuperpowerId.PROJECT_MEMORY ->
                if (request.memoryOperation == MemoryOperation.DELETE) add(request.requestId)
            SuperpowerId.WORKFLOW_BRIDGE ->
                if (request.connectorId.isNotBlank() || request.connectorAction.isNotBlank()) add(request.requestId)
            SuperpowerId.MISSION_EXECUTOR -> addAll(hub.requiredOwnerApprovalStepIds(engineId, request))
            SuperpowerId.SELF_EVOLUTION ->
                if (request.codeProposal != null) add(request.requestId)
            else -> Unit
        }
    }
}

internal object SuperpowerRequestJsonParser {
    private const val MAX_INPUT_CHARS = 12_000
    private const val MAX_FIELD_CHARS = 8_000

    private val topLevelKeys = setOf(
        "text", "proposed_steps", "workflow_plan", "claim_id", "evidence",
        "decision_options", "failure", "memory_operation", "memory_text", "memory_query",
        "memory_tags", "memory_limit", "memory_offset", "media_references", "source_language",
        "target_language", "research_query", "connector_id", "connector_action", "connector_payload",
        "code_proposal"
    )

    fun parse(raw: String, requestId: String, sensitivity: DataSensitivity): SuperpowerRequest {
        require(raw.isNotBlank() && raw.length <= MAX_INPUT_CHARS) {
            "Superpower input must be a non-empty JSON object no larger than 12,000 characters."
        }
        require(requestId.matches(Regex("[A-Za-z0-9._-]{4,96}"))) { "Host request ID is invalid." }
        val json = JSONObject(raw)
        onlyKeys(json, topLevelKeys)
        val connectorId = string(json, "connector_id", max = 128)
        val connectorAction = string(json, "connector_action", max = 128)
        val connectorPayload = string(json, "connector_payload", max = MAX_FIELD_CHARS)
        return SuperpowerRequest(
            requestId = requestId,
            text = string(json, "text"),
            proposedSteps = parseSimulatedSteps(array(json, "proposed_steps", 500)),
            workflowPlan = parseWorkflowPlan(objectValue(json, "workflow_plan")),
            claimId = nullableString(json, "claim_id", 96),
            evidence = parseEvidence(array(json, "evidence", 500)),
            decisionOptions = parseDecisionOptions(array(json, "decision_options", 100)),
            failure = parseFailure(objectValue(json, "failure")),
            memoryOperation = enumValue<MemoryOperation>(json, "memory_operation"),
            memoryText = string(json, "memory_text"),
            memoryQuery = string(json, "memory_query"),
            memoryTags = stringSet(json, "memory_tags", 24, 64),
            memoryLimit = intValue(json, "memory_limit", 50, 1, 100),
            memoryOffset = intValue(json, "memory_offset", 0, 0, 1_000_000),
            mediaReferences = stringList(json, "media_references", 32, 512),
            sourceLanguage = string(json, "source_language", max = 32),
            targetLanguage = string(json, "target_language", max = 32),
            researchQuery = string(json, "research_query", max = 2_000),
            connectorId = connectorId,
            connectorAction = connectorAction,
            connectorPayload = connectorPayload,
            // Risk is classified by the host connector for the exact action; the model cannot override it.
            connectorMutatesExternalState = false,
            // These security-sensitive values are derived by the host, never accepted from Qwen.
            privateDataIncluded = sensitivity != DataSensitivity.PUBLIC,
            dataTransferRequested = false,
            destructiveActionRequested = false,
            arbitraryCodeExecutionRequested = false,
            codeProposal = parseCodeProposal(objectValue(json, "code_proposal")),
            sensitivity = sensitivity
        )
    }

    private fun parseSimulatedSteps(value: JSONArray?): List<SimulatedStep> =
        (0 until (value?.length() ?: 0)).map { index ->
            val item = value!!.getJSONObject(index)
            onlyKeys(item, setOf("id", "depends_on", "required_capabilities", "risk", "estimated_memory_mb", "estimated_storage_mb"))
            SimulatedStep(
                id = string(item, "id", max = 96).also { require(it.isNotBlank()) { "A simulation step ID is required." } },
                dependsOn = stringList(item, "depends_on", 500, 96),
                requiredCapabilities = stringSet(item, "required_capabilities", 64, 96),
                risk = enumValue<SuperpowerActionRisk>(item, "risk") ?: SuperpowerActionRisk.READ_ONLY,
                estimatedMemoryMb = intValue(item, "estimated_memory_mb", 0, 0, 1_000_000),
                estimatedStorageMb = longValue(item, "estimated_storage_mb", 0L, 0L, 1_000_000_000L)
            )
        }

    private fun parseWorkflowPlan(value: JSONObject?): WorkflowPlan? {
        if (value == null) return null
        onlyKeys(value, setOf("id", "title", "steps"))
        val steps = array(value, "steps", 500)
        val parsed = (0 until (steps?.length() ?: 0)).map { index ->
            val step = steps!!.getJSONObject(index)
            onlyKeys(step, setOf("id", "skill_id", "instruction", "depends_on", "action_kind"))
            WorkflowStepSpec(
                id = string(step, "id", max = 96).also { require(it.isNotBlank()) { "Workflow step ID is required." } },
                skillId = string(step, "skill_id", max = 80).also {
                    require(it.matches(Regex("[a-z][a-z0-9_]{2,79}"))) { "Workflow skill ID is invalid." }
                },
                instruction = string(step, "instruction", max = 4_000),
                dependsOn = stringList(step, "depends_on", 500, 96),
                actionKind = enumValue<ActionKind>(step, "action_kind") ?: ActionKind.CREATE_LOCAL_DRAFT
            )
        }
        return WorkflowPlan(
            id = string(value, "id", max = 64).also { require(it.isNotBlank()) { "Workflow ID is required." } },
            title = string(value, "title", max = 160).also { require(it.isNotBlank()) { "Workflow title is required." } },
            steps = parsed
        )
    }

    private fun parseEvidence(value: JSONArray?): List<ClaimEvidence> =
        (0 until (value?.length() ?: 0)).map { index ->
            val item = value!!.getJSONObject(index)
            onlyKeys(item, setOf("claim_id", "source_id", "reference", "supports_claim", "authority_score", "excerpt"))
            ClaimEvidence(
                claimId = string(item, "claim_id", max = 96),
                sourceId = string(item, "source_id", max = 160),
                reference = string(item, "reference", max = 1_024),
                supportsClaim = boolean(item, "supports_claim", false),
                authorityScore = doubleValue(item, "authority_score", 0.0),
                excerpt = string(item, "excerpt", max = 2_000)
            )
        }

    private fun parseDecisionOptions(value: JSONArray?): List<StrategyOption> =
        (0 until (value?.length() ?: 0)).map { index ->
            val item = value!!.getJSONObject(index)
            onlyKeys(item, setOf("id", "value", "cost", "risk", "effort", "confidence"))
            StrategyOption(
                id = string(item, "id", max = 96),
                value = doubleValue(item, "value", 0.0),
                cost = doubleValue(item, "cost", 0.0),
                risk = doubleValue(item, "risk", 0.0),
                effort = doubleValue(item, "effort", 0.0),
                confidence = doubleValue(item, "confidence", 0.5)
            )
        }

    private fun parseFailure(value: JSONObject?): FailureObservation? {
        if (value == null) return null
        onlyKeys(value, setOf("stage_id", "message", "retryable", "idempotent", "attempt", "max_attempts"))
        return FailureObservation(
            stageId = string(value, "stage_id", max = 96),
            message = string(value, "message", max = 1_000),
            retryable = boolean(value, "retryable", false),
            idempotent = boolean(value, "idempotent", false),
            attempt = intValue(value, "attempt", 0, 0, 100),
            maxAttempts = intValue(value, "max_attempts", 3, 1, 10)
        )
    }

    private fun parseCodeProposal(value: JSONObject?): CodeChangeProposal? {
        if (value == null) return null
        onlyKeys(value, setOf("id", "target_paths", "unified_diff", "unit_test_receipt_id", "ci_receipt_id", "security_review_receipt_id"))
        return CodeChangeProposal(
            id = string(value, "id", max = 96),
            targetPaths = stringList(value, "target_paths", 100, 512),
            unifiedDiff = string(value, "unified_diff", max = MAX_FIELD_CHARS),
            unitTestReceiptId = string(value, "unit_test_receipt_id", max = 256),
            ciReceiptId = string(value, "ci_receipt_id", max = 256),
            securityReviewReceiptId = string(value, "security_review_receipt_id", max = 256)
        )
    }

    private inline fun <reified T : Enum<T>> enumValue(json: JSONObject, key: String): T? {
        val value = string(json, key, max = 96)
        if (value.isBlank()) return null
        return enumValues<T>().firstOrNull { it.name == value }
            ?: throw IllegalArgumentException("Unsupported value for $key.")
    }

    private fun objectValue(json: JSONObject, key: String): JSONObject? {
        val value = json.opt(key) ?: return null
        if (value === JSONObject.NULL) return null
        require(value is JSONObject) { "$key must be an object." }
        return value
    }

    private fun array(json: JSONObject, key: String, maxItems: Int): JSONArray? {
        val value = json.opt(key) ?: return null
        if (value === JSONObject.NULL) return null
        require(value is JSONArray) { "$key must be an array." }
        require(value.length() <= maxItems) { "$key exceeds the item limit." }
        return value
    }

    private fun string(json: JSONObject, key: String, default: String = "", max: Int = MAX_FIELD_CHARS): String {
        val value = json.opt(key) ?: return default
        if (value === JSONObject.NULL) return default
        require(value is String) { "$key must be a string." }
        require(value.length <= max) { "$key exceeds the character limit." }
        return value
    }

    private fun nullableString(json: JSONObject, key: String, max: Int): String? =
        string(json, key, max = max).takeIf { it.isNotBlank() }

    private fun boolean(json: JSONObject, key: String, default: Boolean): Boolean {
        val value = json.opt(key) ?: return default
        if (value === JSONObject.NULL) return default
        require(value is Boolean) { "$key must be a boolean." }
        return value
    }

    private fun intValue(json: JSONObject, key: String, default: Int, min: Int, max: Int): Int {
        val value = json.opt(key) ?: return default
        if (value === JSONObject.NULL) return default
        require(value is Number) { "$key must be a number." }
        val number = value.toDouble()
        require(number.isFinite() && number % 1.0 == 0.0 && number >= min && number <= max) {
            "$key is outside its permitted integer range."
        }
        return number.toInt()
    }

    private fun longValue(json: JSONObject, key: String, default: Long, min: Long, max: Long): Long {
        val value = json.opt(key) ?: return default
        if (value === JSONObject.NULL) return default
        require(value is Number) { "$key must be a number." }
        val number = value.toDouble()
        require(number.isFinite() && number % 1.0 == 0.0 && number >= min.toDouble() && number <= max.toDouble()) {
            "$key is outside its permitted integer range."
        }
        return number.toLong()
    }

    private fun doubleValue(json: JSONObject, key: String, default: Double): Double {
        val value = json.opt(key) ?: return default
        if (value === JSONObject.NULL) return default
        require(value is Number) { "$key must be numeric." }
        return value.toDouble().also { require(it.isFinite()) { "$key must be finite." } }
    }

    private fun stringList(json: JSONObject, key: String, maxItems: Int, maxLength: Int): List<String> {
        val values = array(json, key, maxItems) ?: return emptyList()
        return (0 until values.length()).map { index ->
            val value = values.get(index)
            require(value is String && value.isNotBlank() && value.length <= maxLength) {
                "$key contains an invalid string."
            }
            value
        }
    }

    private fun stringSet(json: JSONObject, key: String, maxItems: Int, maxLength: Int): Set<String> =
        stringList(json, key, maxItems, maxLength).toSet()

    private fun onlyKeys(json: JSONObject, allowed: Set<String>) {
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            require(key in allowed) { "Unsupported or host-controlled field: $key." }
        }
    }
}

/** Collects trusted Android device/network telemetry for resource-aware Superpowers. */
class AndroidSuperpowerContextFactory(
    private val context: android.content.Context,
    private val currentProjectId: () -> String? = { null },
    private val cloudDataTransferAllowed: (SuperpowerRequest) -> Boolean = { false }
) {
    /** Preserve the original two-argument/trailing-lambda constructor contract. */
    constructor(
        context: android.content.Context,
        currentProjectId: () -> String?
    ) : this(context, currentProjectId, { false })

    fun create(request: SuperpowerRequest): SuperpowerContext {
        val app = context.applicationContext
        val activityManager = app.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val memory = android.app.ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memory)

        val storage = runCatching { android.os.StatFs(app.filesDir.absolutePath).availableBytes / (1024L * 1024L) }
            .getOrDefault(0L)

        val batteryManager = app.getSystemService(android.content.Context.BATTERY_SERVICE) as? android.os.BatteryManager
        val batteryPercent = batteryManager?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 } ?: 0
        @Suppress("DEPRECATION")
        val batteryIntent = app.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val batteryStatus = batteryIntent?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = batteryStatus == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
            batteryStatus == android.os.BatteryManager.BATTERY_STATUS_FULL

        val powerManager = app.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        val thermal = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            powerManager?.currentThermalStatus ?: 0
        } else 0

        val connectivity = app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val activeNetwork = connectivity?.activeNetwork
        val capabilities = activeNetwork?.let { connectivity?.getNetworkCapabilities(it) }
        val validatedNetwork = capabilities?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

        val resources = if (activityManager != null) {
            DeviceResourceSnapshot(
                totalMemoryMb = (memory.totalMem / (1024L * 1024L)).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                availableMemoryMb = (memory.availMem / (1024L * 1024L)).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                availableStorageMb = storage,
                batteryPercent = batteryPercent,
                charging = charging,
                thermalSeverity = thermal,
                networkAvailable = validatedNetwork
            )
        } else null

        val hostProjectId = runCatching { currentProjectId() }.getOrNull()
            ?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{4,64}")) }

        return SuperpowerContext(
            projectId = hostProjectId,
            ownerApproved = false,
            approvedActionIds = emptySet(),
            grantedCapabilities = emptySet(),
            networkValidated = validatedNetwork,
            cloudDataTransferAllowed = runCatching { cloudDataTransferAllowed(request) }.getOrDefault(false),
            maxParallelAgents = 3,
            resources = resources
        )
    }
}
