package com.deadshot.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deadshot.ai.core.github.GitCloneCommandParser
import com.deadshot.ai.core.github.GitCloneReceipt
import com.deadshot.ai.core.github.GitCommandCloneService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun RepositoryConsoleScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var command by remember { mutableStateOf("git clone https://github.com/owner/repository.git") }
    var accessToken by remember { mutableStateOf("") }
    var showPrivateAuth by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var receipt by remember { mutableStateOf<GitCloneReceipt?>(null) }
    var cloneJob by remember { mutableStateOf<Job?>(null) }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF080D17))
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Text("REPOSITORY CONSOLE", color = Color(0xFFF0F4FA), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Text("Paste a Git command. DEADSHOT validates it and performs a real clone in private app storage.", color = Color(0xFF9AA8BB), fontSize = 11.sp)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111A29)), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("COMMAND INPUT", color = Color(0xFF75DDF5), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it.take(2_048); receipt = null },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                    enabled = !busy,
                    placeholder = { Text("git clone https://github.com/owner/repository.git") }
                )
                Text("Supported: git clone [--depth N] [--branch NAME] URL [destination]", color = Color(0xFF9AA8BB), fontSize = 10.sp)
                TextButton(onClick = { showPrivateAuth = !showPrivateAuth }, enabled = !busy) {
                    Text(if (showPrivateAuth) "HIDE PRIVATE REPOSITORY AUTH" else "PRIVATE REPOSITORY? ADD READ-ONLY TOKEN")
                }
                if (showPrivateAuth) {
                    OutlinedTextField(
                        value = accessToken,
                        onValueChange = { accessToken = it.take(4_096) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        singleLine = true,
                        label = { Text("GitHub fine-grained token · Contents: read-only") },
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Text("Used only for this clone operation and not saved. Public repositories need no token or GitHub App Client ID.", color = Color(0xFF9AA8BB), fontSize = 9.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            val parsed = runCatching { GitCloneCommandParser.parse(command) }
                            if (parsed.isFailure) {
                                status = parsed.exceptionOrNull()?.message ?: "Invalid Git command."
                                receipt = null
                            } else {
                                busy = true
                                status = "Cloning " + parsed.getOrThrow().fullName + "…"
                                receipt = null
                                cloneJob = scope.launch {
                                    try {
                                        receipt = GitCommandCloneService(context).clone(
                                            commandText = command,
                                            accessToken = accessToken.takeIf { it.isNotBlank() }
                                        )
                                        status = "Clone completed. Git history and refs are preserved."
                                    } catch (cancelled: CancellationException) {
                                        status = "Clone cancelled."
                                        throw cancelled
                                    } catch (error: Exception) {
                                        status = "Clone failed: " + (error.message ?: "unknown Git error")
                                    } finally {
                                        accessToken = ""
                                        busy = false
                                        cloneJob = null
                                    }
                                }
                            }
                        },
                        enabled = !busy && command.isNotBlank()
                    ) { Text(if (busy) "CLONING…" else "RUN GIT CLONE") }
                    if (busy) {
                        TextButton(onClick = { cloneJob?.cancel() }) { Text("CANCEL") }
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                }
                if (status.isNotBlank()) Text(status, color = if (receipt != null) Color(0xFF83D6A7) else Color(0xFFB5C2D4), fontSize = 10.sp)
            }
        }
        receipt?.let { result ->
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111A29)), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("CLONE RECEIPT", color = Color(0xFF83D6A7), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(result.fullName, color = Color(0xFFF0F4FA), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Branch: " + result.branch, color = Color(0xFFB5C2D4), fontSize = 11.sp)
                    Text("HEAD: " + result.headSha, color = Color(0xFFB5C2D4), fontSize = 10.sp)
                    Text("Source files: " + result.sourceFileCount + " · Shallow clone: " + result.shallow, color = Color(0xFFB5C2D4), fontSize = 10.sp)
                    Text("Workspace: " + result.workspacePath, color = Color(0xFFB5C2D4), fontSize = 9.sp)
                }
            }
        }
        Text(
            "Safety boundary: only the allowlisted git clone operation runs here. Repository scripts, Gradle tasks, hooks and build steps are not executed automatically. Inspect licence and source before running untrusted code.",
            color = Color(0xFF8E9CB0), fontSize = 9.sp
        )
    }
}
