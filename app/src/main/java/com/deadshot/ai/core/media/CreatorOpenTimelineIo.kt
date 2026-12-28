package com.deadshot.ai.core.media

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToLong

/**
 * OpenTimelineIO JSON interchange for DEADSHOT's typed timeline contract.
 *
 * The adapter emits standard Timeline/Stack/Track/Clip/Gap/ExternalReference/TimeRange
 * objects and keeps DEADSHOT-only evidence, narrator and visual metadata in OTIO metadata.
 * Imported media references are identifiers only: this adapter never opens URLs or paths.
 * Unknown OTIO effects/transitions are rejected instead of silently discarded.
 */
object CreatorOpenTimelineIo {
    const val OTIO_SCHEMA = "OTIO_SCHEMA"
    const val FORMAT_VERSION = 1
    const val MAX_DOCUMENT_CHARS = 2_000_000
    private const val DEADSHOT_METADATA = "deadshot"
    private const val MAX_TRACKS = 32
    private const val MAX_ITEMS_PER_TRACK = 20_000

    fun export(project: CreatorTimelineProject): String {
        require(project.durationFrames > 0L)
        require(project.canvas.frameRateNumerator > 0 && project.canvas.frameRateDenominator > 0)
        require(project.clips.map { it.id }.distinct().size == project.clips.size) {
            "OTIO export requires unique clip IDs."
        }
        require(project.clips.all { clip ->
            clip.startFrame >= 0L && clip.durationFrames > 0L &&
                Math.addExact(clip.startFrame, clip.durationFrames) <= project.durationFrames
        }) { "Every OTIO clip must fit inside the declared project duration." }
        val rate = project.canvas.frameRateNumerator.toDouble() / project.canvas.frameRateDenominator
        val tracks = JSONArray()
        CreatorTimelineTrack.values().forEach { trackType ->
            val clips = project.clips.filter { it.track == trackType }.sortedWith(
                compareBy<CreatorTimelineClip> { it.startFrame }.thenBy { it.id }
            )
            if (clips.isEmpty()) return@forEach
            val children = JSONArray()
            var cursor = 0L
            clips.forEach { clip ->
                require(clip.startFrame >= cursor) { "OTIO export does not support overlapping clips on one track." }
                if (clip.startFrame > cursor) children.put(gap(clip.startFrame - cursor, rate))
                children.put(clip(clip, project, rate))
                cursor = Math.addExact(clip.startFrame, clip.durationFrames)
            }
            if (cursor < project.durationFrames) children.put(gap(project.durationFrames - cursor, rate))
            require(children.length() <= MAX_ITEMS_PER_TRACK)
            tracks.put(JSONObject()
                .put(OTIO_SCHEMA, "Track.1")
                .put("name", trackType.name)
                .put("kind", if (trackType.isAudio) "Audio" else "Video")
                .put("enabled", true)
                .put("children", children)
                .put("source_range", JSONObject.NULL)
                .put("effects", JSONArray())
                .put("markers", JSONArray())
                .put("metadata", JSONObject().put(DEADSHOT_METADATA, JSONObject().put("track", trackType.name))))
        }
        require(tracks.length() <= MAX_TRACKS)
        val root = JSONObject()
            .put(OTIO_SCHEMA, "Timeline.1")
            .put("name", project.title)
            .put("tracks", JSONObject()
                .put(OTIO_SCHEMA, "Stack.1")
                .put("name", "tracks")
                .put("children", tracks)
                .put("source_range", JSONObject.NULL)
                .put("metadata", JSONObject()))
            .put("metadata", JSONObject().put(DEADSHOT_METADATA, JSONObject()
                .put("format_version", FORMAT_VERSION)
                .put("project_json", CreatorTimelineProjectCodec.encode(project))))
        val result = root.toString()
        require(result.length <= MAX_DOCUMENT_CHARS) { "OTIO document exceeds the 2 MB interchange limit." }
        return result
    }

