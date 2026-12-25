package com.deadshot.ai.core.media

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Exact-file owner review for generated procedural stems. Approval is explicit,
 * project-scoped and hash-bound; replacing any stem invalidates its approval.
 */
object CreatorProceduralSoundscapeRights {
    fun approve(
        projectsRootDirectory: File,
        projectId: String,
        ownerApprovalConfirmed: Boolean,
        approvalNote: String
    ): String {
        require(ownerApprovalConfirmed) { "Explicit host owner approval is required for generated sound rights." }
        require(approvalNote.isNotBlank() && approvalNote.length <= 500)
        val verified = loadAndVerify(projectsRootDirectory, projectId)
        verified.json.put("rights_status", "owner_reviewed")
            .put("owner_review_required_before_final_export", false)
            .put("owner_approved_at_epoch_ms", System.currentTimeMillis())
            .put("owner_approval_note", approvalNote.trim())
            .put("approved_track_hashes", verified.hashes)
        atomicWrite(verified.manifest, (verified.json.toString(2) + "\n").toByteArray(Charsets.UTF_8))
        return "Owner review recorded for ${verified.hashes.length()} original procedural stems in project $projectId."
    }

    fun requireOwnerReviewed(projectsRootDirectory: File, projectId: String): String? {
        val manifest = File(
            File(projectsRootDirectory, projectId),
            "generated/audio/procedural-soundscape-manifest.json"
        )
        if (!manifest.isFile) return null
        val verified = loadAndVerify(projectsRootDirectory, projectId)
        require(verified.json.optString("rights_status") == "owner_reviewed" &&
            !verified.json.optBoolean("owner_review_required_before_final_export", true)) {
            "Original procedural sound stems are still pending explicit owner rights review."
        }
        val approvedAt = verified.json.optLong("owner_approved_at_epoch_ms", 0L)
        require(approvedAt in 1L..System.currentTimeMillis()) {
            "Procedural sound owner-review timestamp is invalid."
        }
        val approved = verified.json.optJSONArray("approved_track_hashes")
            ?: throw IllegalStateException("Procedural sound approval is not bound to exact stem hashes.")
        require(approved.length() == verified.hashes.length()) {
            "Procedural sound approval does not cover every generated stem."
        }
        for (index in 0 until approved.length()) {
            require(approved.optString(index) == verified.hashes.optString(index)) {
                "A generated sound stem changed after owner approval; review is required again."
            }
        }
        return "Owner-reviewed original procedural stems verified: ${verified.hashes.length()}."
    }

    private data class VerifiedManifest(
        val manifest: File,
        val json: JSONObject,
        val hashes: JSONArray
    )

    private fun loadAndVerify(projectsRootDirectory: File, projectId: String): VerifiedManifest {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}")))
        val projectRoot = File(projectsRootDirectory, projectId).canonicalFile
        val audioRoot = File(projectRoot, "generated/audio").canonicalFile
        require(audioRoot.toPath().startsWith(projectRoot.toPath())) {
            "Procedural sound audio directory escaped the private project."
        }
        val manifest = File(audioRoot, "procedural-soundscape-manifest.json").canonicalFile
        require(manifest.parentFile == audioRoot && manifest.isFile && manifest.length() in 1L..(128L * 1024L)) {
            "Procedural soundscape manifest is missing or invalid."
        }
        val json = JSONObject(manifest.readText(Charsets.UTF_8))
        require(json.optInt("schema_version") == 1 &&
            json.optString("project_id") == projectId &&
            json.optString("generator") == "deadshot-procedural-soundscape-v1") {
            "Procedural soundscape manifest identity or schema is invalid."
        }
        val tracks = json.optJSONArray("tracks")
            ?: throw IllegalStateException("Procedural soundscape manifest has no tracks.")
        require(tracks.length() in 3..14) {
            "Procedural soundscape track count is outside the supported range."
        }
        val hashes = JSONArray()
        val seen = mutableSetOf<String>()
        for (index in 0 until tracks.length()) {
            val item = tracks.getJSONObject(index)
            val name = item.optString("path")
            require(name.matches(Regex("procedural-(?:music-bed|ambience-bed|transition-[0-9]{2})\\.wav"))) {
                "Procedural sound manifest contains an unsafe file name."
            }
            require(seen.add(name)) { "Procedural sound manifest repeats a file." }
            val file = File(audioRoot, name).canonicalFile
            require(file.parentFile == audioRoot && file.isFile && file.length() == item.optLong("size_bytes")) {
                "Procedural sound stem is missing or its size changed: $name"
            }
            val digest = sha256(file)
            require(digest == item.optString("sha256")) { "Procedural sound stem SHA-256 changed: $name" }
            require(item.optString("rights_basis") == "owner_created" &&
                item.optString("source_reference") == "DEADSHOT deterministic procedural soundscape engine v1") {
                "Procedural sound stem provenance is invalid: $name"
            }
            hashes.put(digest)
        }
        return VerifiedManifest(manifest, json, hashes)
    }

    private fun atomicWrite(destination: File, bytes: ByteArray) {
        val temporary = File.createTempFile(".procedural-rights-", ".part", destination.parentFile)
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(bytes)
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
            temporary.delete()
        }
    }

    private fun sha256(file: File): String = file.inputStream().use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }
}
