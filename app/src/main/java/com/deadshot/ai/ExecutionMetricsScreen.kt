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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deadshot.ai.core.workflow.ExecutionMetricsStore

private val MetricPanel = Color(0xFF111B2B)
private val MetricMuted = Color(0xFF9EADC3)
private val MetricText = Color(0xFFE7EDF7)

@Composable
fun ExecutionMetricsScreen(onBack: () -> Unit) {
    val samples by ExecutionMetricsStore.metrics.collectAsState()
    val summaries = ExecutionMetricsStore.summaries()
    Column(
        Modifier.fillMaxSize().background(Color(0xFF070D18))
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("EXECUTION PERFORMANCE", color = MetricText, fontSize = 18.sp)
        Text(
            "Six-clock telemetry is kept in a bounded in-memory ring. It measures latency and failed stages only; no user content or screen frames are stored here.",
            color = MetricMuted, fontSize = 11.sp
        )
        Text("${samples.size} / 240 recent measurements", color = MetricMuted, fontSize = 10.sp)
        summaries.forEach { item ->
            Card(colors = CardDefaults.cardColors(containerColor = MetricPanel)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(item.clock.name.replace('_', ' '), color = MetricText, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Samples: ${item.samples}", color = MetricMuted, fontSize = 10.sp)
                        Text("Failures: ${item.failureCount}", color = MetricMuted, fontSize = 10.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Average: ${item.averageMillis} ms", color = MetricText, fontSize = 11.sp)
                        Text("P95: ${item.p95Millis} ms", color = MetricText, fontSize = 11.sp)
                    }
                }
            }
        }
        if (summaries.isEmpty()) {
            Text("No measurements have been captured yet. Start a voice, model, screen or tool task to populate this panel.", color = MetricMuted, fontSize = 11.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { ExecutionMetricsStore.clear() }, modifier = Modifier.weight(1f)) {
                Text("CLEAR METRICS")
            }
            Button(onClick = onBack, modifier = Modifier.weight(1f)) {
                Text("BACK")
            }
        }
    }
}