    /**
     * Imports a DEADSHOT-authored OTIO document. Round-trip metadata is authoritative for
     * unsupported application-specific fields; the standard track/clip structure is checked
     * against it so hand-edited timing cannot silently disagree with the saved project.
     */
    fun importDocument(source: String): CreatorTimelineProject {
        require(source.isNotBlank() && source.length <= MAX_DOCUMENT_CHARS) {
            "OTIO document is empty or exceeds the 2 MB interchange limit."
        }
        val root = JSONObject(source)
        require(root.getString(OTIO_SCHEMA) == "Timeline.1") { "Expected an OTIO Timeline.1 document." }
        val metadata = root.optJSONObject("metadata")?.optJSONObject(DEADSHOT_METADATA)
            ?: throw IllegalArgumentException("This OTIO document has no DEADSHOT metadata; generic OTIO import is not yet supported.")
        require(metadata.getInt("format_version") == FORMAT_VERSION) { "Unsupported DEADSHOT OTIO metadata version." }
        val project = CreatorTimelineProjectCodec.decode(metadata.getString("project_json"))
        require(root.getString("name") == project.title) { "OTIO timeline title differs from DEADSHOT metadata." }
        val stack = root.getJSONObject("tracks")
        require(stack.getString(OTIO_SCHEMA) == "Stack.1")
        val tracks = stack.getJSONArray("children")
        require(tracks.length() <= MAX_TRACKS)
        val observed = mutableListOf<Pair<CreatorTimelineTrack, List<Triple<String, Long, Long>>>>()
        for (trackIndex in 0 until tracks.length()) {
            val track = tracks.getJSONObject(trackIndex)
            require(track.getString(OTIO_SCHEMA) == "Track.1") { "Unsupported OTIO track schema." }
            require(track.optBoolean("enabled", true)) { "Disabled OTIO tracks cannot be imported without an explicit mute-state model." }
            require(track.optJSONArray("effects").isNullOrEmpty() && track.optJSONArray("markers").isNullOrEmpty()) {
                "OTIO track effects and markers require explicit conversion before DEADSHOT import."
            }
            val trackMetadata = track.optJSONObject("metadata")?.optJSONObject(DEADSHOT_METADATA)
            val trackType = enumValueOf<CreatorTimelineTrack>(
                trackMetadata?.optString("track").takeUnless { it.isNullOrBlank() }
                    ?: track.getString("name")
            )
            require(track.getString("kind") == if (trackType.isAudio) "Audio" else "Video") {
                "OTIO track media kind does not match the DEADSHOT track."
            }
            val children = track.getJSONArray("children")
            require(children.length() <= MAX_ITEMS_PER_TRACK)
            var cursor = 0L
            val clipRanges = mutableListOf<Triple<String, Long, Long>>()
            for (itemIndex in 0 until children.length()) {
                val item = children.getJSONObject(itemIndex)
                val schema = item.getString(OTIO_SCHEMA)
                require(item.optJSONArray("effects").isNullOrEmpty() && item.optJSONArray("markers").isNullOrEmpty()) {
                    "OTIO effects and markers require explicit conversion before DEADSHOT import."
                }
                val duration = readDurationFrames(item.getJSONObject("source_range"), project.canvas)
                require(duration > 0L)
                when (schema) {
                    "Gap.1" -> cursor = Math.addExact(cursor, duration)
                    "Clip.2", "Clip.1" -> {
                        require(item.optBoolean("enabled", true)) { "Disabled OTIO clips cannot be imported without an explicit mute-state model." }
                        val clipMetadata = item.optJSONObject("metadata")?.optJSONObject(DEADSHOT_METADATA)
                            ?: throw IllegalArgumentException("OTIO clip is missing DEADSHOT identity metadata.")
                        val clipId = clipMetadata.getString("id")
                        require(clipMetadata.getString("track") == trackType.name) {
                            "OTIO clip track metadata does not match its containing track."
                        }
                        val assetIds = readStringArray(clipMetadata.getJSONArray("asset_ids"))
                        val mediaReference = item.getJSONObject("media_reference")
                        require(mediaReference.getString(OTIO_SCHEMA) == "ExternalReference.1")
                        val expectedTarget = assetIds.firstOrNull()?.let { "deadshot-asset://$it" } ?: ""
                        require(mediaReference.getString("target_url") == expectedTarget) {
                            "OTIO media reference differs from the declared DEADSHOT asset identifier."
                        }
                        clipRanges += Triple(clipId, cursor, duration)
                        cursor = Math.addExact(cursor, duration)
                    }
                    else -> throw IllegalArgumentException("Unsupported OTIO item schema: $schema")
                }
            }
            observed += trackType to clipRanges
        }
        val expected = project.clips.groupBy { it.track }
        require(observed.size == expected.size) { "OTIO track count does not match DEADSHOT metadata." }
        observed.forEach { (trackType, ranges) ->
            val clips = expected[trackType].orEmpty().associateBy { it.id }
            require(ranges.size == clips.size) { "OTIO clip count changed for $trackType." }
            ranges.forEach { (clipId, startFrame, durationFrames) ->
                val clip = clips[clipId] ?: throw IllegalArgumentException("OTIO references unknown DEADSHOT clip '$clipId'.")
                require(startFrame == clip.startFrame && durationFrames == clip.durationFrames) {
                    "OTIO timing differs from the DEADSHOT metadata for clip $clipId."
                }
            }
        }
        return project
    }

