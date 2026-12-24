package com.deadshot.ai.core.engines

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * App-private, data-only Engine Forge installer.
 *
 * Artifacts are stored as opaque, hash-verified payloads. This adapter never
 * dlopens, executes, dex-loads, or grants permissions to downloaded content.
 * Only an app-owned, separately reviewed runtime may consume registered data.
 */
class PrivateDirectoryEngineForgeInstallAdapter(
    private val rootDirectory: File,
    private val maximumArtifactBytes: Long = 500L * 1024L * 1024L
) : EngineForgeInstallAdapter {
    private data class Transaction(
        val descriptor: EngineDescriptor,
        val stagedFile: File,
        val versionFile: File,
        val pointerFile: File,
        val previousPointer: ByteArray?,
        var promoted: Boolean = false
    )

    private val lock = Any()
    private val transactions = linkedMapOf<String, Transaction>()
    private val root: File = rootDirectory.canonicalFile

    init {
        require(maximumArtifactBytes in 1..(2L * 1024L * 1024L * 1024L))
        require(rootDirectory.isAbsolute) { "Engine Forge storage root must be an absolute app-private path." }
    }

    override suspend fun stage(
        descriptor: EngineDescriptor,
        artifact: File
    ): EngineForgeStagedInstall = withContext(Dispatchers.IO) {
        descriptor.validate()
        require(descriptor.platform == "android") { "Only Android data artifacts can be staged on this device." }
        val source = artifact.canonicalFile
        require(source.isFile && source.canRead()) { "Engine artifact is not a readable regular file." }
        require(source.length() in 1..maximumArtifactBytes) { "Engine artifact exceeds the installation size policy." }
        require(sha256(source).equals(descriptor.artifactSha256, ignoreCase = true)) {
            "Engine artifact digest differs from its immutable descriptor."
        }
        ensureDirectory(root)
        val stagingRoot = childDirectory("staging")
        val versionsRoot = childDirectory("versions")
        val idRoot = safeChild(versionsRoot, descriptor.id)
        ensureDirectory(idRoot)
        val transactionId = UUID.randomUUID().toString()
        val stagedDirectory = safeChild(stagingRoot, transactionId)
        ensureDirectory(stagedDirectory)
        val stagedFile = safeChild(stagedDirectory, "artifact.payload")
        try {
            source.inputStream().buffered().use { input ->
                stagedFile.outputStream().buffered().use { output -> input.copyTo(output, COPY_BUFFER_BYTES) }
            }
            require(stagedFile.length() == source.length() &&
                sha256(stagedFile).equals(descriptor.artifactSha256, ignoreCase = true)) {
                "Staged Engine artifact failed its post-copy integrity check."
            }
            val versionFile = safeChild(idRoot, "${descriptor.version}.payload")
            val pointerFile = safeChild(childDirectory("active"), "${descriptor.id}.version")
            ensureDirectory(pointerFile.parentFile!!)
            val previous = if (pointerFile.isFile) pointerFile.readBytes() else null
            synchronized(lock) {
                check(transactionId !in transactions)
                transactions[transactionId] = Transaction(
                    descriptor, stagedFile, versionFile, pointerFile, previous
                )
            }
            EngineForgeStagedInstall(transactionId)
        } catch (error: Exception) {
            stagedFile.delete()
            stagedDirectory.delete()
            throw error
        }
    }

    override suspend fun healthCheck(
        staged: EngineForgeStagedInstall,
        descriptor: EngineDescriptor
    ): Boolean = withContext(Dispatchers.IO) {
        val tx = transaction(staged)
        tx.descriptor == descriptor &&
            tx.stagedFile.isFile &&
            tx.stagedFile.length() in 1..maximumArtifactBytes &&
            sha256(tx.stagedFile).equals(descriptor.artifactSha256, ignoreCase = true)
    }

    override suspend fun promote(staged: EngineForgeStagedInstall) = withContext(Dispatchers.IO) {
        val tx = transaction(staged)
        synchronized(lock) {
            check(!tx.promoted) { "Engine Forge transaction was already promoted." }
        }
        require(healthCheck(staged, tx.descriptor)) { "Staged Engine failed final integrity health check." }
        require(!tx.versionFile.exists()) {
            "Immutable Engine version already exists; create a new version instead of overwriting it."
        }
        atomicMove(tx.stagedFile, tx.versionFile, replace = false)
        val pointerTemp = File.createTempFile(".${tx.pointerFile.name}.", ".part", tx.pointerFile.parentFile)
        try {
            FileOutputStream(pointerTemp).use { output ->
                output.write(tx.descriptor.version.toByteArray(Charsets.UTF_8))
                output.flush()
                output.fd.sync()
            }
            atomicMove(pointerTemp, tx.pointerFile, replace = true)
            synchronized(lock) { tx.promoted = true }
        } finally {
            pointerTemp.delete()
        }
    }

    override suspend fun rollback(staged: EngineForgeStagedInstall) = withContext(Dispatchers.IO) {
        val tx = synchronized(lock) { transactions[staged.opaqueId] } ?: return@withContext
        if (!tx.promoted && tx.versionFile.exists()) {
            tx.versionFile.delete()
        }
        if (tx.promoted) {
            if (tx.previousPointer == null) {
                if (tx.pointerFile.exists() && !tx.pointerFile.delete()) {
                    throw IllegalStateException("Could not remove failed Engine activation pointer.")
                }
            } else {
                val restore = File.createTempFile(".${tx.pointerFile.name}.", ".rollback", tx.pointerFile.parentFile)
                try {
                    FileOutputStream(restore).use { output ->
                        output.write(tx.previousPointer)
                        output.flush()
                        output.fd.sync()
                    }
                    atomicMove(restore, tx.pointerFile, replace = true)
                } finally {
                    restore.delete()
                }
            }
        }
        if (tx.promoted && tx.versionFile.exists() && !tx.versionFile.delete()) {
            throw IllegalStateException("Could not remove failed Engine version during rollback.")
        }
        tx.stagedFile.delete()
        tx.stagedFile.parentFile?.delete()
        synchronized(lock) { transactions.remove(staged.opaqueId) }
        Unit
    }

    override suspend fun complete(staged: EngineForgeStagedInstall) {
        val tx = transaction(staged)
        check(tx.promoted) { "Cannot complete an Engine Forge transaction before promotion." }
        // Keep the transaction available for rollback until cleanup has succeeded.
        txCleanup(staged)
        synchronized(lock) {
            check(transactions[staged.opaqueId] === tx) {
                "Engine Forge transaction changed while it was being completed."
            }
            transactions.remove(staged.opaqueId)
        }
    }

    private fun txCleanup(staged: EngineForgeStagedInstall) {
        // The staged file was atomically moved during promotion; remove only its empty transaction folder.
        val directory = File(root, "staging/${staged.opaqueId}").canonicalFile
        require(directory.toPath().startsWith(root.toPath())) {
            "Engine Forge transaction cleanup escaped private storage."
        }
        if (directory.exists() && !directory.delete()) {
            throw IllegalStateException("Could not remove completed Engine Forge staging directory.")
        }
    }

    private fun transaction(staged: EngineForgeStagedInstall): Transaction =
        synchronized(lock) {
            transactions[staged.opaqueId]
                ?: throw IllegalArgumentException("Unknown or expired Engine Forge transaction.")
        }

    private fun childDirectory(name: String): File = safeChild(root, name)

    private fun safeChild(parent: File, name: String): File {
        require(name.isNotBlank() && !name.contains('/') && !name.contains('\\')) {
            "Unsafe Engine Forge path segment."
        }
        val child = File(parent, name).canonicalFile
        require(child.toPath().startsWith(parent.canonicalFile.toPath()) && child != parent.canonicalFile) {
            "Engine Forge path escaped its private storage root."
        }
        return child
    }

    private fun ensureDirectory(directory: File) {
        require(directory == root || directory.toPath().startsWith(root.toPath())) {
            "Engine Forge directory escaped private storage."
        }
        require(directory.isDirectory || directory.mkdirs()) {
            "Could not create Engine Forge private storage directory."
        }
    }

    private fun atomicMove(source: File, destination: File, replace: Boolean) {
        val options = if (replace) {
            arrayOf(StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } else {
            arrayOf(StandardCopyOption.ATOMIC_MOVE)
        }
        Files.move(source.toPath(), destination.toPath(), *options)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val COPY_BUFFER_BYTES = 128 * 1024
    }
}
