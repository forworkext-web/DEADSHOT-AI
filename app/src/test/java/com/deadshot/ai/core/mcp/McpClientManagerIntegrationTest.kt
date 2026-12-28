package com.deadshot.ai.core.mcp

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class McpClientManagerIntegrationTest {
    @Test fun streamableHttpInitializationPaginationAndApprovalAreEnforced() = runBlocking {
        val pageCount = AtomicInteger(0)
        val callCount = AtomicInteger(0)
        val protocolHeaderSeen = AtomicBoolean(false)
        val sessionHeaderSeen = AtomicBoolean(false)
        val executor = Executors.newSingleThreadExecutor()
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
            this.executor = executor
            createContext("/mcp") { exchange ->
                val request = JSONObject(exchange.requestBody.bufferedReader().use { it.readText() })
                val method = request.getString("method")
                if (method == "tools/list") {
                    protocolHeaderSeen.set(exchange.requestHeaders.getFirst("MCP-Protocol-Version") == "2025-03-26")
                    sessionHeaderSeen.set(exchange.requestHeaders.getFirst("Mcp-Session-Id") == "fixture-session")
                }
                val response = when (method) {
                    "initialize" -> JSONObject()
                        .put("jsonrpc", "2.0")
                        .put("id", request.getLong("id"))
                        .put("result", JSONObject()
                            .put("protocolVersion", "2025-03-26")
                            .put("capabilities", JSONObject().put("tools", JSONObject()))
                            .put("serverInfo", JSONObject().put("name", "test-mcp").put("version", "1")))
                    "notifications/initialized" -> null
                    "tools/list" -> {
                        val page = pageCount.incrementAndGet()
                        val tool = if (page == 1) {
                            JSONObject()
                                .put("name", "read_tool")
                                .put("description", "Read-only fixture")
                                .put("inputSchema", schema())
                                .put("annotations", JSONObject().put("readOnlyHint", true))
                        } else {
                            JSONObject()
                                .put("name", "write_tool")
                                .put("description", "Write fixture")
                                .put("inputSchema", schema())
                                .put("annotations", JSONObject().put("readOnlyHint", false))
                        }
                        val result = JSONObject().put("tools", JSONArray().put(tool))
                        if (page == 1) result.put("nextCursor", "page-2")
                        JSONObject()
                            .put("jsonrpc", "2.0")
                            .put("id", request.getLong("id"))
                            .put("result", result)
                    }
                    "tools/call" -> {
                        callCount.incrementAndGet()
                        JSONObject()
                            .put("jsonrpc", "2.0")
                            .put("id", request.getLong("id"))
                            .put("result", JSONObject()
                                .put("isError", false)
                                .put("content", JSONArray().put(
                                    JSONObject().put("type", "text").put("text", "fixture completed")
                                )))
                    }
                    else -> JSONObject()
                        .put("jsonrpc", "2.0")
                        .put("id", request.opt("id"))
                        .put("error", JSONObject().put("code", -32601).put("message", "Method not found"))
                }
                exchange.responseHeaders.add("Mcp-Session-Id", "fixture-session")
                if (method == "notifications/initialized") {
                    exchange.sendResponseHeaders(202, -1)
                } else {
                    val bytes = response!!.toString().toByteArray(Charsets.UTF_8)
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
                exchange.close()
            }
        }
        server.start()
        try {
            val manager = McpClientManager()
            manager.registerServer(
                McpServerConfig(
                    id = "test_server",
                    endpoint = "http://localhost:${server.address.port}/mcp",
                    trustReadOnlyTools = true,
                    allowLoopback = true
                )
            )

            val tools = manager.listTools("test_server")
            assertEquals(listOf("read_tool", "write_tool"), tools.map { it.name })
            assertEquals(2, pageCount.get())
            assertTrue(protocolHeaderSeen.get())
            assertTrue(sessionHeaderSeen.get())
            assertFalse(manager.requiresOwnerApproval("test_server", "read_tool"))
            assertTrue(manager.requiresOwnerApproval("test_server", "write_tool"))

            val args = JSONObject().put("text", "hello")
            assertTrue(manager.callTool("test_server", "read_tool", args, ownerApproved = false).contains("fixture completed"))
            assertEquals(1, callCount.get())
            assertTrue(runCatching {
                manager.callTool("test_server", "write_tool", args, ownerApproved = false)
            }.isFailure)
            assertEquals(1, callCount.get())

            val result = manager.callTool("test_server", "write_tool", args, ownerApproved = true)
            assertTrue(result.contains("fixture completed"))
            assertEquals(2, callCount.get())
        } finally {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    private fun schema(): JSONObject = JSONObject()
        .put("type", "object")
        .put("required", JSONArray().put("text"))
        .put("additionalProperties", false)
        .put("properties", JSONObject().put("text", JSONObject().put("type", "string").put("maxLength", 64)))
}
