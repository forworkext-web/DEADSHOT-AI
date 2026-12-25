package com.deadshot.ai

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.deadshot.ai.core.media.*
import com.deadshot.ai.core.skills.CreatorQualityControllerSkill
import com.deadshot.ai.core.workflow.CreatorProjectDataProtector
import com.deadshot.ai.core.workflow.CreatorProjectHistoryStore
import com.deadshot.ai.core.workflow.CreatorProjectRecord
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * Runs the real Android MediaCodec/MediaMuxer preview + final export engines for
 * one documentary and three Shorts, then verifies the separate-file delivery set.
 * Content/audio are deterministic test fixtures; this is a codec/pipeline smoke test,
 * not a claim that a real topic has been researched or narrated.
 */
@RunWith(AndroidJUnit4::class)
class CreatorFourVideoMediaPipelineInstrumentedTest {
    private class TestProtector : CreatorProjectDataProtector {
        override fun encrypt(plaintext: ByteArray): ByteArray = plaintext.reversedArray()
        override fun decrypt(ciphertext: ByteArray): ByteArray = ciphertext.reversedArray()
    }

    private data class RenderedVideo(
        val projectId: String,
        val file: File,
        val sha256: String,
        val timelineSha256: String,
        val previewSha256: String
    )

    @Test
    fun realAndroidCodecsRenderFourMp4sAndDeliveryStoreCopiesSeparateFiles() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = File(context.cacheDir, "deadshot-four-video-media-${System.currentTimeMillis()}")
        assertTrue(root.mkdirs())
        try {
            val projectsRoot = File(root, "creator-projects")
            assertTrue(projectsRoot.mkdirs())
            val protector = TestProtector()
            val previewStore = CreatorPreviewArtifactStore(projectsRoot, protector)
            val specs = listOf(
                "fixture-documentary" to "Test documentary",
                "fixture-short-one" to "Test Short One",
                "fixture-short-two" to "Test Short Two",
                "fixture-short-three" to "Test Short Three"
            )
            val finals = specs.mapIndexed { index, (projectId, title) ->
                val projectRoot = File(projectsRoot, projectId)
                val audioDirectory = File(projectRoot, "generated/narration").apply { assertTrue(mkdirs()) }
                val wav = File(audioDirectory, "fixture-narration.wav")
                writePcm16Wav(wav, sampleRate = 48_000, samples = sineSamples(96_000, 440.0 + index * 55.0))
                val claimId = "fixture_claim_$index"
                val timeline = timeline(projectId, title, claimId)
                val trust = CreatorTimelineTrustContext(verifiedClaimIds = setOf(claimId))
                val audio = listOf(CreatorAudioMixTrack(wav, CreatorAudioRole.NARRATION))
                val previewFile = File(projectRoot, "review-preview.mp4")
                val preview = CreatorMp4PreviewPipeline().renderPreview(
                    project = timeline,
                    trust = trust,
                    audioTracks = audio,
                    destination = previewFile
                )
                assertTrue(preview.file.isFile && preview.file.length() > 1_024L)
                val approval = preview.approveByOwner()
                val exportDirectory = File(projectRoot, "generated/exports").apply { assertTrue(mkdirs()) }
                val finalFile = File(exportDirectory, "final-${index + 1}.mp4")
                val final = CreatorMp4ExportPipeline().exportFinal(
                    project = timeline,
                    trust = trust,
                    audioTracks = audio,
                    approval = approval,
                    destination = finalFile
                )
                assertTrue(final.file.isFile && final.sizeBytes > 4_096L)
                assertEquals(640, final.width)
                assertEquals(360, final.height)
                assertEquals(30, final.frameRate)
                val independent = CreatorIndependentMediaQa().inspectStandalone(final.file)
                assertTrue("QA issues for $projectId: ${independent.issues}", independent.passed && independent.issues.isEmpty())
                assertEquals(final.sha256, independent.sha256)
                val projectQa = CreatorIndependentMediaQa().inspect(timeline, trust, final)
                assertTrue("Timeline QA issues for $projectId: ${projectQa.issues}", projectQa.passed && projectQa.issues.isEmpty())
                previewStore.saveFinal(projectId, preview.timelineSha256, preview.sha256, projectQa)
                RenderedVideo(projectId, final.file, final.sha256, preview.timelineSha256, preview.sha256)
            }

            val thumbnailsDirectory = File(projectsRoot, "fixture-documentary/generated/thumbnails")
            assertTrue(thumbnailsDirectory.mkdirs())
            val thumbnails = (1..3).map { index ->
                val file = File(thumbnailsDirectory, "thumbnail-${index.toString().padStart(2, '0')}.png")
                val bitmap = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
                try {
                    val pixels = IntArray(64 * 36) { pixel ->
                        val x = pixel % 64
                        val y = pixel / 64
                        (0xff shl 24) or ((x * index * 3 and 0xff) shl 16) or
                            ((y * 5 and 0xff) shl 8) or (index * 40 and 0xff)
                    }
                    bitmap.setPixels(pixels, 0, 64, 0, 0, 64, 36)
                    file.outputStream().use { output ->
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                    }
                } finally {
                    bitmap.recycle()
                }
                file
            }

            val history = CreatorProjectHistoryStore(File(root, "history"), protector)
            history.save(CreatorProjectRecord(
                id = "fixture-documentary",
                title = "Test documentary",
                format = "YouTube Documentary",
                topic = "Synthetic codec integration fixture",
                status = "COMPLETED",
                content = "Deterministic Android media pipeline test."
            ))
            val qualityReport = CreatorQualityControllerSkill(
                projectsRootDirectory = projectsRoot,
                previewArtifacts = previewStore,
                projectHistory = history,
                independentQa = CreatorIndependentMediaQa()
            ).auditFourVideos(
                documentaryProjectId = finals.first().projectId,
                documentarySha256 = finals.first().sha256,
                shorts = finals.drop(1).map { it.projectId to it.sha256 }
            ).getOrThrow()
            assertTrue(qualityReport.contains("Status: PASS"))
            assertTrue(qualityReport.contains("Short 3 reopened and passed independent"))

            val delivery = CreatorDeliveryArtifactStore(projectsRoot).create(
                projectId = "fixture-documentary",
                documentary = finals.first().file,
                shorts = finals.drop(1).map { it.file },
                metadataText = "DEADSHOT FOUR-VIDEO INTEGRATION FIXTURE\nDocumentary + three Shorts\nNo public claims or publication.",
                thumbnails = thumbnails
            )
            assertEquals(7, delivery.artifacts.size)
            assertTrue(delivery.manifest.isFile)
            assertTrue(File(delivery.directory, "documentary/final-documentary.mp4").isFile)
            assertTrue((1..3).all { File(delivery.directory, "shorts/short-${it.toString().padStart(2, '0')}.mp4").isFile })
            assertTrue((1..3).all { File(delivery.directory, "thumbnails/thumbnail-${it.toString().padStart(2, '0')}.png").isFile })
            assertTrue(File(delivery.directory, "metadata/Creator-Metadata.txt").isFile)
            val manifest = JSONObject(delivery.manifest.readText())
            assertEquals(JSONObject.NULL, manifest.opt("archive"))
            assertEquals(8, manifest.getJSONArray("artifacts").length())
            assertTrue(delivery.directory.walkTopDown().none { it.isFile && it.extension.equals("zip", true) })
        } finally {
            root.deleteRecursively()
        }
    }

    private fun timeline(projectId: String, title: String, claimId: String) = CreatorTimelineProject(
        id = projectId,
        title = title,
        canvas = CreatorTimelineCanvas(width = 640, height = 360, frameRateNumerator = 30, frameRateDenominator = 1),
        durationFrames = 60,
        primaryNarratorId = "fixture-primary-voice",
        narrationBeats = listOf(CreatorNarrationBeat("beat-1", 0, 60, listOf(claimId))),
        assets = emptyList(),
        clips = listOf(
            CreatorTimelineClip(
                id = "visual-1",
                track = CreatorTimelineTrack.TYPOGRAPHY,
                startFrame = 0,
                durationFrames = 60,
                beatIds = listOf("beat-1"),
                claimIds = listOf(claimId),
                visualTreatment = CreatorVisualTreatment.KINETIC_TYPOGRAPHY,
                motionDescription = "Reveal the test headline with a restrained upward movement.",
                headlineText = "Verified evidence",
                supportingText = "A complete local render pipeline."
            ),
            CreatorTimelineClip(
                id = "narration-1",
                track = CreatorTimelineTrack.NARRATION,
                startFrame = 0,
                durationFrames = 60,
                beatIds = listOf("beat-1"),
                claimIds = listOf(claimId),
                voiceProfileId = "fixture-primary-voice",
                narrationRole = CreatorNarrationRole.PRIMARY
            )
        )
    )

    private fun sineSamples(count: Int, frequency: Double): ShortArray =
        ShortArray(count) { index ->
            (sin(2.0 * PI * frequency * index / 48_000.0) * 2_500.0).toInt().toShort()
        }

    private fun writePcm16Wav(file: File, sampleRate: Int, samples: ShortArray) {
        val dataBytes = samples.size * 2
        val header = ByteArray(44)
        fun ascii(offset: Int, value: String) { value.toByteArray(Charsets.US_ASCII).copyInto(header, offset) }
        fun u16(offset: Int, value: Int) {
            header[offset] = value.toByte()
            header[offset + 1] = (value shr 8).toByte()
        }
        fun u32(offset: Int, value: Int) {
            repeat(4) { header[offset + it] = (value shr (8 * it)).toByte() }
        }
        ascii(0, "RIFF"); u32(4, 36 + dataBytes); ascii(8, "WAVE")
        ascii(12, "fmt "); u32(16, 16); u16(20, 1); u16(22, 1)
        u32(24, sampleRate); u32(28, sampleRate * 2); u16(32, 2); u16(34, 16)
        ascii(36, "data"); u32(40, dataBytes)
        file.outputStream().use { output ->
            output.write(header)
            val buffer = ByteArray(16 * 1024)
            var offset = 0
            while (offset < samples.size) {
                val count = minOf(buffer.size / 2, samples.size - offset)
                repeat(count) { index ->
                    val sample = samples[offset + index].toInt()
                    buffer[index * 2] = sample.toByte()
                    buffer[index * 2 + 1] = (sample shr 8).toByte()
                }
                output.write(buffer, 0, count * 2)
                offset += count
            }
        }
    }
}
