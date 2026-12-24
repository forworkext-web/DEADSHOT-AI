package com.deadshot.ai.core.media

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class CreatorSoundtrackImportSpec(
    val role: CreatorAudioRole,
    val rightsBasis: String,
    val rightsReference: String,
    val gain: Float = 0.15f,
    val startMillis: Long = 0L,
    val fadeInMillis: Long = 500L,
    val fadeOutMillis: Long = 1_000L,
    val maxDurationMillis: Long = 15L * 60L * 1_000L
)

data class CreatorSoundtrackImportedTrack(
    val path: String,
    val role: String,
    val sizeBytes: Long,
    val sha256: String,
    val rightsBasis: String,
    val rightsReference: String,
    val gain: Double,
    val startMillis: Long,
    val fadeInMillis: Long,
    val fadeOutMillis: Long,
    val maxDurationMillis: Long
)

data class CreatorSoundtrackImportStatus(
    val tracks: List<CreatorSoundtrackImportedTrack>,
    val ownerApproved: Boolean,
    val ownerApprovedAtEpochMillis: Long
)

/**
 * Imports owner-selected WAV stems into app-private Creator storage.
 * Every import invalidates the existing approval; the complete new manifest
 * must be reviewed and explicitly approved before the mixer can consume it.
 */
class CreatorSoundtrackImportStore(
    context: Context,
    projectsRootDirectory: File
) {
    private val appContext = context.applicationContext
    private val projectsRoot = projectsRootDirectory.canonicalFile
    private val maxTrackBytes = 200L * 1024L * 1024L
    private val maxTotalBytes = 500L * 1024L * 1024L
    private val maxTracks = 24
    private val allowedRights = setOf("owner_created", "licensed", "public_domain", "cc0", "cc_by", "cc_by_sa")

    suspend fun importWav(
        projectId: String,
        source: Uri,
        spec: CreatorSoundtrackImportSpec
    ): CreatorSoundtrackImportStatus = withContext(Dispatchers.IO) {
        validateProjectId(projectId)
        require(source.scheme == ContentResolver.SCHEME_CONTENT || source.scheme == ContentResolver.SCHEME_FILE) {
            "Choose an audio document from Android's file picker."
        }
        validateSpec(spec)
        val projectRoot = File(projectsRoot, projectId).canonicalFile
        require(projectRoot.toPath().startsWith(projectsRoot.toPath())) { "Project directory escaped private storage." }
        val assetsRoot = File(projectRoot, "assets").canonicalFile
        val audioDirectory = File(assetsRoot, "soundtrack").canonicalFile
        ensureDirectory(assetsRoot)
        ensureDirectory(audioDirectory)
        require(audioDirectory.toPath().startsWith(assetsRoot.toPath())) { "Soundtrack folder escaped project assets." }

        val current = readManifest(projectId, assetsRoot)
        require((current?.tracks?.size ?: 0) < maxTracks) { "A project can contain at most $maxTracks soundtrack stems." }
        val currentBytes = current?.tracks?.sumOf { it.sizeBytes } ?: 0L
        require(currentBytes < maxTotalBytes) { "Soundtrack project is already at its total size limit." }

        val target = File(audioDirectory, "stem-${UUID.randomUUID().toString().replace("-", "")}.wav")
        val temporary = File.createTempFile(".soundtrack-import-", ".part", audioDirectory)
        try {
            val input = appContext.contentResolver.openInputStream(source)
                ?: throw IOException("Android could not open the selected audio document.")
            input.use { sourceStream ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (true) {
                        val count = sourceStream.read(buffer)
                        if (count < 0) break
                        copied += count
                        require(copied <= maxTrackBytes && currentBytes + copied <= maxTotalBytes) {
                            "Soundtrack stem exceeds the per-file or project size limit."
                        }
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
            require(temporary.length() >= 44L) { "Selected audio is too small to be a PCM WAV." }
            val wav = CreatorPcmWavReader.inspect(temporary)
            require(wav.sampleRate in 8_000..96_000 && wav.channels in 1..2 && wav.bitsPerSample == 16) {
                "Only 16-bit mono/stereo PCM WAV stems between 8 and 96 kHz are supported."
            }
            val hash = sha256(temporary)
            if (!temporary.renameTo(target)) throw IOException("Could not move the verified WAV into private soundtrack storage.")
            val relative = "soundtrack/${target.name}"
            val entry = CreatorSoundtrackImportedTrack(
                path = relative, role = spec.role.name, sizeBytes = target.length(), sha256 = hash,
                rightsBasis = spec.rightsBasis, rightsReference = spec.rightsReference.trim(),
                gain = spec.gain.toDouble(), startMillis = spec.startMillis,
                fadeInMillis = spec.fadeInMillis, fadeOutMillis = spec.fadeOutMillis,
                maxDurationMillis = spec.maxDurationMillis
            )
            val tracks = JSONArray()
            current?.tracks?.forEach { old -> tracks.put(old.toJson()) }
            tracks.put(entry.toJson())
            // Remove the old mixed output before committing a changed manifest,
            // so a failed invalidation cannot leave a new manifest paired with a stale mix.
            invalidatePriorMix(projectId)
            writeManifest(projectId, assetsRoot, tracks, ownerApproved = false, ownerApprovedAt = 0L)
            readManifest(projectId, assetsRoot)!!
        } catch (error: Exception) {
            if (target.exists()) target.delete()
            throw error
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    suspend fun approveCurrentManifest(projectId: String): CreatorSoundtrackImportStatus =
        withContext(Dispatchers.IO) {
            validateProjectId(projectId)
            val assetsRoot = File(File(projectsRoot, projectId), "assets").canonicalFile
            val current = readManifest(projectId, assetsRoot)
                ?: throw IllegalStateException("No soundtrack stems have been imported.")
            require(current.tracks.isNotEmpty()) { "No soundtrack stems are available to approve." }
            current.tracks.forEach { track ->
                require(track.rightsBasis in allowedRights && track.rightsReference.isNotBlank()) {
                    "Every soundtrack stem needs an explicit rights basis and reference."
                }
                val file = File(assetsRoot, track.path).canonicalFile
                require(file.toPath().startsWith(assetsRoot.toPath()) && file.isFile &&
                    file.length() == track.sizeBytes && sha256(file).equals(track.sha256, true)
                ) { "A soundtrack stem is missing or changed; approval was refused." }
                val wav = CreatorPcmWavReader.inspect(file)
                require(wav.bitsPerSample == 16 && wav.channels in 1..2) {
                    "A soundtrack stem no longer matches the supported PCM WAV format."
                }
            }
            writeManifest(
                projectId, assetsRoot,
                JSONArray().also { array -> current.tracks.forEach { array.put(it.toJson()) } },
                ownerApproved = true, ownerApprovedAt = System.currentTimeMillis()
            )
            readManifest(projectId, assetsRoot)!!
        }

    suspend fun status(projectId: String): CreatorSoundtrackImportStatus? =
        withContext(Dispatchers.IO) {
            validateProjectId(projectId)
            val assetsRoot = File(File(projectsRoot, projectId), "assets").canonicalFile
            readManifest(projectId, assetsRoot)
        }


    /** A new stem invalidates the previously mixed WAV and its receipt. */
    private fun invalidatePriorMix(projectId: String) {
        val audioRoot = File(projectsRoot, "$projectId/generated/audio").canonicalFile
        if (!audioRoot.exists()) return
        require(audioRoot.toPath().startsWith(projectsRoot.toPath())) {
            "Previous soundtrack output escaped private Creator storage."
        }
        listOf("narration-mix.wav", "narration-master.wav", "soundtrack-master-receipt.json")
            .forEach { name ->
                val file = File(audioRoot, name)
                if (file.exists() && !file.delete()) {
                    throw IOException("Could not invalidate the previous soundtrack master artifact: $name")
                }
            }
    }

    private fun validateSpec(spec: CreatorSoundtrackImportSpec) {
        require(spec.role in setOf(CreatorAudioRole.MUSIC, CreatorAudioRole.AMBIENCE, CreatorAudioRole.SOUND_EFFECT))
        require(spec.rightsBasis in allowedRights) { "Unsupported soundtrack rights basis." }
        require(spec.rightsReference.isNotBlank() && spec.rightsReference.length <= 1_024) {
            "Rights/source reference is required (URL, licence ID or owner-created declaration)."
        }
        require(spec.gain.isFinite() && spec.gain in 0f..4f) { "Track gain must be between 0 and 4." }
        require(spec.startMillis in 0..MAX_DURATION_MS &&
            spec.fadeInMillis in 0..MAX_DURATION_MS && spec.fadeOutMillis in 0..MAX_DURATION_MS &&
            spec.maxDurationMillis in 1..MAX_DURATION_MS
        ) { "Soundtrack timing is outside the four-hour bound." }
    }

    private fun writeManifest(
        projectId: String,
        assetsRoot: File,
        tracks: JSONArray,
        ownerApproved: Boolean,
        ownerApprovedAt: Long
    ) {
        val json = JSONObject()
            .put("schema_version", 1)
            .put("status", if (ownerApproved) "owner_reviewed" else "pending_owner_review")
            .put("project_id", projectId)
            .put("owner_approved", ownerApproved)
            .put("owner_approved_at_epoch_ms", ownerApprovedAt)
            .put("tracks", tracks)
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_MANIFEST_BYTES) { "Soundtrack manifest exceeds its size limit." }
        val manifest = File(assetsRoot, "soundtrack-manifest.json")
        val temporary = File.createTempFile(".soundtrack-manifest-", ".tmp", assetsRoot)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            try {
                Files.move(temporary.toPath(), manifest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                Files.move(temporary.toPath(), manifest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun readManifest(projectId: String, assetsRoot: File): CreatorSoundtrackImportStatus? {
        val file = File(assetsRoot, "soundtrack-manifest.json").canonicalFile
        if (!file.exists()) return null
        require(file.parentFile == assetsRoot && file.isFile && file.length() in 1..MAX_MANIFEST_BYTES.toLong()) {
            "Existing soundtrack manifest is invalid or outside the project assets directory."
        }
        val json = JSONObject(file.readText(Charsets.UTF_8))
        require(json.getInt("schema_version") == 1 && json.getString("project_id") == projectId) {
            "Existing soundtrack manifest belongs to another project or uses an unsupported schema."
        }
        val array = json.getJSONArray("tracks")
        require(array.length() in 1..maxTracks) { "Existing soundtrack manifest has an invalid track count." }
        val tracks = buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(
                    CreatorSoundtrackImportedTrack(
                        path = item.getString("path"), role = item.getString("role"),
                        sizeBytes = item.getLong("size_bytes"), sha256 = item.getString("sha256"),
                        rightsBasis = item.getString("rights_basis"), rightsReference = item.getString("rights_reference"),
                        gain = item.getDouble("gain"), startMillis = item.getLong("start_ms"),
                        fadeInMillis = item.getLong("fade_in_ms"), fadeOutMillis = item.getLong("fade_out_ms"),
                        maxDurationMillis = item.getLong("max_duration_ms")
                    )
                )
            }
        }
        return CreatorSoundtrackImportStatus(
            tracks, json.optBoolean("owner_approved", false),
            json.optLong("owner_approved_at_epoch_ms", 0L)
        )
    }

    private fun CreatorSoundtrackImportedTrack.toJson() = JSONObject()
        .put("path", path).put("role", role).put("size_bytes", sizeBytes)
        .put("sha256", sha256).put("rights_basis", rightsBasis)
        .put("rights_reference", rightsReference).put("gain", gain)
        .put("start_ms", startMillis).put("fade_in_ms", fadeInMillis)
        .put("fade_out_ms", fadeOutMillis).put("max_duration_ms", maxDurationMillis)

    private fun validateProjectId(projectId: String) {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Creator project ID is invalid." }
    }

    private fun ensureDirectory(directory: File) {
        if (!directory.exists() && !directory.mkdirs()) throw IOException("Could not create soundtrack storage.")
        require(directory.isDirectory) { "Soundtrack storage path is not a directory." }
    }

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

    private companion object {
        const val MAX_MANIFEST_BYTES = 128 * 1024
        const val MAX_DURATION_MS = 4L * 60L * 60L * 1_000L
    }
}
