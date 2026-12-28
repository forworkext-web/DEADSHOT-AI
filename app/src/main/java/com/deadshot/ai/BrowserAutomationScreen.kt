package com.deadshot.ai

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import com.deadshot.ai.core.browser.BrowserAutomationSession
import kotlinx.coroutines.launch

@Composable
fun BrowserAutomationScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val browserState by BrowserAutomationSession.state.collectAsState()
    var address by remember { mutableStateOf("https://example.com") }
    var actionMessage by remember { mutableStateOf("") }
    var currentView by remember { mutableStateOf<WebView?>(null) }

    BackHandler(enabled = currentView?.canGoBack() == true) {
        currentView?.goBack()
    }

    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("DEADSHOT BROWSER", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("HTTPS address") }
            )
            Button(onClick = {
                scope.launch {
                    val result = runCatching { BrowserAutomationSession.navigate(address) }
                    actionMessage = result.fold({ "Page loaded." }, { it.message ?: "Navigation failed." })
                }
            }) { Text("GO") }
        }
        Text(
            text = when {
                browserState.loading -> "Loading ${browserState.currentUrl}"
                browserState.error.isNotBlank() -> "Error: ${browserState.error}"
                browserState.currentUrl.isNotBlank() -> "${browserState.title} · ${browserState.currentUrl}"
                else -> "Ready. Navigate to a public HTTPS page."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (actionMessage.isNotBlank()) Text(actionMessage, style = MaterialTheme.typography.bodySmall)
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx -> WebView(ctx).also { view ->
                currentView = view
                BrowserAutomationSession.attach(view)
            } },
            update = { view -> if (currentView !== view) currentView = view }
        )
        Text(
            "Commands: navigate to URL · snapshot current page · click exact visible label · fill empty field labelled. Click/fill require approval; forms are never submitted.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    DisposableEffect(context) {
        onDispose {
            currentView?.let { view ->
                BrowserAutomationSession.detach(view)
                view.stopLoading()
                view.destroy()
            }
            currentView = null
        }
    }
}
