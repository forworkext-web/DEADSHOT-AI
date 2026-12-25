package com.deadshot.ai.core.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class CreatorProceduralSoundscape(
    val tracks: List<CreatorAudioMixTrack>,
    val manifest: File,
    val generatedTrackCount: Int,
    val durationMillis: Long
)

/** Original deterministic PCM music, ambience and transition accents; no sampled recordings. */
class CreatorProceduralSoundscapeEngine(
    private val projectsRootDirectory: File,
    private val sampleRate: Int = SAMPLE_RATE
) {
    suspend fun generate(projectId: String, durationMillis: Long, seedText: String): CreatorProceduralSoundscape =
        withContext(Dispatchers.IO) {
            require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Invalid Creator project ID." }
            require(durationMillis in MIN_DURATION_MS..MAX_DURATION_MS) {
                "Procedural soundscape duration must be between 1 second and 30 minutes."
            }
            require(seedText.isNotBlank() && seedText.length <= 2_000)
            require(sampleRate in 8_000..48_000)
            val root = File(projectsRootDirectory, projectId).canonicalFile
            val output = File(root, "generated/audio").canonicalFile
            require(output.toPath().startsWith(root.toPath())) { "Soundscape output escaped the private project directory." }
            if (!output.exists() && !output.mkdirs()) error("Could not create procedural soundscape directory.")
            val frames = durationMillis * sampleRate / 1_000L
            val seed = seedText.hashCode().toLong() xor projectId.hashCode().toLong()
            val music = File(output, "procedural-music-bed.wav")
            val ambience = File(output, "procedural-ambience-bed.wav")
            writeBed(music, frames, seed, true)
            writeBed(ambience, frames, seed xor 0x5deece66dL, false)
            val tracks = mutableListOf(
                CreatorAudioMixTrack(music, CreatorAudioRole.MUSIC, gain = 0.72f,
                    fadeInFrames = sampleRate.toLong() * 3, fadeOutFrames = sampleRate.toLong() * 5),
                CreatorAudioMixTrack(ambience, CreatorAudioRole.AMBIENCE, gain = 0.62f,
                    fadeInFrames = sampleRate.toLong() * 4, fadeOutFrames = sampleRate.toLong() * 5)
            )
            val accentCount = min(12, max(1, (durationMillis / 90_000L).toInt() + 1))
            val files = mutableListOf(music to "MUSIC", ambience to "AMBIENCE")
            repeat(accentCount) { index ->
                currentCoroutineContext().ensureActive()
                val accent = File(output, "procedural-transition-%02d.wav".format(index + 1))
                writeChime(accent, index)
                val mixFrames = durationMillis * MIX_SAMPLE_RATE / 1_000L
                val start = if (accentCount == 1) mixFrames / 2 else mixFrames * (index + 1L) / (accentCount + 1L)
                tracks += CreatorAudioMixTrack(accent, CreatorAudioRole.SOUND_EFFECT,
                    startFrame = start, gain = 0.24f, fadeInFrames = MIX_SAMPLE_RATE / 20L,
                    fadeOutFrames = MIX_SAMPLE_RATE.toLong() * 2)
                files += accent to "SOUND_EFFECT"
            }
            val entries = JSONArray()
            files.forEach { (file, role) ->
                entries.put(JSONObject()
                    .put("path", file.name)
                    .put("role", role)
                    .put("size_bytes", file.length())
                    .put("sha256", sha256(file))
                    .put("sample_rate_hz", sampleRate)
                    .put("channels", 1)
                    .put("rights_basis", "owner_created")
                    .put("rights_status", "original_generated_pending_owner_review")
                    .put("source_reference", "DEADSHOT deterministic procedural soundscape engine v1"))
            }
            val manifest = File(output, "procedural-soundscape-manifest.json")
            val json = JSONObject()
                .put("schema_version", 1)
                .put("project_id", projectId)
                .put("generator", "deadshot-procedural-soundscape-v1")
                .put("seed_sha256", sha256(seedText.toByteArray(Charsets.UTF_8)))
                .put("duration_ms", durationMillis)
                .put("sample_rate_hz", sampleRate)
                .put("channels", 1)
                .put("rights_status", "original_generated_pending_owner_review")
                .put("owner_review_required_before_final_export", true)
                .put("tracks", entries)
            atomicWrite(manifest, (json.toString(2) + "\n").toByteArray(Charsets.UTF_8))
            CreatorProceduralSoundscape(tracks, manifest, tracks.size, durationMillis)
        }

    private suspend fun writeBed(file: File, frames: Long, initialSeed: Long, music: Boolean) {
        val temporary = File.createTempFile(".${file.name}.", ".part", file.parentFile)
        var state = if (initialSeed == 0L) 0x2545f4914f6cdd1dL else initialSeed
        var lowPass = 0.0
        try {
            RandomAccessFile(temporary, "rw").use { out ->
                out.write(wavHeader(0L))
                val block = ByteArray(8_192)
                var frame = 0L
                while (frame < frames) {
                    currentCoroutineContext().ensureActive()
                    val count = min(4_096L, frames - frame).toInt()
                    for (i in 0 until count) {
                        val time = (frame + i).toDouble() / sampleRate
                        val edge = (min(1.0, time / 2.5) *
                            min(1.0, (frames - frame - i).toDouble() / sampleRate / 4.0)).coerceIn(0.0, 1.0)
                        val sample = if (music) {
                            val roots = doubleArrayOf(110.0, 146.83, 164.81, 130.81)
                            val root = roots[(time / 12.0).toInt() % roots.size]
                            val phase = 2.0 * PI * time
                            val pulse = 0.82 + 0.18 * sin(2.0 * PI * 0.11 * time)
                            (sin(phase * root) * 0.030 + sin(phase * root * 1.5) * 0.014 +
                                sin(phase * root * 2.0) * 0.007 +
                                sin(phase * root * 3.0 + sin(time * 0.17)) * 0.0025) * pulse * edge
                        } else {
                            state = xorshift(state)
                            val white = ((state ushr 40).toInt() / 8_388_608.0) - 1.0
                            lowPass += 0.018 * (white - lowPass)
                            (lowPass * 0.018 + sin(2.0 * PI * 55.0 * time) * 0.010 +
                                sin(2.0 * PI * 82.41 * time) * 0.006) * edge
                        }
                        val pcm = (sample.coerceIn(-0.9, 0.9) * 32767.0).toInt()
                        block[i * 2] = pcm.toByte()
                        block[i * 2 + 1] = (pcm shr 8).toByte()
                    }
                    out.write(block, 0, count * 2)
                    frame += count
                }
                out.seek(0)
                out.write(wavHeader(frames * 2L))
                out.fd.sync()
            }
            atomicMove(temporary, file)
        } finally { temporary.delete() }
    }

    private suspend fun writeChime(file: File, index: Int) {
        val frames = sampleRate.toLong() * 2L
        val temporary = File.createTempFile(".${file.name}.", ".part", file.parentFile)
        try {
            RandomAccessFile(temporary, "rw").use { out ->
                out.write(wavHeader(0L))
                val block = ByteArray(2_048)
                val frequencies = doubleArrayOf(523.25, 659.25, 783.99, 987.77)
                val base = frequencies[index % frequencies.size]
                var frame = 0L
                while (frame < frames) {
                    currentCoroutineContext().ensureActive()
                    val count = min(1_024L, frames - frame).toInt()
                    for (i in 0 until count) {
                        val time = (frame + i).toDouble() / sampleRate
                        val envelope = exp(-2.8 * time) * min(1.0, time / 0.035)
                        val sample = (sin(2.0 * PI * base * time) * 0.18 +
                            sin(2.0 * PI * base * 1.25 * time) * 0.06) * envelope
                        val pcm = (sample.coerceIn(-0.8, 0.8) * 32767.0).toInt()
                        block[i * 2] = pcm.toByte()
                        block[i * 2 + 1] = (pcm shr 8).toByte()
                    }
                    out.write(block, 0, count * 2)
                    frame += count
                }
                out.seek(0)
                out.write(wavHeader(frames * 2L))
                out.fd.sync()
            }
            atomicMove(temporary, file)
        } finally { temporary.delete() }
    }

    private fun wavHeader(dataBytes: Long): ByteArray {
        val header = ByteArray(44)
        fun ascii(offset: Int, value: String) = value.toByteArray(Charsets.US_ASCII).copyInto(header, offset)
        fun u16(offset: Int, value: Int) { header[offset] = value.toByte(); header[offset + 1] = (value shr 8).toByte() }
        fun u32(offset: Int, value: Long) { repeat(4) { header[offset + it] = (value shr (it * 8)).toByte() } }
        ascii(0, "RIFF"); u32(4, 36L + dataBytes); ascii(8, "WAVE")
        ascii(12, "fmt "); u32(16, 16L); u16(20, 1); u16(22, 1)
        u32(24, sampleRate.toLong()); u32(28, sampleRate.toLong() * 2L)
        u16(32, 2); u16(34, 16); ascii(36, "data"); u32(40, dataBytes)
        return header
    }

    private fun atomicWrite(destination: File, bytes: ByteArray) {
        val temporary = File.createTempFile(".${destination.name}.", ".part", destination.parentFile)
        try {
            FileOutputStream(temporary).use { stream -> stream.write(bytes); stream.fd.sync() }
            atomicMove(temporary, destination)
        } finally { temporary.delete() }
    }

    private fun atomicMove(source: File, destination: File) {
        try {
            java.nio.file.Files.move(source.toPath(), destination.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            java.nio.file.Files.move(source.toPath(), destination.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun sha256(file: File): String = file.inputStream().use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun xorshift(value: Long): Long {
        var x = value
        x = x xor (x shl 13); x = x xor (x ushr 7); x = x xor (x shl 17)
        return x
    }

    private companion object {
        const val SAMPLE_RATE = 24_000
        const val MIX_SAMPLE_RATE = 48_000
        const val MIN_DURATION_MS = 1_000L
        const val MAX_DURATION_MS = 30L * 60L * 1_000L
    }
}
