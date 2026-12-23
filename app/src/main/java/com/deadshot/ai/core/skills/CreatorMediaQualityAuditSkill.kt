package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.media.CreatorIndependentMediaQa
import com.deadshot.ai.core.media.CreatorVideoMediaProbe
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Runs a real Android MP4 demux/probe and checksum audit on an app-private project file.
 * It is intentionally a technical media-QA stage, not editorial fact-checking or legal review.
 */
class CreatorMediaQualityAuditSkill(
    private val projectsRootDirectory: File,
    private val qa: CreatorIndependentMediaQa = CreatorIndependentMediaQa()
) : RuntimeSkillAdapter {
    override val id = "documentary_quality_controller"
    override val displayName = "Independent Documentary Media QA"
    override val implementationKind = SkillImplementationKind.MEDIA_QA
    override val isProductionAdapter = true

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match media QA specialist." }
        require(task.instruction.length <= MAX_COMMAND_CHARS) { "Media QA command is too large." }
        val command = JSONObject(task.instruction.trim())
        require(command.length() == 2 && command.optString("operation") == "inspect_mp4" &&
            command.has("relative_path")) {
            "Expected exactly an inspect_mp4 command with a project-relative file path."
        }
        val relative = command.getString("relative_path").trim()
        require(relative.isNotBlank() && !File(relative).isAbsolute &&
            relative.split('/', '\\').none { it == ".." || it.isBlank() }) {
            "Media QA path must be a safe relative path inside the creator project directory."
        }
        val root = projectsRootDirectory.canonicalFile
        val target = File(root, relative).canonicalFile
        require(target.toPath().startsWith(root.toPath()) && target != root) {
            "Media QA path escaped the private creator project directory."
        }
        val receipt = qa.inspectStandalone(target)
        val report = JSONObject()
            .put("report_type", "independent_mp4_technical_qa")
            .put("schema_version", 1)
            .put("file", relative)
            .put("sha256", receipt.sha256)
            .put("passed", receipt.passed)
            .put("checks", JSONArray(receipt.checks))
            .put("issues", JSONArray(receipt.issues.map {
                JSONObject().put("code", it.code).put("message", it.message)
            }))
            .put("limitations", JSONArray(listOf(
                "This checks file integrity, H.264/AAC tracks, 2K dimensions, duration, frame rate and audio format.",
                "It does not decode every frame to detect black frames, visual repetition or narration-picture mismatch.",
                "It does not fact-check narration, verify source citations or clear copyright licences."
            )))
        Result.success("[INDEPENDENT MP4 TECHNICAL QA]\n" + report.toString())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private companion object { const val MAX_COMMAND_CHARS = 2_000 }
}
