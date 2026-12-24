package com.deadshot.ai

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deadshot.ai.core.photo.LocalPhotoProcessingEngine
import com.deadshot.ai.core.photo.NormalizedPhotoCrop
import com.deadshot.ai.core.photo.PhotoEditPlan
import com.deadshot.ai.core.photo.PhotoOutputFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val PhotoInk = Color(0xFF080D17)
private val PhotoPanel = Color(0xFF141D2B)
private val PhotoText = Color(0xFFE8F1FF)
private val PhotoMuted = Color(0xFF9BACBF)
private val PhotoAccent = Color(0xFF52D9FF)

/** On-device crop/rotate/color/resize editor; advanced generative edits remain separate capabilities. */
@Composable
fun PhotoStudioScreen(engine: LocalPhotoProcessingEngine, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<Uri?>(null) }
    var rotation by remember { mutableStateOf(0) }
    var brightness by remember { mutableStateOf(0f) }
    var contrast by remember { mutableStateOf(1f) }
    var saturation by remember { mutableStateOf(1f) }
    var centerCrop by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Select a photo. Processing stays on this device.") }
    var galleryUri by remember { mutableStateOf<Uri?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            source = uri
            galleryUri = null
            status = "Photo selected. Adjust it and save a verified copy to Gallery."
        }
    }

    Column(
        Modifier.fillMaxSize().background(PhotoInk).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("PHOTO STUDIO", color = PhotoText, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                Text("Local editing · private processing · 2K output", color = PhotoMuted, fontSize = 10.sp)
            }
            OutlinedButton(onClick = onBack) { Text("BACK") }
        }

        Card(colors = CardDefaults.cardColors(containerColor = PhotoPanel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(source?.lastPathSegment ?: "NO IMAGE SELECTED", color = PhotoText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { picker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                    Text("CHOOSE PHOTO")
                }
                OutlinedButton(
                    onClick = {
                        val selected = source ?: return@OutlinedButton
                        busy = true
                        galleryUri = null
                        status = "Preparing on-demand subject segmentation… first use may download the Google Play services model."
                        scope.launch {
                            try {
                                val receipt = engine.extractSubject(selected, maxLongEdge = 2560)
                                status = "Transparent subject PNG verified (${receipt.width}×${receipt.height}). Saving to Gallery…"
                                galleryUri = engine.exportToGallery(receipt)
                                status = "Subject cut-out saved to Pictures/DEADSHOT AI. SHA-256: ${receipt.sha256}"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                status = "Subject segmentation failed or its on-demand model is unavailable: ${error.message ?: "unknown error"}"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = source != null && !busy
                ) { Text("CUT OUT SUBJECT · TRANSPARENT PNG") }
                OutlinedButton(
                    onClick = {
                        val selected = source ?: return@OutlinedButton
                        busy = true
                        galleryUri = null
                        status = "Detecting the main foreground subject and attempting small-area local inpainting…"
                        scope.launch {
                            try {
                                val receipt = engine.removeForegroundObject(
                                    selected, maxLongEdge = 1600, foregroundThreshold = 0.68f
                                )
                                status = "Foreground removal preview generated (${receipt.width}×${receipt.height}). Saving to Gallery…"
                                galleryUri = engine.exportToGallery(receipt)
                                status = "Object-removal preview saved. This is local colour-propagation inpainting, not neural/generative restoration. SHA-256: ${receipt.sha256}"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                status = "Object removal was safely blocked or failed: ${error.message ?: "unknown error"}"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = source != null && !busy
                ) { Text("REMOVE MAIN SUBJECT · SMALL-AREA INPAINTING") }
                OutlinedButton(
                    onClick = {
                        val selected = source ?: return@OutlinedButton
                        busy = true
                        galleryUri = null
                        status = "Loading the verified Real-ESRGAN x4 model on CPU…"
                        scope.launch {
                            try {
                                val receipt = engine.restoreNeuralX4(selected)
                                status = "Neural 4x result verified (${receipt.width}×${receipt.height}). Saving to Gallery…"
                                galleryUri = engine.exportToGallery(receipt)
                                status = "Real-ESRGAN x4 result saved. SHA-256: ${receipt.sha256}"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                status = "Neural restoration unavailable or failed safely: ${error.message ?: "unknown error"}"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = source != null && !busy
                ) { Text("NEURAL 4X UPSCALE · SAVE TO GALLERY") }
                Text(
                    "Local crop/rotate/color, foreground cut-out and bounded small-area inpainting are supported. Inpainting may blur texture; Real-ESRGAN 4x neural super-resolution is available on demand. Generative object removal and hidden-detail reconstruction are not included.",
                    color = PhotoMuted, fontSize = 10.sp, lineHeight = 15.sp
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = PhotoPanel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TRANSFORM", color = PhotoText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Center crop 5% each edge", color = PhotoText, modifier = Modifier.weight(1f), fontSize = 11.sp)
                    Checkbox(checked = centerCrop, onCheckedChange = { centerCrop = it }, enabled = !busy)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Rotation: ${rotation}°", color = PhotoText, modifier = Modifier.weight(1f), fontSize = 11.sp)
                    OutlinedButton(onClick = { rotation = (rotation + 90) % 360 }, enabled = !busy) { Text("ROTATE 90°") }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = PhotoPanel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("COLOR ADJUSTMENTS", color = PhotoText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text("Brightness: ${"%.2f".format(brightness)}", color = PhotoText, fontSize = 11.sp)
                Slider(value = brightness, onValueChange = { brightness = it }, valueRange = -0.5f..0.5f, enabled = !busy)
                Text("Contrast: ${"%.2f".format(contrast)}", color = PhotoText, fontSize = 11.sp)
                Slider(value = contrast, onValueChange = { contrast = it }, valueRange = 0.5f..1.5f, enabled = !busy)
                Text("Saturation: ${"%.2f".format(saturation)}", color = PhotoText, fontSize = 11.sp)
                Slider(value = saturation, onValueChange = { saturation = it }, valueRange = 0f..2f, enabled = !busy)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { brightness = 0f; contrast = 1f; saturation = 1f; rotation = 0; centerCrop = false },
                        enabled = !busy, modifier = Modifier.weight(1f)
                    ) { Text("RESET") }
                    Button(
                        onClick = {
                            val selected = source ?: return@Button
                            busy = true
                            galleryUri = null
                            status = "Processing image locally…"
                            scope.launch {
                                try {
                                    val plan = PhotoEditPlan(
                                        crop = if (centerCrop) NormalizedPhotoCrop(0.05f, 0.05f, 0.95f, 0.95f) else NormalizedPhotoCrop.FULL,
                                        rotationDegrees = rotation,
                                        brightness = brightness,
                                        contrast = contrast,
                                        saturation = saturation,
                                        maxLongEdge = 2560,
                                        outputFormat = PhotoOutputFormat.JPEG,
                                        jpegQuality = 92
                                    )
                                    val receipt = engine.edit(selected, plan)
                                    status = "Edited copy verified (${receipt.width}×${receipt.height}). Saving to Gallery…"
                                    galleryUri = engine.exportToGallery(receipt)
                                    status = "Saved to Pictures/DEADSHOT AI. SHA-256: ${receipt.sha256}"
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    status = "Photo edit failed: ${error.message ?: "unknown error"}"
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = source != null && !busy,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = PhotoAccent, contentColor = PhotoInk)
                    ) { Text(if (busy) "PROCESSING…" else "EDIT & SAVE") }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = PhotoPanel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(if (busy) "PROCESSING" else "RESULT", color = PhotoAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(status, color = PhotoText, fontSize = 10.sp, lineHeight = 15.sp)
                galleryUri?.let { Text("Gallery item: $it", color = PhotoMuted, fontSize = 9.sp) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