    private fun clip(clip: CreatorTimelineClip, project: CreatorTimelineProject, rate: Double): JSONObject {
        val asset = clip.assetIds.firstOrNull()?.let { id -> project.assets.firstOrNull { it.id == id } }
        val reference = JSONObject()
            .put(OTIO_SCHEMA, "ExternalReference.1")
            .put("target_url", asset?.let { "deadshot-asset://${it.id}" } ?: "")
            .put("available_range", timeRange(0L, clip.durationFrames, rate))
            .put("metadata", JSONObject().put(DEADSHOT_METADATA, JSONObject()
                .put("asset_ids", JSONArray(clip.assetIds))))
        val deadshot = JSONObject()
            .put("id", clip.id)
            .put("track", clip.track.name)
            .put("beat_ids", JSONArray(clip.beatIds))
            .put("claim_ids", JSONArray(clip.claimIds))
            .put("asset_ids", JSONArray(clip.assetIds))
            .put("visual_treatment", clip.visualTreatment?.name ?: JSONObject.NULL)
            .put("motion_description", clip.motionDescription ?: JSONObject.NULL)
            .put("voice_profile_id", clip.voiceProfileId ?: JSONObject.NULL)
            .put("narration_role", clip.narrationRole?.name ?: JSONObject.NULL)
            .put("attribution", clip.attribution ?: JSONObject.NULL)
            .put("headline_text", clip.headlineText ?: JSONObject.NULL)
            .put("supporting_text", clip.supportingText ?: JSONObject.NULL)
        return JSONObject()
            .put(OTIO_SCHEMA, "Clip.2")
            .put("name", clip.headlineText ?: clip.id)
            .put("source_range", timeRange(0L, clip.durationFrames, rate))
            .put("media_reference", reference)
            .put("effects", JSONArray())
            .put("markers", JSONArray())
            .put("enabled", true)
            .put("metadata", JSONObject().put(DEADSHOT_METADATA, deadshot))
    }

    private fun gap(durationFrames: Long, rate: Double) = JSONObject()
        .put(OTIO_SCHEMA, "Gap.1")
        .put("name", "Gap")
        .put("source_range", timeRange(0L, durationFrames, rate))
        .put("effects", JSONArray())
        .put("markers", JSONArray())
        .put("enabled", true)
        .put("metadata", JSONObject())

    private fun timeRange(startFrames: Long, durationFrames: Long, rate: Double) = JSONObject()
        .put(OTIO_SCHEMA, "TimeRange.1")
        .put("start_time", rationalTime(startFrames, rate))
        .put("duration", rationalTime(durationFrames, rate))

    private fun rationalTime(frames: Long, rate: Double) = JSONObject()
        .put(OTIO_SCHEMA, "RationalTime.1")
        .put("value", frames.toDouble())
        .put("rate", rate)

    private fun readDurationFrames(range: JSONObject, canvas: CreatorTimelineCanvas): Long {
        require(range.getString(OTIO_SCHEMA) == "TimeRange.1")
        val start = range.getJSONObject("start_time")
        require(start.getString(OTIO_SCHEMA) == "RationalTime.1" && start.getDouble("value") == 0.0) {
            "Non-zero OTIO source offsets require explicit source-media relinking before import."
        }
        val duration = range.getJSONObject("duration")
        require(duration.getString(OTIO_SCHEMA) == "RationalTime.1")
        val rate = duration.getDouble("rate")
        require(rate > 0.0 && rate.isFinite())
        val projectRate = canvas.frameRateNumerator.toDouble() / canvas.frameRateDenominator
        val frames = duration.getDouble("value") * projectRate / rate
        require(frames.isFinite() && frames >= 0.0 && frames <= Long.MAX_VALUE.toDouble())
        val rounded = frames.roundToLong()
        require(kotlin.math.abs(frames - rounded) < 0.000_001) {
            "OTIO item duration cannot be represented exactly at the project frame rate."
        }
        return rounded
    }

    private fun readStringArray(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }

    private fun JSONArray?.isNullOrEmpty(): Boolean = this == null || length() == 0
}
