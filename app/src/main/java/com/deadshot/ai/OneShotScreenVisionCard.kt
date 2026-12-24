package com.deadshot.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Qwen3-1.7B is the text-only local Master Brain, not a vision model.
 * The Dashboard offers one owner-approved MediaProjection frame followed by
 * local Bengali/English OCR. Only extracted text may be sent to Qwen, using
 * confidential/local-only routing; screenshots are never passed to a provider.
 */
@Composable
internal fun OneShotScreenVisionCard(runtime: DeadshotRuntime, onProviderSettings: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF17191F)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("ANDROID-NATIVE SCREEN UNDERSTANDING", color = Color(0xFFD6D9E0), fontSize = 11.sp)
            Text(
                "DEADSHOT can capture one frame only after Android's screen-sharing consent, then run Bengali and English OCR locally. " +
                    "Qwen3-1.7B interprets the extracted text only; screenshots are never sent to a model or uploaded. " +
                    "This is text recognition, not full visual or image-understanding AI.",
                color = Color(0xFF9DA3AE), fontSize = 10.sp, lineHeight = 15.sp
            )
        }
    }
}
