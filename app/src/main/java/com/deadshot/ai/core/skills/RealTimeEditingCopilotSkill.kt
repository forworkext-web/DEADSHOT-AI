package com.deadshot.ai.core.skills

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.media.CreatorTimelineProject
import com.deadshot.ai.core.media.CreatorTimelineProjectCodec
import com.deadshot.ai.core.media.CreatorTimelineProjectStore
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Reversible, Qwen-callable timeline editor. Every mutation is written through
 * CreatorTimelineProjectStore, which encrypts the current project and snapshots
 * the previous revision before replacing it. Final export/rights gates remain
 * owned by the existing validator and delivery workflow.
 */
class RealTimeEditingCopilotSkill(
    private val projectStore: CreatorTimelineProjectStore
) : DescribedDeadshotSkill, ReadinessAwareDeadshotSkill {
    override val id: String = SKILL_ID
    override val displayName: String = "Real-time Editing Copilot"
    override val description: String =
        "Edit an existing encrypted documentary timeline using exact ACTION/PROJECT_ID/CLIP_ID fields. Supported actions: LIST_PROJECTS, LIST_PROJECT, VALIDATE, MOVE_CLIP, TRIM_CLIP, REPLACE_HEADLINE, REPLACE_SUPPORTING_TEXT, SET_MOTION, SPLIT_CLIP, UNDO. Editing operations are restricted to GRAPHICS clips, structurally validated, and saved as a reversible encrypted revision. Example: ACTION: MOVE_CLIP\\nPROJECT_ID: project-0001\\nCLIP_ID: visual-0001\\nSTART_FRAME: 120."
    override val actionKind: ActionKind = ActionKind.EDIT_LOCAL_DRAFT
    override val executionReadiness: String = "AVAILABLE · ENCRYPTED_TIMELINE_STORE_CONNECTED"

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match the timeline editing copilot." }
        val action = field(task.instruction, "ACTION")?.uppercase()
            ?: throw IllegalArgumentException("ACTION is required.")
        when (action) {
            "LIST_PROJECTS" -> listProjects()
            "LIST_PROJECT", "VALIDATE", "UNDO" -> {
                val projectId = requiredField(task.instruction, "PROJECT_ID")
                when (action) {
                    "LIST_PROJECT" -> listProject(projectId)
                    "VALIDATE" -> validateProject(projectId)
                    else -> undo(projectId)
                }
            }
            "MOVE_CLIP", "TRIM_CLIP", "REPLACE_HEADLINE", "REPLACE_SUPPORTING_TEXT",
            "SET_MOTION", "SPLIT_CLIP" -> editProject(task.instruction, projectId = requiredField(task.instruction, "PROJECT_ID"), action = action)
            else -> throw IllegalArgumentException("Unsupported timeline edit action: $action.")
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun listProjects(): Result<String> {
        val ids = projectStore.listProjectIds()
        if (ids.isEmpty()) return Result.success("No encrypted editable timelines exist yet.")
        val lines = ids.mapNotNull { id ->
            projectStore.load(id)?.let { project ->
                "$id · ${project.title} · ${project.clips.size} clips · ${project.durationFrames} frames"
            }
        }
        return Result.success("[EDITABLE TIMELINES]\n" + lines.joinToString("\n"))
    }

    private fun listProject(projectId: String): Result<String> {
        val project = projectStore.load(projectId)
            ?: throw IllegalArgumentException("Timeline project '$projectId' was not found.")
        val lines = project.clips.sortedWith(compareBy({ it.startFrame }, { it.track.name }, { it.id })).map { clip ->
            "${clip.id} · ${clip.track.name} · start=${clip.startFrame} · duration=${clip.durationFrames} · " +
                "headline=${clip.headlineText.orEmpty().take(80)}"
        }
        return Result.success(
            "[TIMELINE · ${project.title}]\nProject ID: $projectId\nDuration: ${project.durationFrames} frames\n" +
                lines.joinToString("\n")
        )
    }

    private fun validateProject(projectId: String): Result<String> {
        val project = projectStore.load(projectId)
            ?: throw IllegalArgumentException("Timeline project '$projectId' was not found.")
        validateStructure(project)
        return Result.success(
            "TIMELINE STRUCTURE VALID · project=$projectId · clips=${project.clips.size} · " +
                "beats=${project.narrationBeats.size} · assets=${project.assets.size}. " +
                "This does not clear claim evidence or asset rights for final export."
        )
    }

    private fun undo(projectId: String): Result<String> {
        val versions = projectStore.listVersions(projectId)
        val latest = versions.firstOrNull()
            ?: throw IllegalStateException("No previous timeline revision is available to undo.")
        check(projectStore.restoreVersion(projectId, latest)) { "The previous timeline revision could not be restored." }
        val restored = projectStore.load(projectId)
            ?: throw IllegalStateException("Restored timeline could not be reloaded.")
        validateStructure(restored)
        return Result.success(
            "TIMELINE UNDO COMPLETE · project=$projectId · restored=$latest · " +
                "current revision count=${projectStore.listVersions(projectId).size}."
        )
    }

    private fun editProject(instruction: String, projectId: String, action: String): Result<String> {
        val project = projectStore.load(projectId)
            ?: throw IllegalArgumentException("Timeline project '$projectId' was not found.")
        val root = JSONObject(CreatorTimelineProjectCodec.encode(project))
        val clips = root.getJSONArray("clips")
        val clipId = requiredField(instruction, "CLIP_ID")
        val clipIndex = (0 until clips.length()).firstOrNull {
            clips.getJSONObject(it).optString("id") == clipId
        } ?: throw IllegalArgumentException("Clip '$clipId' was not found in project '$projectId'.")
        val clip = clips.getJSONObject(clipIndex)
        require(clip.optString("track") == GRAPHICS_TRACK) {
            "The editing copilot currently changes GRAPHICS clips only; narration timing is protected."
        }

        when (action) {
            "MOVE_CLIP" -> {
                val start = requiredLong(instruction, "START_FRAME")
                require(start >= 0L) { "START_FRAME cannot be negative." }
                clip.put("start_frame", start)
            }
            "TRIM_CLIP" -> {
                val start = requiredLong(instruction, "START_FRAME")
                val duration = requiredLong(instruction, "DURATION_FRAMES")
                require(start >= 0L && duration in 1L..MAX_CLIP_DURATION_FRAMES) {
                    "TRIM_CLIP requires a non-negative start and positive bounded duration."
                }
                clip.put("start_frame", start)
                clip.put("duration_frames", duration)
            }
            "REPLACE_HEADLINE" -> {
                val text = requiredField(instruction, "TEXT")
                require(text.length in 1..MAX_HEADLINE_CHARS) { "Headline must contain 1–160 characters." }
                clip.put("headline_text", text)
            }
            "REPLACE_SUPPORTING_TEXT" -> {
                val text = field(instruction, "TEXT").orEmpty()
                require(text.length <= MAX_SUPPORTING_TEXT_CHARS) { "Supporting text exceeds 600 characters." }
                clip.put("supporting_text", text.ifBlank { JSONObject.NULL })
            }
            "SET_MOTION" -> {
                val text = requiredField(instruction, "TEXT")
                require(text.length in 12..MAX_MOTION_CHARS) { "Motion description must contain 12–400 characters." }
                clip.put("motion_description", text)
            }
            "SPLIT_CLIP" -> {
                val splitFrame = requiredLong(instruction, "SPLIT_FRAME")
                val start = clip.getLong("start_frame")
                val duration = clip.getLong("duration_frames")
                val end = Math.addExact(start, duration)
                require(splitFrame > start && splitFrame < end) {
                    "SPLIT_FRAME must fall strictly inside the selected clip."
                }
                val second = JSONObject(clip.toString())
                clip.put("duration_frames", splitFrame - start)
                second.put("id", "$clipId-split-${UUID.randomUUID().toString().take(8)}")
                second.put("start_frame", splitFrame)
                second.put("duration_frames", end - splitFrame)
                clips.put(second)
            }
        }

        val maxClipEnd = (0 until clips.length()).maxOfOrNull { index ->
            val item = clips.getJSONObject(index)
            Math.addExact(item.getLong("start_frame"), item.getLong("duration_frames"))
        } ?: 1L
        val maxBeatEnd = (0 until root.getJSONArray("narration_beats").length()).maxOfOrNull { index ->
            val beat = root.getJSONArray("narration_beats").getJSONObject(index)
            Math.addExact(beat.getLong("start_frame"), beat.getLong("duration_frames"))
        } ?: 1L
        root.put("duration_frames", maxOf(root.getLong("duration_frames"), maxClipEnd, maxBeatEnd))

        val updated = CreatorTimelineProjectCodec.decode(root.toString())
        validateStructure(updated)
        val checksum = projectStore.save(updated)
        return Result.success(
            "TIMELINE EDIT SAVED · action=$action · project=$projectId · clip=$clipId · " +
                "revision_sha256=$checksum · previous revision retained for UNDO. " +
                "Final export remains subject to independent claim and asset-rights gates."
        )
    }

    private fun validateStructure(project: CreatorTimelineProject) {
        require(project.durationFrames > 0L) { "Timeline duration must be positive." }
        val beatIds = project.narrationBeats.map { it.id }
        val assetIds = project.assets.map { it.id }
        val clipIds = project.clips.map { it.id }
        require(beatIds.distinct().size == beatIds.size) { "Timeline contains duplicate narration beat IDs." }
        require(assetIds.distinct().size == assetIds.size) { "Timeline contains duplicate asset IDs." }
        require(clipIds.distinct().size == clipIds.size) { "Timeline contains duplicate clip IDs." }
        project.narrationBeats.forEach { beat ->
            require(beat.startFrame >= 0L && beat.durationFrames > 0L &&
                Math.addExact(beat.startFrame, beat.durationFrames) <= project.durationFrames
            ) { "Narration beat '${beat.id}' has invalid timing." }
        }
        project.clips.forEach { clip ->
            require(clip.startFrame >= 0L && clip.durationFrames > 0L &&
                Math.addExact(clip.startFrame, clip.durationFrames) <= project.durationFrames
            ) { "Clip '${clip.id}' has invalid timing." }
            require(clip.beatIds.all { it in beatIds }) { "Clip '${clip.id}' references a missing narration beat." }
            require(clip.assetIds.all { it in assetIds }) { "Clip '${clip.id}' references a missing asset." }
        }
    }

    private fun field(instruction: String, name: String): String? =
        Regex("(?im)^$name:[ \\t]*(.*)$").find(instruction)?.groupValues?.get(1)?.trim()

    private fun requiredField(instruction: String, name: String): String =
        field(instruction, name)?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("$name is required.")

    private fun requiredLong(instruction: String, name: String): Long =
        requiredField(instruction, name).toLongOrNull()
            ?: throw IllegalArgumentException("$name must be a whole-number frame value.")

    private companion object {
        const val SKILL_ID = "real_time_editing_copilot"
        const val GRAPHICS_TRACK = "GRAPHICS"
        const val MAX_CLIP_DURATION_FRAMES = 1_000_000L
        const val MAX_HEADLINE_CHARS = 160
        const val MAX_SUPPORTING_TEXT_CHARS = 600
        const val MAX_MOTION_CHARS = 400
    }
}
