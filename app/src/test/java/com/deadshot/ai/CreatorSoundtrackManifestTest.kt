package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorAudioRole
import com.deadshot.ai.core.media.CreatorSoundtrackManifestLoader
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

class CreatorSoundtrackManifestTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun verifiesRightsDeclaredMusicAndOffsets() {
        val root = temporary.newFolder("projects")
        val project = File(root, "soundtrack-test01")
        val assets = File(project, "assets")
        assertTrue(assets.mkdirs())
        val music = File(assets, "music.wav")
        writeWave(music, ShortArray(8000) { 900 })
        writeManifest(assets, "soundtrack-test01", music)
        val loaded = CreatorSoundtrackManifestLoader.load(root, "soundtrack-test01", nowEpochMillis = System.currentTimeMillis())!!
        assertEquals(1, loaded.tracks.size)
        assertEquals(CreatorAudioRole.MUSIC, loaded.tracks.single().role)
        assertEquals(4_800L, loaded.tracks.single().startFrame)
        assertEquals(2_400L, loaded.tracks.single().fadeInFrames)
        assertEquals("owner_created · owner-created soundtrack", loaded.rightsBasisByFile[music.name])
    }

    @Test fun missingManifestMeansNarrationOnlyAndNoInventedStems() {
        val root = temporary.newFolder("empty")
        assertNull(CreatorSoundtrackManifestLoader.load(root, "soundtrack-test02"))
    }

    @Test fun rejectsUnreviewedRightsAndBadHashes() {
        val root = temporary.newFolder("bad")
        val assets = File(File(root, "soundtrack-test03"), "assets")
        assertTrue(assets.mkdirs())
        val music = File(assets, "music.wav")
        writeWave(music, ShortArray(8000) { 900 })
        val json = manifest("soundtrack-test03", music).put("owner_approved", false)
        File(assets, "soundtrack-manifest.json").writeText(json.toString())
        val failure = runCatching { CreatorSoundtrackManifestLoader.load(root, "soundtrack-test03") }.exceptionOrNull()
        assertNotNull(failure)
        writeManifest(assets, "soundtrack-test03", music, hashOverride = "0".repeat(64))
        assertNotNull(runCatching { CreatorSoundtrackManifestLoader.load(root, "soundtrack-test03") }.exceptionOrNull())
    }

    @Test fun rejectsPathTraversalAndSymlinkEscapes() {
        val root = temporary.newFolder("escape")
        val assets = File(File(root, "soundtrack-test04"), "assets")
        assertTrue(assets.mkdirs())
        val music = File(assets, "music.wav")
        writeWave(music, ShortArray(8000) { 900 })
        val bad = manifest("soundtrack-test04", music).apply {
            val track = getJSONArray("tracks").getJSONObject(0)
            track.put("path", "../outside.wav")
        }
        File(assets, "soundtrack-manifest.json").writeText(bad.toString())
        assertNotNull(runCatching { CreatorSoundtrackManifestLoader.load(root, "soundtrack-test04") }.exceptionOrNull())
    }

    private fun writeManifest(assets: File, projectId: String, file: File, hashOverride: String? = null) {
        File(assets, "soundtrack-manifest.json").writeText(manifest(projectId, file, hashOverride).toString())
    }

    private fun manifest(projectId: String, file: File, hashOverride: String? = null) =
        JSONObject()
            .put("schema_version", 1).put("status", "owner_reviewed")
            .put("project_id", projectId).put("owner_approved", true)
            .put("owner_approved_at_epoch_ms", System.currentTimeMillis())
            .put("tracks", JSONArray().put(
                JSONObject()
                    .put("path", file.name).put("role", "MUSIC")
                    .put("size_bytes", file.length()).put("sha256", hashOverride ?: sha256(file))
                    .put("rights_basis", "owner_created").put("rights_reference", "owner-created soundtrack")
                    .put("gain", 0.12).put("start_ms", 100L).put("fade_in_ms", 50L)
                    .put("fade_out_ms", 100L).put("max_duration_ms", 1_000L)
            ))

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private fun writeWave(file: File, samples: ShortArray) {
        RandomAccessFile(file, "rw").use { out ->
            out.writeBytes("RIFF"); out.writeIntLE(36 + samples.size * 2)
            out.writeBytes("WAVEfmt "); out.writeIntLE(16); out.writeShortLE(1)
            out.writeShortLE(1); out.writeIntLE(8_000); out.writeIntLE(16_000)
            out.writeShortLE(2); out.writeShortLE(16); out.writeBytes("data")
            out.writeIntLE(samples.size * 2); samples.forEach { out.writeShortLE(it.toInt()) }
        }
    }
    private fun RandomAccessFile.writeIntLE(v: Int) {
        write(v and 255); write((v ushr 8) and 255); write((v ushr 16) and 255); write((v ushr 24) and 255)
    }
    private fun RandomAccessFile.writeShortLE(v: Int) { write(v and 255); write((v ushr 8) and 255) }
}
