package com.deadshot.ai.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class TtsAssetAtomicInstallerTest {
    @Test fun replacesExistingAssetAndConsumesStagedFile() {
        val dir = Files.createTempDirectory("tts-asset").toFile()
        try {
            val destination = File(dir, "model.onnx").apply { writeText("previous-valid") }
            val staged = File(dir, ".model.onnx.part").apply { writeText("new-verified") }
            TtsAssetAtomicInstaller.replace(staged, destination)
            assertEquals("new-verified", destination.readText())
            assertFalse(staged.exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun rejectsStagedFileFromAnotherDirectoryAndPreservesPreviousAsset() {
        val dir = Files.createTempDirectory("tts-asset").toFile()
        val other = Files.createTempDirectory("tts-asset-other").toFile()
        try {
            val destination = File(dir, "model.onnx").apply { writeText("previous-valid") }
            val staged = File(other, "model.part").apply { writeText("new-verified") }
            assertThrows(IOException::class.java) { TtsAssetAtomicInstaller.replace(staged, destination) }
            assertEquals("previous-valid", destination.readText())
            assertEquals("new-verified", staged.readText())
        } finally { dir.deleteRecursively(); other.deleteRecursively() }
    }
}
