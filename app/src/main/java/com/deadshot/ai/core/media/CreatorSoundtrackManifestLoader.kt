package com.deadshot.ai.core.media

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale

data class CreatorSoundtrackLoadResult(
    val tracks: List<CreatorAudioMixTrack>,
    val rightsBasisByFile: Map<String, String>,
    val manifestFile: File
)

/**
 * Loads owner-declared music, ambience and SFX stems from the project's private
 * assets directory. Every audio file is pinned by byte size + SHA-256 and must
 * have explicit rights metadata and owner review. This is an evidence intake
 * gate, not a legal determination or automatic licence verification.
 */
object CreatorSoundtrackManifestLoader {
    private const val MAX_MANIFEST_BYTES = 128 * 1024L
    private const val MAX_TRACKS = 24
    private const val MAX_TRACK_BYTES = 200L * 1024L * 1024L
    private const val MAX_TOTAL_BYTES = 500L * 1024L * 1024L
    private const val MAX_DURATION_MS = 4L * 60L * 60L * 1_000L
    private val safeRelativePath = Regex("^[A-Za-z0-9][A-Za-z0-9._/-]{0,179}$")
    private val validSha256 = Regex("^[a-fA-F0-9]{64}$")

    fun load(
        projectsRoot: File,
        projectId: String,
        outputSampleRate: Int = 48_000,
        nowEpochMillis: Long = System.currentTimeMillis()
    ): CreatorSoundtrackLoadResult? {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}")))
        require(outputSampleRate in 8_000..96_000)
        val projectRoot = File(projectsRoot, projectId).canonicalFile
        val assetsRoot = File(projectRoot, "assets").canonicalFile
        val manifest = File(assetsRoot, "soundtrack-manifest.json").canonicalFile
        if (!manifest.exists()) return null
        require(manifest.parentFile == assetsRoot && manifest.isFile && manifest.length() in 1..MAX_MANIFEST_BYTES) {
            "Soundtrack manifest is missing, oversized or outside the project assets directory."
        }
        val json = JSONObject(manifest.readText(Charsets.UTF_8))
        require(json.keys().asSequence().toSet() == setOf(
            "schema_version", "status", "project_id", "owner_approved",
            "owner_approved_at_epoch_ms", "tracks"
        )) { "Soundtrack manifest contains unknown or missing root fields." }
        require(json.getInt("schema_version") == 1 && json.getString("status") == "owner_reviewed") {
            "Soundtrack manifest schema or review status is unsupported."
        }
        require(json.getString("project_id") == projectId) {
            "Soundtrack manifest belongs to a different project."
        }
        require(json.getBoolean("owner_approved")) { "Owner rights review is required before mixing external stems." }
        val reviewedAt = json.getLong("owner_approved_at_epoch_ms")
        require(reviewedAt in 1L..nowEpochMillis) { "Soundtrack owner-review timestamp is invalid." }

        val array = json.getJSONArray("tracks")
        require(array.length() in 1..MAX_TRACKS) { "Soundtrack manifest must contain 1 to $MAX_TRACKS stems." }
        val result = mutableListOf<CreatorAudioMixTrack>()
        val rights = linkedMapOf<String, String>()
        val seenPaths = mutableSetOf<String>()
        var totalBytes = 0L

        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            require(item.keys().asSequence().toSet() == setOf(
                "path", "role", "size_bytes", "sha256", "rights_basis",
                "rights_reference", "gain", "start_ms", "fade_in_ms",
                "fade_out_ms", "max_duration_ms"
            )) { "Soundtrack track $index contains unknown or missing fields." }
            val relative = item.getString("path")
            require(safeRelativePath.matches(relative) && !relative.contains("..") &&
                !relative.startsWith("/") && !relative.contains("//")) {
                "Soundtrack track $index has an unsafe relative path."
            }
            require(seenPaths.add(relative)) { "Soundtrack manifest repeats an audio path." }
            val file = File(assetsRoot, relative).canonicalFile
            require(file.toPath().startsWith(assetsRoot.toPath()) && file != assetsRoot) {
                "Soundtrack track $index escapes project assets."
            }
            val expectedSize = item.getLong("size_bytes")
            require(expectedSize in 44L..MAX_TRACK_BYTES && file.isFile && file.canRead() && file.length() == expectedSize) {
                "Soundtrack file '$relative' is missing or its size changed."
            }
            totalBytes = Math.addExact(totalBytes, expectedSize)
            require(totalBytes <= MAX_TOTAL_BYTES) { "Soundtrack stems exceed the 500 MiB project limit." }
            val expectedHash = item.getString("sha256")
            require(validSha256.matches(expectedHash) && sha256(file).equals(expectedHash, true)) {
                "Soundtrack file '$relative' failed SHA-256 verification."
            }

