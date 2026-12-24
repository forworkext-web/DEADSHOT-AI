package com.deadshot.ai.core.engines

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.Rule

class PrivateDirectoryEngineForgeInstallAdapterTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun descriptor(bytes: ByteArray, version: String = "1.0.0") = EngineDescriptor(
        id = "sample_engine",
        version = version,
        platform = "android",
        minSdk = 30,
        supportedAbis = setOf("arm64-v8a"),
        capabilities = setOf("sample.run"),
        sourceUrl = "https://github.com/example/sample-engine",
        sourceRevision = "0123456789abcdef0123456789abcdef01234567",
        licenseSpdx = "Apache-2.0",
        artifactSha256 = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    )

    @Test fun stagesVerifiesPromotesAndPersistsVersionPointer() = runBlocking {
        val bytes = "engine data only".toByteArray()
        val source = File(temporary.root, "candidate.bin").apply { writeBytes(bytes) }
        val adapter = PrivateDirectoryEngineForgeInstallAdapter(File(temporary.root, "private-engines"))
        val descriptor = descriptor(bytes)
        val staged = adapter.stage(descriptor, source)
        assertTrue(adapter.healthCheck(staged, descriptor))
        adapter.promote(staged)
        val versioned = File(temporary.root, "private-engines/versions/sample_engine/1.0.0.payload")
        val active = File(temporary.root, "private-engines/active/sample_engine.version")
        assertTrue(versioned.isFile)
        assertTrue(active.readText() == "1.0.0")
        adapter.complete(staged)
    }

    @Test fun rollbackRestoresPreviousActiveVersion() = runBlocking {
        val root = File(temporary.root, "private-engines")
        val adapter = PrivateDirectoryEngineForgeInstallAdapter(root)
        val firstBytes = "first".toByteArray()
        val first = File(temporary.root, "first.bin").apply { writeBytes(firstBytes) }
        val firstStage = adapter.stage(descriptor(firstBytes), first)
        adapter.promote(firstStage)
        adapter.complete(firstStage)

        val nextBytes = "next".toByteArray()
        val next = File(temporary.root, "next.bin").apply { writeBytes(nextBytes) }
        val nextDescriptor = descriptor(nextBytes, "1.1.0")
        val nextStage = adapter.stage(nextDescriptor, next)
        adapter.promote(nextStage)
        assertTrue(File(root, "active/sample_engine.version").readText() == "1.1.0")

        adapter.rollback(nextStage)
        assertTrue(File(root, "active/sample_engine.version").readText() == "1.0.0")
        assertTrue(File(root, "versions/sample_engine/1.0.0.payload").isFile)
    }


    @Test fun rollbackOfFirstInstallRemovesPointerAndPromotedPayload() = runBlocking {
        val root = File(temporary.root, "private-engines")
        val adapter = PrivateDirectoryEngineForgeInstallAdapter(root)
        val bytes = "first install candidate".toByteArray()
        val source = File(temporary.root, "candidate.bin").apply { writeBytes(bytes) }
        val staged = adapter.stage(descriptor(bytes), source)
        adapter.promote(staged)
        assertTrue(File(root, "active/sample_engine.version").isFile)
        assertTrue(File(root, "versions/sample_engine/1.0.0.payload").isFile)

        adapter.rollback(staged)
        assertFalse(File(root, "active/sample_engine.version").exists())
        assertFalse(File(root, "versions/sample_engine/1.0.0.payload").exists())
    }

    @Test fun rejectsDigestMismatchAndNeverOverwritesImmutableVersion() = runBlocking {
        val bytes = "original".toByteArray()
        val source = File(temporary.root, "candidate.bin").apply { writeText("tampered") }
        val adapter = PrivateDirectoryEngineForgeInstallAdapter(File(temporary.root, "private-engines"))
        val error = runCatching { adapter.stage(descriptor(bytes), source) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertFalse(File(temporary.root, "private-engines/active/sample_engine.version").exists())
    }
}
