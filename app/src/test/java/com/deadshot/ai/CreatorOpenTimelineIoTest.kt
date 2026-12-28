package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorNarrationBeat
import com.deadshot.ai.core.media.CreatorNarrationRole
import com.deadshot.ai.core.media.CreatorOpenTimelineIo
import com.deadshot.ai.core.media.CreatorTimelineAsset
import com.deadshot.ai.core.media.CreatorTimelineCanvas
import com.deadshot.ai.core.media.CreatorTimelineClip
import com.deadshot.ai.core.media.CreatorTimelineProject
import com.deadshot.ai.core.media.CreatorTimelineTrack
import com.deadshot.ai.core.media.CreatorVisualTreatment
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorOpenTimelineIoTest {
    private fun project() = CreatorTimelineProject(
        id = "otio-test",
        title = "OTIO round trip",
        canvas = CreatorTimelineCanvas(1920, 1080, 30000, 1001),
        durationFrames = 120,
        primaryNarratorId = "primary",
        narrationBeats = listOf(CreatorNarrationBeat("beat-1", 0, 120, listOf("claim-1"))),
        assets = listOf(CreatorTimelineAsset("asset-1", "a".repeat(64), "owner-created:test")),
        clips = listOf(
            CreatorTimelineClip(
                id = "visual-a",
                track = CreatorTimelineTrack.FOOTAGE,
                startFrame = 0,
                durationFrames = 40,
                beatIds = listOf("beat-1"),
                claimIds = listOf("claim-1"),
                assetIds = listOf("asset-1"),
                visualTreatment = CreatorVisualTreatment.MOVING_FOOTAGE,
                motionDescription = "Slow camera move."
            ),
            CreatorTimelineClip(
                id = "visual-b",
                track = CreatorTimelineTrack.FOOTAGE,
                startFrame = 60,
                durationFrames = 60,
                beatIds = listOf("beat-1"),
                claimIds = listOf("claim-1"),
                visualTreatment = CreatorVisualTreatment.ANIMATED_GRAPHIC,
                motionDescription = "A graphic reveals."
            ),
            CreatorTimelineClip(
                id = "narration-a",
                track = CreatorTimelineTrack.NARRATION,
                startFrame = 0,
                durationFrames = 120,
                beatIds = listOf("beat-1"),
                voiceProfileId = "primary",
                narrationRole = CreatorNarrationRole.PRIMARY
            )
        )
    )

    @Test
    fun exportsStandardOtioTracksClipsAndExplicitGaps() {
        val root = JSONObject(CreatorOpenTimelineIo.export(project()))
        assertEquals("Timeline.1", root.getString("OTIO_SCHEMA"))
        val tracks = root.getJSONObject("tracks").getJSONArray("children")
        assertEquals(2, tracks.length())
        val video = tracks.getJSONObject(0)
        assertEquals("Track.1", video.getString("OTIO_SCHEMA"))
        val items = video.getJSONArray("children")
        assertEquals("Clip.2", items.getJSONObject(0).getString("OTIO_SCHEMA"))
        assertEquals("Gap.1", items.getJSONObject(1).getString("OTIO_SCHEMA"))
        assertEquals("Clip.2", items.getJSONObject(2).getString("OTIO_SCHEMA"))
    }

    @Test
    fun exportThenImportPreservesDeadshotProjectContractAtRationalFrameRate() {
        val original = project()
        val encoded = CreatorOpenTimelineIo.export(original)
        assertEquals(original, CreatorOpenTimelineIo.importDocument(encoded))
    }

    @Test
    fun rejectsHandEditedOtioTimingThatNoLongerMatchesProjectMetadata() {
        val root = JSONObject(CreatorOpenTimelineIo.export(project()))
        val videoItems = root.getJSONObject("tracks").getJSONArray("children")
            .getJSONObject(0).getJSONArray("children")
        videoItems.getJSONObject(0).getJSONObject("source_range")
            .getJSONObject("duration").put("value", 39.0)
        val failure = runCatching { CreatorOpenTimelineIo.importDocument(root.toString()) }
        assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun rejectsGenericOtioWithoutDeadshotMetadataInsteadOfInventingTrustFields() {
        val generic = JSONObject()
            .put("OTIO_SCHEMA", "Timeline.1")
            .put("name", "external")
            .put("tracks", JSONObject().put("OTIO_SCHEMA", "Stack.1").put("children", org.json.JSONArray()))
        val failure = runCatching { CreatorOpenTimelineIo.importDocument(generic.toString()) }
        assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
    }
}
