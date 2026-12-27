package com.deadshot.ai

import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier

/**
 * Lightweight Compose press feedback used by the Orb. The click callback is
 * intentionally supplied by the caller; the Orb itself never navigates or
 * starts an assistant action.
 */
internal fun Modifier.deadshotPressFeedback(onClick: () -> Unit): Modifier =
    clickable(onClick = onClick)