            val role = when (item.getString("role").uppercase(Locale.ROOT)) {
                "MUSIC" -> CreatorAudioRole.MUSIC
                "AMBIENCE" -> CreatorAudioRole.AMBIENCE
                "SOUND_EFFECT" -> CreatorAudioRole.SOUND_EFFECT
                else -> throw IllegalArgumentException("Soundtrack role must be MUSIC, AMBIENCE or SOUND_EFFECT.")
            }
            val basis = item.getString("rights_basis")
            require(basis in RIGHTS_BASES) { "Soundtrack rights basis is unsupported for '$relative'." }
            val reference = item.getString("rights_reference").trim()
            require(reference.isNotBlank() && reference.length <= 1_024) {
                "A rights/source reference is required for '$relative'."
            }
            val gain = item.getDouble("gain").toFloat()
            require(gain.isFinite() && gain in 0f..4f) { "Soundtrack gain is outside 0..4." }
            val startMs = item.getLong("start_ms")
            val fadeInMs = item.getLong("fade_in_ms")
            val fadeOutMs = item.getLong("fade_out_ms")
            val maxDurationMs = item.getLong("max_duration_ms")
            require(startMs in 0..MAX_DURATION_MS && fadeInMs in 0..MAX_DURATION_MS &&
                fadeOutMs in 0..MAX_DURATION_MS && maxDurationMs in 1..MAX_DURATION_MS) {
                "Soundtrack timing values are outside supported limits."
            }
            val wav = CreatorPcmWavReader.inspect(file)
            require(wav.sampleRate in 8_000..96_000 && wav.channels in 1..2 && wav.bitsPerSample == 16) {
                "Soundtrack stems must be 16-bit mono/stereo PCM WAV."
            }
            result += CreatorAudioMixTrack(
                file = file,
                role = role,
                startFrame = millisToFrames(startMs, outputSampleRate),
                gain = gain,
                fadeInFrames = millisToFrames(fadeInMs, outputSampleRate),
                fadeOutFrames = millisToFrames(fadeOutMs, outputSampleRate),
                maxDurationFrames = millisToFrames(maxDurationMs, outputSampleRate)
            )
            rights[file.name] = "$basis · $reference"
        }
        return CreatorSoundtrackLoadResult(result, rights, manifest)
    }

    fun writeMasterReceipt(
        projectsRoot: File,
        projectId: String,
        masteredFile: File,
        sampleRate: Int,
        includedExternalTrackCount: Int
    ) {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}")))
        require(sampleRate in 8_000..96_000 && includedExternalTrackCount in 0..MAX_TRACKS)
        val audioRoot = File(projectsRoot, "$projectId/generated/audio").canonicalFile
        val source = masteredFile.canonicalFile
        require(source.parentFile == audioRoot && source.isFile && source.length() >= 44L) {
            "Soundtrack master must be an audio artifact inside the project output directory."
        }
        val format = CreatorPcmWavReader.inspect(source)
        require(format.sampleRate == sampleRate && format.channels == 2 && format.bitsPerSample == 16) {
            "Soundtrack master output format is invalid."
        }
        val json = JSONObject()
            .put("schema_version", 1)
            .put("project_id", projectId)
            .put("path", source.name)
            .put("size_bytes", source.length())
            .put("sha256", sha256(source))
            .put("sample_rate", sampleRate)
            .put("channels", format.channels)
            .put("bits_per_sample", format.bitsPerSample)
            .put("included_external_track_count", includedExternalTrackCount)
            .put("created_at_epoch_ms", System.currentTimeMillis())
        val destination = File(audioRoot, "soundtrack-master-receipt.json")
        val temporary = File.createTempFile(".soundtrack-receipt-", ".tmp", audioRoot)
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(json.toString().toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                java.nio.file.Files.move(
                    temporary.toPath(), destination.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: Exception) {
                java.nio.file.Files.move(
                    temporary.toPath(), destination.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    /** Returns a single verified pre-mixed track for the MP4 renderer, or null if no receipt exists. */
    fun loadVerifiedMasterTrack(projectsRoot: File, projectId: String): CreatorAudioMixTrack? {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}")))
        val audioRoot = File(projectsRoot, "$projectId/generated/audio").canonicalFile
        val receipt = File(audioRoot, "soundtrack-master-receipt.json").canonicalFile
        if (!receipt.exists()) return null
        require(receipt.parentFile == audioRoot && receipt.isFile && receipt.length() in 1..16_384) {
            "Soundtrack master receipt is invalid."
        }
        val json = JSONObject(receipt.readText(Charsets.UTF_8))
        require(json.getInt("schema_version") == 1 && json.getString("project_id") == projectId) {
            "Soundtrack receipt schema or project identity is invalid."
        }
        val relative = json.getString("path")
        require(relative == "narration-master.wav") { "Soundtrack receipt contains an unexpected master path." }
        val file = File(audioRoot, relative).canonicalFile
        require(file.parentFile == audioRoot && file.isFile &&
            file.length() == json.getLong("size_bytes") &&
            sha256(file).equals(json.getString("sha256"), true)) {
            "Soundtrack master changed after its receipt was written."
        }
        val format = CreatorPcmWavReader.inspect(file)
        require(format.sampleRate == json.getInt("sample_rate") &&
            format.channels == 2 && format.bitsPerSample == 16) {
            "Soundtrack master format differs from its receipt."
        }
        return CreatorAudioMixTrack(file = file, role = CreatorAudioRole.NARRATION)
    }

    private fun millisToFrames(milliseconds: Long, sampleRate: Int): Long =
        Math.multiplyExact(milliseconds, sampleRate.toLong()) / 1_000L

    private fun sha256(file: File): String = FileInputStream(file).use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    private val RIGHTS_BASES = setOf(
        "owner_created", "licensed", "public_domain", "cc0", "cc_by", "cc_by_sa"
    )
}
