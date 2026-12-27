package com.deadshot.ai

import com.deadshot.ai.core.media.CreatorDeliveryArtifactStore
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorDeliveryArtifactStoreTest {
    @Test fun materializesDocumentaryShortsMetadataAndThumbnailsAsSeparateHashVerifiedFiles() {
        val root = Files.createTempDirectory("deadshot-delivery-files-").toFile()
        try {
            val documentary = java.io.File(root, "doc.mp4").apply { writeBytes(byteArrayOf(1,2,3,4)) }
            val shorts = (1..3).map { i -> java.io.File(root, "short$i.mp4").apply { writeBytes(byteArrayOf(i.toByte(),5,6)) } }
            val thumbnails = (1..3).map { i ->
                java.io.File(root, "thumb$i.png").apply {
                    writeBytes(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a,i.toByte()))
                }
            }
            val receipt = CreatorDeliveryArtifactStore(root).create(
                projectId = "project_001",
                documentary = documentary,
                shorts = shorts,
                metadataText = "Documentary title\nShorts metadata\nReferences",
                thumbnails = thumbnails
            )
            assertEquals(7, receipt.artifacts.size)
            assertTrue(java.io.File(receipt.directory, "documentary/final-documentary.mp4").isFile)
            assertEquals(3, shorts.count { java.io.File(receipt.directory, "shorts/short-0${shorts.indexOf(it)+1}.mp4").isFile })
            assertTrue(java.io.File(receipt.directory, "metadata/Creator-Metadata.txt").isFile)
            assertTrue(receipt.manifest.isFile)
            assertFalse(java.io.File(receipt.directory, "deadshot-final-delivery.zip").exists())
            receipt.artifacts.forEach { artifact ->
                assertEquals(artifact.sha256, java.security.MessageDigest.getInstance("SHA-256")
                    .digest(artifact.file.readBytes()).joinToString("") { "%02x".format(it) })
            }
        } finally { root.deleteRecursively() }
    }
}
