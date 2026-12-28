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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deadshot.ai.core.mcp.McpServerRegistry
import com.deadshot.ai.core.mcp.McpStreamableHttpClient
import com.deadshot.ai.core.mcp.McpServerConfig
import com.deadshot.ai.core.mcp.McpToolDescriptor
import com.deadshot.ai.core.mcp.McpToolInputSchemaValidator
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

private val McpScreenBackground = Color(0xFF070D18)
private val McpScreenPanel = Color(0xFF111B2B)
private val McpScreenText = Color(0xFFE7EDF7)
private val McpScreenMuted = Color(0xFF9EADC3)

/** Owner-facing configuration and approval surface for the host's MCP Streamable HTTP client. */
@Composable
fun McpToolsScreen(
    registry: McpServerRegistry,
    client: McpStreamableHttpClient,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var serverId by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var bearerToken by remember { mutableStateOf("") }
    var allowLoopbackHttp by remember { mutableStateOf(false) }
    var servers by remember { mutableStateOf(registry.listServerIds().mapNotNull { registry.get(it) }) }
    var selectedServerId by remember { mutableStateOf(servers.firstOrNull()?.id.orEmpty()) }
    var tools by remember { mutableStateOf<List<McpToolDescriptor>>(emptyList()) }
    var selectedTool by remember { mutableStateOf<McpToolDescriptor?>(null) }
    var argumentsJson by remember { mutableStateOf("{}") }
    var pendingTool by remember { mutableStateOf<McpToolDescriptor?>(null) }
    var output by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("No MCP server is connected. Add an HTTPS endpoint to begin discovery.") }
    var busy by remember { mutableStateOf(false) }

    fun refreshServers() {
        servers = registry.listServerIds().mapNotNull { registry.get(it) }
        if (selectedServerId.isBlank() || servers.none { it.id == selectedServerId }) {
            selectedServerId = servers.firstOrNull()?.id.orEmpty()
        }
    }

    if (pendingTool != null) {
        val tool = pendingTool!!
        AlertDialog(
            onDismissRequest = { pendingTool = null },
            title = { Text("Approve this MCP tool call?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Server: ${tool.serverId}")
                    Text("Tool: ${tool.name}")
                    Text("Exact arguments:")
                    Text(argumentsJson.take(2_000), color = McpScreenMuted)
                    Text(
                        "Remote tool output is untrusted data. This confirmation authorizes only this tool and these arguments.",
                        color = McpScreenMuted
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        pendingTool = null
                        scope.launch {
                            busy = true
                            try {
                                val config = requireNotNull(registry.get(tool.serverId)) {
                                    "The selected MCP server is no longer configured."
                                }
                                val args = JSONObject(argumentsJson)
                                McpToolInputSchemaValidator.validate(tool.inputSchema, args)
                                val result = client.callTool(config, tool.name, args)
                                output = result.text.take(8_000)
                                status = if (result.isError) {
                                    "The MCP server returned a tool error. No success is claimed."
                                } else {
                                    "The owner-approved MCP call returned a response. Verify the result before relying on it."
                                }
                            } catch (error: Exception) {
                                status = "MCP call failed: ${error.message ?: "unknown error"}"
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("APPROVE & RUN") }
            },
            dismissButton = { TextButton(onClick = { pendingTool = null }) { Text("CANCEL") } }
        )
    }

    Column(
        Modifier.fillMaxSize().background(McpScreenBackground)
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("UNIVERSAL MCP CONNECTIONS", color = McpScreenText, fontSize = 18.sp)
        Text(
            "Connect owner-selected MCP Streamable HTTP servers. Endpoint metadata is stored locally and bearer tokens are encrypted with Android Keystore. Tool discovery is read-only; every remote tool invocation requires a separate confirmation.",
            color = McpScreenMuted,
            fontSize = 11.sp
        )

        Card(colors = CardDefaults.cardColors(containerColor = McpScreenPanel)) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("ADD MCP SERVER", color = McpScreenText, fontSize = 12.sp)
                OutlinedTextField(
                    value = serverId,
                    onValueChange = { serverId = it.lowercase(Locale.ROOT).filter { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '-' }.take(40) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Server ID (2–40 chars)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it.take(2_048) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("MCP endpoint URL") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = bearerToken,
                    onValueChange = { bearerToken = it.take(4_096) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Bearer token (optional)") },
                    singleLine = true
                )
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(checked = allowLoopbackHttp, onCheckedChange = { allowLoopbackHttp = it })
                    Text("Allow HTTP only for localhost / 127.0.0.1 development", color = McpScreenMuted, fontSize = 10.sp)
                }
                Button(
                    enabled = !busy && serverId.length >= 2 && endpoint.isNotBlank() &&
                        servers.none { it.id == serverId },
                    onClick = {
                        scope.launch {
                            busy = true
                            status = "Validating the endpoint and saving encrypted credentials…"
                            try {
                                registry.save(serverId, endpoint, bearerToken, allowLoopbackHttp)
                                refreshServers()
                                selectedServerId = serverId
                                bearerToken = ""
                                tools = client.listTools(requireNotNull(registry.get(serverId)))
                                selectedTool = null
                                status = "Connected. Discovered ${tools.size} tool(s)."
                            } catch (error: Exception) {
                                status = "MCP connection failed: ${error.message ?: "unknown error"}"
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text(if (busy) "CONNECTING…" else "SAVE & DISCOVER TOOLS") }
            }
        }

        Text(status, color = McpScreenMuted, fontSize = 11.sp)
        if (output.isNotBlank()) {
            Card(colors = CardDefaults.cardColors(containerColor = McpScreenPanel)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("LAST MCP RESPONSE · UNTRUSTED", color = McpScreenText, fontSize = 11.sp)
                    Text(output, color = McpScreenMuted, fontSize = 10.sp)
                }
            }
        }

        Text("CONFIGURED SERVERS", color = McpScreenText, fontSize = 12.sp)
        servers.forEach { server ->
            Card(colors = CardDefaults.cardColors(containerColor = McpScreenPanel)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(server.id, color = McpScreenText, fontSize = 12.sp)
                    Text(server.endpoint, color = McpScreenMuted, fontSize = 9.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                selectedServerId = server.id
                                scope.launch {
                                    busy = true
                                    try {
                                        tools = client.listTools(server)
                                        selectedTool = null
                                        status = "Discovered ${tools.size} tool(s) from ${server.id}."
                                    } catch (error: Exception) {
                                        tools = emptyList()
                                        selectedTool = null
                                        status = "Discovery failed: ${error.message ?: "unknown error"}"
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        ) { Text("REFRESH TOOLS") }
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                registry.remove(server.id)
                                refreshServers()
                                if (selectedServerId == server.id) {
                                    tools = emptyList()
                                    selectedTool = null
                                }
                                status = "Removed MCP server ${server.id}."
                            }
                        ) { Text("REMOVE") }
                    }
                }
            }
        }

        if (selectedServerId.isNotBlank() && tools.isNotEmpty()) {
            Text("DISCOVERED TOOLS · ${tools.size}", color = McpScreenText, fontSize = 12.sp)
            tools.forEach { tool ->
                Card(colors = CardDefaults.cardColors(containerColor = McpScreenPanel)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tool.name, color = McpScreenText, fontSize = 12.sp)
                        Text(tool.description.ifBlank { "No description supplied." }.take(500), color = McpScreenMuted, fontSize = 10.sp)
                        Text("INPUT SCHEMA: ${tool.inputSchema}", color = McpScreenMuted, fontSize = 9.sp)
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                selectedTool = tool
                                argumentsJson = "{}"
                            }
                        ) { Text(if (selectedTool?.name == tool.name) "SELECTED" else "SELECT TOOL") }
                    }
                }
            }
            selectedTool?.let { tool ->
                Card(colors = CardDefaults.cardColors(containerColor = McpScreenPanel)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("ARGUMENTS · ${tool.name}", color = McpScreenText, fontSize = 11.sp)
                        OutlinedTextField(
                            value = argumentsJson,
                            onValueChange = { argumentsJson = it.take(64 * 1024) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("JSON arguments") },
                            minLines = 3
                        )
                        Button(
                            enabled = !busy,
                            onClick = {
                                runCatching {
                                    val args = JSONObject(argumentsJson)
                                    McpToolInputSchemaValidator.validate(tool.inputSchema, args)
                                }.onSuccess {
                                    pendingTool = tool
                                }.onFailure {
                                    status = "Arguments rejected: ${it.message ?: "invalid JSON or schema"}"
                                }
                            }
                        ) { Text("REVIEW & APPROVE CALL") }
                    }
                }
            }
        }

        TextButton(onClick = onBack) { Text("BACK") }
    }
}
