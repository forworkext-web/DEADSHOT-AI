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
 * Do not pass image payloads to it; visual analysis stays disabled without a verified image adapter.
 * Screen content access remains mediated by Android's Accessibility permission
 * and the explicit system capture flow; a future image-capable adapter must be
 * installed and validated before this card offers visual analysis.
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
                "DEADSHOT uses Android Accessibility only after you enable its system permission. " +
                    "Qwen3-1.7B handles text and approved tool routing; it does not accept screenshots. " +
                    "Visual image analysis and automatic screen recording are not enabled in this build.",
                color = Color(0xFF9DA3AE), fontSize = 10.sp, lineHeight = 15.sp
            )
        }
    }
}
