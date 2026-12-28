package com.deadshot.ai.core.workflow

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONArray
import org.json.JSONObject

data class CreatorShortsBatchCheckpoint(
    val batch: CreatorShortsBatchPlan,
    val resumeResultsByWorkflow: Map<String, List<WorkflowStepResult>>
)

/**
 * Encrypted, atomic journal for three-Short batch plans and successful step checkpoints.
 * Failed/running/approval-pending steps are never marked complete and therefore run again
 * only after the normal owner-approval and dependency gates are re-evaluated.
 */
class CreatorShortsBatchJournal(
    directory: File,
    private val protector: CreatorProjectDataProtector
) {
    private val root = directory.canonicalFile

    init {
        if (!root.exists() && !root.mkdirs()) {
            throw IllegalStateException("Could not create Shorts batch journal directory.")
        }
    }

    @Synchronized
    fun create(batch: CreatorShortsBatchPlan) {
        require(!fileFor(batch.id).exists()) {
            "A Shorts batch with this ID already exists; resume it instead of replacing its journal."
        }
        save(batch, emptyMap())
    }

    @Synchronized
    fun contains(batchId: String): Boolean = fileFor(batchId).isFile

    @Synchronized
    fun save(
        batch: CreatorShortsBatchPlan,
        completedByWorkflow: Map<String, List<WorkflowStepResult>>
    ) {
        val planIds = batch.plans.map { it.id }.toSet()
        require(completedByWorkflow.keys.all { it in planIds }) {
            "Shorts batch checkpoint references an unknown workflow."
        }
        val checkpoints = JSONArray()
        batch.plans.forEach { plan ->
            checkpoints.put(WorkflowCheckpointCodec.encode(plan, completedByWorkflow[plan.id].orEmpty()))
        }
        val encoded = JSONObject()
            .put("schema_version", SCHEMA_VERSION)
            .put("batch_id", batch.id)
            .put("documentary_topic", batch.documentaryTopic)
            .put("workflows", checkpoints)
            .toString()
        val plaintext = encoded.toByteArray(Charsets.UTF_8)
        require(plaintext.size <= MAX_JOURNAL_BYTES) { "Shorts batch journal exceeds the storage limit." }
        val ciphertext = protector.encrypt(plaintext)
        val destination = fileFor(batch.id)
        val temp = File.createTempFile(".${destination.name}.", ".part", root)
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(ciphertext)
                stream.flush()
            }
            RandomAccessFile(temp, "rw").use { it.fd.sync() }
            try {
                Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
        }
    }

    @Synchronized
    fun load(batchId: String, allowedSkillIds: Set<String>): CreatorShortsBatchCheckpoint? {
        val source = fileFor(batchId)
        if (!source.isFile) return null
        val ciphertext = source.readBytes()
        val plaintext = protector.decrypt(ciphertext)
        require(plaintext.size <= MAX_JOURNAL_BYTES) { "Decrypted Shorts batch journal is too large." }
        val rootJson = JSONObject(plaintext.toString(Charsets.UTF_8))
        require(keys(rootJson) == setOf("schema_version", "batch_id", "documentary_topic", "workflows")) {
            "Shorts batch journal contains unsupported fields."
        }
        require(rootJson.optInt("schema_version", -1) == SCHEMA_VERSION) {
            "Shorts batch journal version is not supported."
        }
        require(rootJson.getString("batch_id") == batchId) { "Shorts batch journal identity mismatch." }
        val topic = rootJson.getString("documentary_topic")
        require(topic.isNotBlank() && topic.length <= 180)
        val workflows = rootJson.getJSONArray("workflows")
        require(workflows.length() == 3) { "A Shorts batch journal must contain exactly three workflows." }
        val decoded = (0 until workflows.length()).map { index ->
            WorkflowCheckpointCodec.decode(workflows.getString(index), allowedSkillIds)
        }
        val plans = decoded.map { it.plan }
        require(plans.map { it.id }.distinct().size == 3) { "Shorts batch journal contains duplicate workflow IDs." }
        val batch = CreatorShortsBatchPlan(batchId, topic, plans)
        return CreatorShortsBatchCheckpoint(
            batch,
            decoded.associate { it.plan.id to it.completedSteps }
        )
    }

    @Synchronized
    fun delete(batchId: String): Boolean {
        val source = fileFor(batchId)
        return !source.exists() || source.delete()
    }

    internal fun fileFor(batchId: String): File {
        require(batchId.matches(Regex("[A-Za-z0-9._-]{4,48}"))) { "Shorts batch ID is invalid." }
        val file = File(root, "$batchId.batch.enc").canonicalFile
        require(file.toPath().startsWith(root.toPath())) { "Shorts batch journal path escaped its private directory." }
        return file
    }

    private fun keys(json: JSONObject): Set<String> {
        val result = mutableSetOf<String>()
        val iterator = json.keys()
        while (iterator.hasNext()) result += iterator.next()
        return result
    }

    companion object {
        const val KEYSTORE_ALIAS = "deadshot.creator.shorts.batch.aes.v1"
        private const val SCHEMA_VERSION = 1
        private const val MAX_JOURNAL_BYTES = 220_000
    }
}
