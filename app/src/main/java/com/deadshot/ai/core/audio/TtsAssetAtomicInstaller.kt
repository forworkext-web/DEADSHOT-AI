package com.deadshot.ai.core.audio

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Installs a verified staged asset without discarding the previous good copy first. */
internal object TtsAssetAtomicInstaller {
    @Throws(IOException::class)
    fun replace(stagedFile: File, destination: File) {
        require(stagedFile.isFile) { "Staged TTS asset is missing." }
        val parent = destination.parentFile
            ?: throw IOException("TTS asset destination has no parent directory.")
        if (!parent.isDirectory || stagedFile.canonicalFile.parentFile != parent.canonicalFile) {
            throw IOException("Staged TTS asset must be in the destination directory.")
        }
        try {
            Files.move(stagedFile.toPath(), destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return
        } catch (_: AtomicMoveNotSupportedException) {
            // Use rollback only when the filesystem explicitly lacks atomic moves.
        }
        val backup = File.createTempFile(".${destination.name}.", ".backup", parent)
        if (!backup.delete()) throw IOException("Could not prepare TTS asset rollback file.")
        val hadDestination = destination.exists()
        if (hadDestination) Files.move(destination.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
        var preserveBackup = false
        try {
            Files.move(stagedFile.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            if (backup.exists() && !backup.delete()) throw IOException("Could not clean up the previous TTS asset backup.")
        } catch (failure: Throwable) {
            if (hadDestination && backup.exists()) {
                try {
                    Files.move(backup.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } catch (restoreFailure: Throwable) {
                    preserveBackup = true
                    failure.addSuppressed(restoreFailure)
                }
            }
            throw failure
        } finally {
            if (backup.exists() && !preserveBackup) backup.delete()
        }
    }
}
