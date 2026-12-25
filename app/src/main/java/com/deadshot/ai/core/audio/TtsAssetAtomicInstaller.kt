package com.deadshot.ai.core.audio

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Replaces a verified staged asset without deleting the previous good copy
 * before the new file is ready. Both files must live in the same directory.
 */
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
            Files.move(
                stagedFile.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            return
        } catch (_: AtomicMoveNotSupportedException) {
            // Some Android filesystems/providers do not implement ATOMIC_MOVE.
            // Keep a rollback copy so a failed replacement never destroys the
            // previously verified asset.
        }

        val backup = File.createTempFile(".${destination.name}.", ".backup", parent)
        if (!backup.delete()) throw IOException("Could not prepare TTS asset rollback file.")
        val hadDestination = destination.exists()
        if (hadDestination) {
            Files.move(destination.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        try {
            Files.move(stagedFile.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            if (backup.exists() && !backup.delete()) {
                throw IOException("New TTS asset installed, but rollback file cleanup failed.")
            }
        } catch (failure: Throwable) {
            if (hadDestination && backup.exists()) {
                try {
                    Files.move(backup.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } catch (restoreFailure: Throwable) {
                    failure.addSuppressed(restoreFailure)
                }
            }
            throw failure
        } finally {
            if (backup.exists()) backup.delete()
        }
    }
}
