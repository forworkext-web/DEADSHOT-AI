package com.deadshot.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deadshot.ai.core.mcp.McpServerManager
import com.deadshot.ai.core.mcp.McpServerConfig
import com.deadshot.ai.core.mcp.McpToolDescriptor
import kotlinx.coroutines.launch
import org.json.JSONObject

private val McpPanel = Color(0xFF111B2B)
private val McpLine = Color(0xFF263A55)
private val McpText = Color(0xFFE7EDF7)
private val McpMuted = Color(0xFF9EADC3)

/** Owner-facing MCP configuration. Secrets are persisted only by the encrypted host store. */
@Composable
fun McpToolsScreen(manager: McpServerManager, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var servers by remember { mutableStateOf(manager.servers()) }
    var selectedServerId by remember { mutableStateOf(servers.firstOrNull()?.id) }
    var tools by remember { mutableStateOf<List<McpToolDescriptor>>(emptyList()) }
    var toolArguments by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var status by remember { mutableStateOf("MCP servers are disconnected until the owner adds and refreshes one.") }
    var busy by remember { mutableStateOf(false) }
    var pendingTool by remember { mutableStateOf<McpToolDescriptor?>(null) }
    var output by remember { mutableStateOf("") }
    var showOutput by remember { mutableStateOf(false) }

    LaunchedEffect(manager) { servers = manager.servers() }

    if (pendingTool != null) {
        val selected = pendingTool!!
        AlertDialog(
            onDismissRequest = { pendingTool = null },
            title = { Text("Approve MCP tool action?") },
            text = {
                Text(
                    "This tool is not marked read-only by the server. It may create, modify, publish or delete external data. " +
                        "DEADSHOT will execute only this named tool using the displayed arguments after this confirmation.\n\n" +
                        selected.serverName + " / " + selected.name + "\n\n" +
                        toolArguments[selected.serverId + ":" + selected.name].orEmpty().take(2_000)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val tool = selected
                    pendingTool = null
                    scope.launch {
                        busy = true
                        try {
                            val args = JSONObject(toolArguments[tool.serverId + ":" + tool.name].orEmpty().ifBlank { "{}" })
                            val receipt = manager.callTool(tool.serverId, tool.name, args, ownerApproved = true)
                            output = receipt.text
                            showOutput = true
                            status = if (receipt.isError) "MCP tool returned an error." else "Owner-approved tool call returned."
                        } catch (error: Exception) {
                            status = "MCP tool call failed: " + (error.message ?: "unknown error")
                        } finally { busy = false }
                    }
                }) { Text("APPROVE & RUN") }
            },
            dismissButton = { TextButton(onClick = { pendingTool = null }) { Text("CANCEL") } }
        )
    }
    if (showOutput) {
        AlertDialog(
            onDismissRequest = { showOutput = false },
            title = { Text("MCP tool response") },
            text = { Text(output.take(8_000), color = McpText) },
            confirmButton = { TextButton(onClick = { showOutput = false }) { Text("CLOSE") } }
        )
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF070D18)).verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("MCP TOOL CONNECTIONS", color = McpText, fontSize = 18.sp)
        Text(
            "Connect an MCP Streamable HTTP server such as an HTTPS Obscura companion. Server endpoints and bearer tokens are encrypted with Android Keystore. Tools, resources and prompts are discovered; every remote invocation requires owner approval.",
            color = McpMuted, fontSize = 11.sp
        )
        Card(colors = CardDefaults.cardColors(containerColor = McpPanel)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ADD SERVER", color = McpText, fontSize = 12.sp)
                OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("Server name") }, singleLine = true)
                OutlinedTextField(endpoint, { endpoint = it.take(2_048) }, Modifier.fillMaxWidth(), label = { Text("MCP endpoint URL (HTTPS)") }, singleLine = true)
                OutlinedTextField(token, { token = it.take(4_096) }, Modifier.fillMaxWidth(), label = { Text("Bearer token (optional)") }, singleLine = true)
                Button(
                    enabled = !busy && name.isNotBlank() && endpoint.isNotBlank(),
                    onClick = {
                        scope.launch {
                            busy = true
                            status = "Validating endpoint and saving encrypted credentials…"
                            try {
                                val saved = manager.addServer(name, endpoint, token)
                                servers = manager.servers()
                                selectedServerId = saved.id
                                tools = manager.refreshTools(saved.id)
                                val resources = runCatching { manager.refreshResources(saved.id) }.getOrDefault(emptyList())
                                val prompts = runCatching { manager.refreshPrompts(saved.id) }.getOrDefault(emptyList())
                                status = "Connected to " + saved.name + " · " + tools.size + " tools, " +
                                    resources.size + " resources and " + prompts.size + " prompts discovered."
                                name = ""; endpoint = ""; token = ""
                            } catch (error: Exception) {
                                status = "Connection failed: " + (error.message ?: "unknown error")
                            } finally { busy = false }
                        }
                    }
                ) { Text(if (busy) "WORKING…" else "SAVE & CONNECT") }
            }
        }
        Text(status, color = McpMuted, fontSize = 10.sp)
        servers.forEach { server ->
            Card(
                colors = CardDefaults.cardColors(containerColor = McpPanel),
                border = androidx.compose.foundation.BorderStroke(1.dp, McpLine)
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(server.name, color = McpText, fontSize = 13.sp)
                    Text(server.endpoint, color = McpMuted, fontSize = 9.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy, onClick = {
                            selectedServerId = server.id
                            scope.launch {
                                busy = true
                                try {
                                    tools = manager.refreshTools(server.id)
                                    val resources = runCatching { manager.refreshResources(server.id) }.getOrDefault(emptyList())
                                    val prompts = runCatching { manager.refreshPrompts(server.id) }.getOrDefault(emptyList())
                                    status = "Refreshed " + tools.size + " tools, " + resources.size +
                                        " resources and " + prompts.size + " prompts from " + server.name + "."
                                } catch (error: Exception) {
                                    tools = emptyList()
                                    status = "Tool discovery failed: " + (error.message ?: "unknown error")
                                } finally { busy = false }
                            }
                        }) { Text("REFRESH TOOLS") }
                        OutlinedButton(enabled = !busy, onClick = {
                            manager.removeServer(server.id)
                            servers = manager.servers()
                            if (selectedServerId == server.id) {
                                selectedServerId = servers.firstOrNull()?.id
                                tools = emptyList()
                            }
                            status = "Removed server and its cached tools."
                        }) { Text("REMOVE") }
                    }
                    if (selectedServerId == server.id) {
                        tools.forEach { tool ->
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0A1322))) {
                                Column(Modifier.fillMaxWidth().padding(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(tool.name + if (tool.readOnly) " · READ ONLY" else " · OWNER APPROVAL", color = McpText, fontSize = 11.sp)
                                    if (tool.description.isNotBlank()) Text(tool.description, color = McpMuted, fontSize = 9.sp)
                                    OutlinedTextField(
                                        value = toolArguments[tool.serverId + ":" + tool.name] ?: "{}",
                                        onValueChange = { raw ->
                                            toolArguments = toolArguments + ((tool.serverId + ":" + tool.name) to raw.take(32_000))
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("Arguments JSON") },
                                        minLines = 2,
                                        maxLines = 5
                                    )
                                    OutlinedButton(
                                        enabled = !busy,
                                        onClick = {
                                            if (!runCatching { JSONObject(toolArguments[tool.serverId + ":" + tool.name].orEmpty().ifBlank { "{}" }) }.isSuccess) {
                                                status = "Arguments must be a valid JSON object."
                                            } else if (tool.readOnly) {
                                                scope.launch {
                                                    busy = true
                                                    try {
                                                        val args = JSONObject(toolArguments[tool.serverId + ":" + tool.name].orEmpty().ifBlank { "{}" })
                                                        val receipt = manager.callTool(tool.serverId, tool.name, args, ownerApproved = true)
                                                        output = receipt.text
                                                        showOutput = true
                                                        status = if (receipt.isError) "Read-only MCP tool returned an error." else "Read-only MCP tool completed."
                                                    } catch (error: Exception) {
                                                        status = "MCP tool call failed: " + (error.message ?: "unknown error")
                                                    } finally { busy = false }
                                                }
                                            } else pendingTool = tool
                                        }
                                    ) { Text(if (tool.readOnly) "RUN READ-ONLY TOOL" else "REVIEW & APPROVE") }
                                }
                            }
                        }
                    }
                }
            }
        }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("BACK TO SETTINGS") }
    }
}
