package com.deadshot.ai.core.media

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class CreatorDeliveryArtifact(
    val kind: String,
    val file: File,
    val sha256: String,
    val byteCount: Long
)

data class CreatorDeliveryArtifactReceipt(
    val projectId: String,
    val directory: File,
    val artifacts: List<CreatorDeliveryArtifact>,
    val manifest: File
)

/**
 * Materializes final delivery as independent files, never an archive.
 * Only exact, already-approved final exports and generated metadata/thumbnails
 * inside app-private Creator storage are accepted. Every copied artifact is
 * SHA-256 checked and listed in a manifest for dashboard review/upload.
 */
class CreatorDeliveryArtifactStore(private val projectsRoot: File) {
    fun create(
        projectId: String,
        documentary: File,
        shorts: List<File>,
        metadataText: String,
        thumbnails: List<File>
    ): CreatorDeliveryArtifactReceipt {
        require(ID.matches(projectId)) { "Invalid delivery project ID." }
        require(shorts.size == 3) { "Exactly three final Shorts are required." }
        require(thumbnails.size == 3 || thumbnails.size == 5) { "Exactly three or five thumbnail options are required." }
        require(metadataText.isNotBlank() && metadataText.length <= MAX_METADATA_CHARS) { "Metadata is empty or oversized." }
        val root = projectsRoot.canonicalFile
        require(root.isDirectory) { "Private Creator storage is unavailable." }
        val output = File(root, "deliveries/$projectId").canonicalFile
        require(output.toPath().startsWith(root.toPath()) && output != root) { "Delivery output escaped private storage." }
        if (!output.exists() && !output.mkdirs()) throw IOException("Could not create separate delivery directory.")
        val inputs = listOf(documentary) + shorts + thumbnails
        require(inputs.all { it.isFile && it.canRead() && it.length() > 0L }) { "Every final delivery source must exist and be readable." }
        require(inputs.map { it.canonicalPath }.distinct().size == inputs.size) { "A source file cannot be reused for multiple deliverables." }
        inputs.forEach { require(it.canonicalFile.toPath().startsWith(root.toPath())) { "A delivery source is outside private Creator storage." } }

        val specs = buildList {
            add(Triple("DOCUMENTARY", documentary, "documentary/final-documentary.mp4"))
            shorts.forEachIndexed { i, file -> add(Triple("SHORT_${i + 1}", file, "shorts/short-${(i + 1).toString().padStart(2, '0')}.mp4")) }
            thumbnails.forEachIndexed { i, file ->
                val ext = file.extension.lowercase().let { if (it == "jpeg") "jpg" else it }
                require(ext in setOf("png", "jpg", "webp")) { "Thumbnail must be PNG, JPG or WebP." }
                add(Triple("THUMBNAIL_${i + 1}", file, "thumbnails/thumbnail-${(i + 1).toString().padStart(2, '0')}.$ext"))
            }
        }
        val artifacts = specs.map { (kind, source, relative) ->
            val target = File(output, relative).canonicalFile
            require(target.toPath().startsWith(output.toPath())) { "Delivery target escaped its directory." }
            val before = sha256(source)
            copyAtomically(source, target)
            val after = sha256(target)
            require(before == after && source.length() == target.length()) { "Copied artifact failed SHA-256 verification: $relative" }
            CreatorDeliveryArtifact(kind, target, after, target.length())
        }
        val metadataFile = File(output, "metadata/Creator-Metadata.txt")
        writeAtomically(metadataFile, metadataText.toByteArray(Charsets.UTF_8))
        val metadataHash = sha256(metadataFile)
        val manifestJson = JSONObject()
            .put("schema", 1)
            .put("project_id", projectId)
            .put("created_at_epoch_ms", System.currentTimeMillis())
            .put("archive", JSONObject.NULL)
            .put("artifacts", JSONArray().also { array ->
                artifacts.forEach { item ->
                    array.put(JSONObject()
                        .put("kind", item.kind)
                        .put("path", item.file.relativeTo(output).invariantSeparatorsPath)
                        .put("sha256", item.sha256)
                        .put("bytes", item.byteCount))
                }
                array.put(JSONObject().put("kind", "METADATA_AND_REFERENCES")
                    .put("path", metadataFile.relativeTo(output).invariantSeparatorsPath)
                    .put("sha256", metadataHash).put("bytes", metadataFile.length()))
            })
        val manifest = File(output, "delivery-manifest.json")
        writeAtomically(manifest, manifestJson.toString(2).toByteArray(Charsets.UTF_8))
        return CreatorDeliveryArtifactReceipt(projectId, output, artifacts, manifest)
    }

    private fun copyAtomically(source: File, target: File) {
        if (!target.parentFile.exists() && !target.parentFile.mkdirs()) throw IOException("Cannot create artifact folder.")
        val temp = File.createTempFile(".delivery-", ".part", target.parentFile)
        try {
            FileInputStream(source).use { input ->
                FileOutputStream(temp).use { output ->
                    input.copyTo(output, COPY_BUFFER_BYTES)
                    output.fd.sync()
                }
            }
            move(temp, target)
        } finally { temp.delete() }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        if (!target.parentFile.exists() && !target.parentFile.mkdirs()) throw IOException("Cannot create metadata folder.")
        val temp = File.createTempFile(".delivery-meta-", ".part", target.parentFile)
        try {
            FileOutputStream(temp).use { it.write(bytes); it.fd.sync() }
            move(temp, target)
        } finally { temp.delete() }
    }

    private fun move(source: File, target: File) {
        try { Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        catch (_: Exception) { Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val MAX_METADATA_CHARS = 200_000
        const val COPY_BUFFER_BYTES = 128 * 1024
        val ID = Regex("^[A-Za-z0-9._-]{4,64}$")
    }
}
