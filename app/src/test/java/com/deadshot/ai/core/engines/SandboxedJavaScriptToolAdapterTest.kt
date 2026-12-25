package com.deadshot.ai.core.engines

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class SandboxedJavaScriptToolAdapterTest {
    private fun bundle(manifest: String, source: String = "function deadshotTool(input) { return input; }"): File {
        val root = java.nio.file.Files.createTempDirectory("deadshot-js-tool-").toFile()
        File(root, "deadshot-tool.json").writeText(manifest)
        File(root, "main.js").writeText(source)
        return root
    }

    @Test
    fun acceptsOnlyExplicitBoundedSandboxManifest() {
        val root = bundle(
            """{"schemaVersion":1,"runtime":"javascript-sandbox","capability":"github.test_tool","entrypoint":"main.js","function":"deadshotTool","description":"test"}"""
        )
        try {
            val parsed = GitHubToolRuntimeManifestParser.parse(root)
            assertNotNull(parsed)
            assertEquals("github.test_tool", parsed!!.capability)
            assertEquals("main.js", parsed.entrypoint)
            assertEquals("deadshotTool", parsed.functionName)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsPathTraversalAndMissingEntrypoints() {
        val traversal = bundle(
            """{"schemaVersion":1,"runtime":"javascript-sandbox","capability":"github.test_tool","entrypoint":"../outside.js"}"""
        )
        val missing = bundle(
            """{"schemaVersion":1,"runtime":"javascript-sandbox","capability":"github.test_tool","entrypoint":"missing.js"}"""
        )
        try {
            assertNull(GitHubToolRuntimeManifestParser.parse(traversal))
            assertNull(GitHubToolRuntimeManifestParser.parse(missing))
        } finally {
            traversal.deleteRecursively()
            missing.deleteRecursively()
        }
    }

    @Test
    fun rejectsUnregisteredCapabilitiesAndWrongRuntime() {
        val badCapability = bundle(
            """{"schemaVersion":1,"runtime":"javascript-sandbox","capability":"android.permission.WRITE","entrypoint":"main.js"}"""
        )
        val wrongRuntime = bundle(
            """{"schemaVersion":1,"runtime":"node","capability":"github.test_tool","entrypoint":"main.js"}"""
        )
        try {
            assertNull(GitHubToolRuntimeManifestParser.parse(badCapability))
            assertNull(GitHubToolRuntimeManifestParser.parse(wrongRuntime))
        } finally {
            badCapability.deleteRecursively()
            wrongRuntime.deleteRecursively()
        }
    }
}
