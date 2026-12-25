package com.deadshot.ai.core.engines

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SandboxedJavaScriptToolAdapterTest {
    private fun bundle(source: String): File {
        val root = createTempDir(prefix = "deadshot-js-tool-")
        File(root, "deadshot-tool.json").writeText(
            """{"schemaVersion":1,"runtime":"javascript-sandbox","capability":"github.test_tool","entrypoint":"main.js","function":"deadshotTool","description":"test"}"""
        )
        File(root, "main.js").writeText(source)
        return root
    }

    @Test
    fun executesManifestToolWithoutExposingJavaPackages() {
        val root = bundle(
            """function deadshotTool(inputJson) {
                var input = JSON.parse(inputJson);
                return JSON.stringify({value: input.value + 1, javaPackages: typeof Packages});
            }"""
        )
        try {
            val adapter = SandboxedJavaScriptToolAdapter()
            val manifest = assertNotNullAndReturn(adapter.inspect(root))
            val output = JSONObject(adapter.execute(root, manifest, """{"value":41}"""))
            assertEquals(42, output.getInt("value"))
            assertEquals("undefined", output.getString("javaPackages"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsNodeAndModuleEntrypoints() {
        val root = bundle("""const fs = require("fs"); function deadshotTool(x) { return x; }""")
        try {
            assertNull(SandboxedJavaScriptToolAdapter().inspect(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun stopsInfiniteLoopsAtTheInstructionBudget() {
        val root = bundle("""function deadshotTool(inputJson) { while (true) {} }""")
        try {
            val adapter = SandboxedJavaScriptToolAdapter(maxInstructions = 10_000)
            val manifest = assertNotNullAndReturn(adapter.inspect(root))
            assertThrows(IllegalStateException::class.java) {
                adapter.execute(root, manifest, "{}")
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsInvalidJsonInputBeforeExecutingSource() {
        val root = bundle("""function deadshotTool(inputJson) { return "{}"; }""")
        try {
            val adapter = SandboxedJavaScriptToolAdapter()
            val manifest = assertNotNullAndReturn(adapter.inspect(root))
            assertThrows(IllegalArgumentException::class.java) {
                adapter.execute(root, manifest, "not-json")
            }
        } finally {
            root.deleteRecursively()
        }
    }

    private fun assertNotNullAndReturn(
        value: com.deadshot.ai.core.engines.GitHubToolRuntimeManifest?
    ): com.deadshot.ai.core.engines.GitHubToolRuntimeManifest {
        assertNotNull(value)
        return value!!
    }
}
