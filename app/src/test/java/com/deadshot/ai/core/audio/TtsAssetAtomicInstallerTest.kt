package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TtsAssetAtomicInstallerTest {
    @Test
    fun replacesPreviousAssetAndConsumesStagedFile() {
        val directory = Files.createTempDirectory("tts-atomic-test").toFile()
        try {
            val destination = File(directory, "model.onnx").apply { writeText("old-valid-model") }
            val staged = File(directory, ".model.onnx.part").apply { writeText("new-verified-model") }

            TtsAssetAtomicInstaller.replace(staged, destination)

            assertEquals("new-verified-model", destination.readText())
            assertFalse(staged.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsStagedFileOutsideDestinationDirectoryWithoutChangingExistingAsset() {
        val directory = Files.createTempDirectory("tts-atomic-test").toFile()
        val otherDirectory = Files.createTempDirectory("tts-atomic-other").toFile()
        try {
            val destination = File(directory, "model.onnx").apply { writeText("old-valid-model") }
            val staged = File(otherDirectory, "model.part").apply { writeText("new-model") }

            assertThrows(java.io.IOException::class.java) {
                TtsAssetAtomicInstaller.replace(staged, destination)
            }
            assertEquals("old-valid-model", destination.readText())
            assertEquals("new-model", staged.readText())
        } finally {
            directory.deleteRecursively()
            otherDirectory.deleteRecursively()
        }
    }
}
