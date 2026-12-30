package com.deadshot.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.Qwen3OutputAdapter
import com.deadshot.ai.core.brain.DeadshotBrain
import com.deadshot.ai.core.brain.ConversationContextBuilder
import com.deadshot.ai.core.brain.ConversationContextEntry
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelImage
import com.deadshot.ai.core.brain.ModelFileAttachment
import org.json.JSONObject
import com.deadshot.ai.core.brain.ProviderMode
import com.deadshot.ai.core.brain.runCatchingCancellable
import com.deadshot.ai.core.brain.PendingSkillApproval
import com.deadshot.ai.core.memory.EncryptedMemoryStore
import com.deadshot.ai.core.memory.ConversationSessionStore
import com.deadshot.ai.core.memory.ConversationSession
import com.deadshot.ai.core.memory.MemoryEntry
import com.deadshot.ai.core.memory.saveBounded
import com.deadshot.ai.core.memory.searchRelevant
import com.deadshot.ai.core.skills.SkillInvocationParser
import com.deadshot.ai.core.workflow.WorkflowPlanParser
import com.deadshot.ai.core.workflow.CreatorWorkflowPlanFactory
import com.deadshot.ai.core.workflow.CreatorProjectHistoryStore
import com.deadshot.ai.core.workflow.CreatorProjectLifecycleManager
import com.deadshot.ai.core.workflow.AndroidKeystoreCreatorProjectDataProtector
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.media.CreatorFinalExportArtifact
import com.deadshot.ai.core.workflow.CreatorProjectRecord
import com.deadshot.ai.core.workflow.WorkflowStepStatus
import com.deadshot.ai.core.workflow.WorkflowStepResult
import com.deadshot.ai.core.workflow.WorkflowCheckpointCodec
import com.deadshot.ai.core.providers.Qwen3Runtime
import com.deadshot.ai.core.providers.Qwen3DiagnosticSnapshot
import com.deadshot.ai.core.providers.LocalModelMemoryBudget
import com.deadshot.ai.core.device.DeviceOwnerCommandParser
import com.deadshot.ai.core.device.DeviceOwnerCommand
import com.deadshot.ai.core.brain.ProactiveIntelligenceEngine
import com.deadshot.ai.core.brain.DeviceHealthSnapshot
import com.deadshot.ai.core.device.AccessibilityDiagnosticAction
import com.deadshot.ai.core.device.DeadshotAccessibilityService
import com.deadshot.ai.core.device.LocalScreenOcrEngine
import com.deadshot.ai.core.device.LiveScreenShareService
import com.deadshot.ai.core.device.LiveScreenShareSession

import com.deadshot.ai.core.agent.MasterAgentCoordinator
import com.deadshot.ai.core.character.CharacterModeController
import com.deadshot.ai.core.character.DualCharacterDebateIntent
import com.deadshot.ai.core.character.DualCharacterDebateSessionController
import com.deadshot.ai.core.audio.OfflineAsrRuntime
import com.deadshot.ai.core.audio.AudioSpeechOutput
import com.deadshot.ai.core.audio.AudioUiStateStore
import com.deadshot.ai.core.audio.AudioUiEvent
import com.deadshot.ai.core.audio.AudioCaptureController
import com.deadshot.ai.core.audio.AudioUiMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val AiPanel = Color(0xFF11151D)
private val AiMuted = Color(0xFF9AA4B2)
private val AiText = Color(0xFFF1F3F6)
private val AiAccent = Color(0xFFD12C45)

private data class ChatLine(
    val id: Int,
    val isUser: Boolean,
    val text: String,
    /** Device observations stay visible in this session but are never replayed to a model. */
    val includeInModelContext: Boolean = true,
    /** Voice events are journaled at the audio source, including when Chat is off-screen. */
    val persistToSession: Boolean = true,
    /** Retain attachment text in model context and encrypted history without displaying it inline. */
    val modelContextText: String? = null,
    val persistedText: String? = null
)

private data class QueuedChatPrompt(val text: String, val lineId: Int)


/**
 * Reuses one Android recognizer across foreground Talk turns, as OpenUltron does.
 * A disconnected recognition service is recreated with bounded backoff instead
 * of failing immediately. This path is only entered after the owner accepts the
 * Android 11 network-processing disclosure.
 */
private object AndroidSpeechFallbackRecognizer {
    private var recognizer: SpeechRecognizer? = null
    private var pending: kotlinx.coroutines.CancellableContinuation<String>? = null
    private var disconnects = 0

    suspend fun recognize(context: Context, languageTag: String): String {
        require(SpeechRecognizer.isRecognitionAvailable(context)) {
            "Android does not expose a speech recognition service on this device."
        }
        return withContext(Dispatchers.Main.immediate) {
            withTimeout(60_000L) {
                suspendCancellableCoroutine { continuation ->
                    begin(context.applicationContext, languageTag, continuation)
                    continuation.invokeOnCancellation {
                        Handler(Looper.getMainLooper()).post {
                            if (pending === continuation) {
                                pending = null
                                runCatching { recognizer?.cancel() }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun begin(
        context: Context,
        languageTag: String,
        continuation: kotlinx.coroutines.CancellableContinuation<String>
    ) {
        if (!continuation.isActive) return
        val active = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
            recognizer = it
        }
        pending = continuation
        active.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onResults(results: Bundle?) {
                if (pending !== continuation || recognizer !== active) return
                pending = null
                disconnects = 0
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (continuation.isActive) {
                    if (text.isNotBlank()) continuation.resume(text)
                    else continuation.resumeWithException(
                        IllegalStateException("Android speech service returned no recognized words.")
                    )
                }
            }

            override fun onError(error: Int) {
                if (pending !== continuation || recognizer !== active) return
                when (error) {
                    SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> {
                        active.destroy()
                        recognizer = null
                        if (++disconnects <= MAX_RECONNECTS) {
                            Handler(Looper.getMainLooper()).postDelayed(
                                { begin(context, languageTag, continuation) },
                                RECONNECT_DELAY_MS * disconnects
                            )
                        } else {
                            disconnects = 0
                            fail(continuation, "Android speech service repeatedly disconnected.")
                        }
                    }
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                        fail(continuation, "Android speech service did not capture a complete sentence (error $error).")
                    }
                    else -> fail(continuation, "Android speech service failed (error $error).")
                }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putStringArrayListExtra(
                "android.speech.extra.BIASING_STRINGS",
                arrayListOf("DEADSHOT", "Normal mode", "Dark mode", "stop", "cancel")
            )
        }
        try {
            active.startListening(intent)
        } catch (error: Exception) {
            fail(continuation, error.message ?: "Android speech service could not start.")
        }
    }

    private fun fail(
        continuation: kotlinx.coroutines.CancellableContinuation<String>,
        message: String
    ) {
        if (pending !== continuation) return
        pending = null
        disconnects = 0
        if (continuation.isActive) continuation.resumeWithException(IllegalStateException(message))
    }

    fun shutdown() {
        pending?.cancel()
        pending = null
        disconnects = 0
        recognizer?.let { runCatching { it.cancel(); it.destroy() } }
        recognizer = null
    }

    private const val MAX_RECONNECTS = 3
    private const val RECONNECT_DELAY_MS = 1_000L
}

private suspend fun recognizeWithAndroidSpeechFallback(context: Context): String =
    AndroidSpeechFallbackRecognizer.recognize(
        context,
        Locale.getDefault().toLanguageTag().takeIf { it.isNotBlank() && it != "und" } ?: "en-US"
    )

private const val MAX_CHAT_ATTACHMENT_TEXT_CHARS = 6_000
private const val MAX_CHAT_ATTACHMENT_BYTES = 64 * 1024

private fun encodeChatImageForOcr(context: Context, uri: android.net.Uri): ByteArray {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val boundsStream = context.contentResolver.openInputStream(uri)
        ?: throw IllegalArgumentException("Android could not open the selected image.")
    boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Selected image dimensions are invalid." }
    var sampleSize = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 2_560) sampleSize *= 2
    val options = BitmapFactory.Options().apply {
        inJustDecodeBounds = false
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    val decoded = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, options)
    } ?: throw IllegalArgumentException("Android could not decode the selected image.")
    val scale = minOf(1f, 1_280f / maxOf(decoded.width, decoded.height).toFloat())
    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(
        decoded, (decoded.width * scale).toInt().coerceAtLeast(1),
        (decoded.height * scale).toInt().coerceAtLeast(1), true
    ) else decoded
    try {
        var quality = 88
        while (quality >= 55) {
            val output = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, output)
            val bytes = output.toByteArray()
            if (bytes.size <= 2 * 1024 * 1024) return bytes
            quality -= 8
        }
        throw IllegalArgumentException("The selected image is too large after safe compression.")
    } finally {
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
    }
}

private val DEEPSEEK_DOCUMENT_MIME_BY_EXTENSION = mapOf(
    "pdf" to "application/pdf",
    "doc" to "application/msword",
    "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "ppt" to "application/vnd.ms-powerpoint",
    "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "xls" to "application/vnd.ms-excel",
    "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "epub" to "application/epub+zip",
    "mobi" to "application/x-mobipocket-ebook"
)

private fun deepSeekDocumentMetadata(context: Context, uri: android.net.Uri): Pair<String, String> {
    var displayName: String? = null
    context.contentResolver.query(
        uri,
        arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0) displayName = cursor.getString(index)
        }
    }
    val originalName = displayName?.substringAfterLast('/')?.take(512).orEmpty()
    val extension = originalName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val resolverMime = context.contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
    val mime = DEEPSEEK_DOCUMENT_MIME_BY_EXTENSION[extension]
        ?: DEEPSEEK_DOCUMENT_MIME_BY_EXTENSION.entries.firstOrNull { it.value == resolverMime }?.value
        ?: throw IllegalArgumentException("DeepSeek document upload currently supports PDF, DOC, DOCX, PPT, PPTX, XLS, XLSX, EPUB and MOBI.")
    val extensionForMime = DEEPSEEK_DOCUMENT_MIME_BY_EXTENSION.entries.first { it.value == mime }.key
    val rawStem = originalName.substringBeforeLast('.', originalName).ifBlank { "document" }
    var safeStem = rawStem.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_', '.').take(110)
        .ifBlank { "document" }
    if (safeStem.firstOrNull()?.isLetterOrDigit() != true) safeStem = "document_$safeStem"
    val safeName = "$safeStem.$extensionForMime"
    require(safeName.matches(Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$"))) { "Document filename is invalid." }
    return safeName to mime
}

private fun isDeepSeekDocumentCandidate(context: Context, uri: android.net.Uri): Boolean =
    runCatching { deepSeekDocumentMetadata(context, uri) }.isSuccess

private class WipingByteArrayOutputStream : ByteArrayOutputStream() {
    fun wipe() {
        buf.fill(0)
        reset()
    }
}

private fun readDeepSeekDocumentAttachment(context: Context, uri: android.net.Uri): ModelFileAttachment {
    val (fileName, mimeType) = deepSeekDocumentMetadata(context, uri)
    var declaredSize: Long? = null
    context.contentResolver.query(
        uri,
        arrayOf(android.provider.OpenableColumns.SIZE),
        null,
        null,
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
            if (index >= 0 && !cursor.isNull(index)) declaredSize = cursor.getLong(index)
        }
    }
    declaredSize?.takeIf { it >= 0L }?.let {
        require(it <= ModelFileAttachment.MAX_BYTES) { "DeepSeek mobile uploads are limited to 16 MiB per document." }
    }
    val output = WipingByteArrayOutputStream()
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(8 * 1024)
            try {
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= ModelFileAttachment.MAX_BYTES) { "DeepSeek mobile uploads are limited to 16 MiB per document." }
                    output.write(buffer, 0, count)
                }
            } finally {
                buffer.fill(0)
            }
        } ?: throw IllegalArgumentException("Android could not open the selected document.")
        val bytes = output.toByteArray()
        return try {
            ModelFileAttachment(
                fileName = fileName,
                mimeType = mimeType,
                purpose = if (fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("pdf", "doc", "docx", "ppt", "pptx")) {
                    "rich_layout_recognition"
                } else {
                    "user_data"
                },
                bytes = bytes
            )
        } catch (error: Exception) {
            bytes.fill(0)
            throw error
        }
    } finally {
        output.wipe()
    }
}

private fun readChatTextAttachment(context: Context, uri: android.net.Uri): String {
    val mime = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
    require(mime.startsWith("text/") || mime == "application/json") {
        "Only plain-text, Markdown and JSON documents can currently be attached."
    }
    val output = ByteArrayOutputStream()
    context.contentResolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= MAX_CHAT_ATTACHMENT_BYTES) { "Text attachment exceeds the 64 KiB limit." }
            output.write(buffer, 0, count)
        }
    } ?: throw IllegalArgumentException("Android could not open the selected document.")
    return output.toString(Charsets.UTF_8.name()).replace('\u0000', ' ')
        .take(MAX_CHAT_ATTACHMENT_TEXT_CHARS).trim()
}


@Composable
fun AssistantChatScreen(
    brain: DeadshotBrain,
    boardroom: MasterAgentCoordinator,
    onSetup: () -> Unit,
    workflowScope: CoroutineScope,
    initialPrompt: String? = null,
    onInitialPromptConsumed: () -> Unit = {},
    autoStartVoice: Boolean = false,
    onAutoStartVoiceConsumed: () -> Unit = {},
    initialSessionId: String? = null,
    onInitialSessionConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val toolExecutionActive by brain.toolExecutionActive.collectAsState()
    val memoryStore = remember(context) { EncryptedMemoryStore(context.applicationContext) }
    val conversationStore = remember(context) { AudioUiStateStore.conversationStore(context.applicationContext) }
    val projectHistory = remember(context) { CreatorProjectHistoryStore(File(context.filesDir, "creator-history"), AndroidKeystoreCreatorProjectDataProtector()) }
    val qwen3Runtime = remember(context) { Qwen3Runtime.getInstance(context.applicationContext) }
    val offlineAsr = remember(context) { OfflineAsrRuntime(context.applicationContext) }
    // Readiness polling below is non-initializing; the native engine starts only
    // from an explicit local-model load or an actual local inference request.
    val lines = remember { mutableStateListOf<ChatLine>() }
    val memoryItems = remember { mutableStateListOf<MemoryEntry>() }
    val pendingApprovals = remember { mutableStateListOf<PendingSkillApproval>() }
    var draft by remember(initialPrompt) { mutableStateOf(initialPrompt.orEmpty()) }
    var autoSubmittedPrompt by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var streamingResponse by remember { mutableStateOf("") }
    var activePromptJob by remember { mutableStateOf<Job?>(null) }
    var workflowProcessing by remember { mutableStateOf(false) }
    var localBrainLoading by remember { mutableStateOf(false) }
    var memoryBusy by remember { mutableStateOf(false) }
    var showMemory by remember { mutableStateOf(true) }
    var showScreenShareControls by remember { mutableStateOf(false) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var nextId by remember { mutableStateOf(0) }
    var historyRestored by remember { mutableStateOf(false) }
    var activeSessionId by remember { mutableStateOf<String?>(AudioUiStateStore.currentSessionId()) }
    var deepSeekConversationHistory by remember(activeSessionId) { mutableStateOf<List<String>>(emptyList()) }
    var deepSeekHistorySensitivity by remember(activeSessionId) { mutableStateOf<DataSensitivity?>(null) }
    var lastPersistedLineId by remember { mutableStateOf(-1) }
    val scope = workflowScope
    val queuedPrompts = remember { mutableStateListOf<QueuedChatPrompt>() }
    var voiceStatus by remember { mutableStateOf("") }
    var pendingVoiceModePermissionCommand by remember { mutableStateOf<com.deadshot.ai.core.audio.VoiceConversationMode.Command?>(null) }
    var pendingAttachmentContext by remember(activeSessionId) { mutableStateOf("") }
    var pendingAttachmentLabel by remember(activeSessionId) { mutableStateOf("") }
    var attachmentBusy by remember(activeSessionId) { mutableStateOf(false) }
    var pendingDeepSeekVisionImage by remember(activeSessionId) { mutableStateOf<ModelImage?>(null) }
    var sendImageToDeepSeek by remember(activeSessionId) { mutableStateOf(false) }
    var pendingDeepSeekDocument by remember(activeSessionId) { mutableStateOf<ModelFileAttachment?>(null) }
    var sendDocumentToDeepSeek by remember(activeSessionId) { mutableStateOf(false) }
    DisposableEffect(activeSessionId) {
        onDispose {
            pendingDeepSeekVisionImage?.bytes?.fill(0)
            pendingDeepSeekDocument?.bytes?.fill(0)
        }
    }
    val attachmentOcrEngine = remember(context) { LocalScreenOcrEngine(context.applicationContext) }
    val imageAttachmentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            attachmentBusy = true
            voiceStatus = "Reading image locally with Bengali/English OCR…"
            var cloudVisionCopy: ByteArray? = null
            var localJpeg: ByteArray? = null
            try {
                localJpeg = withContext(Dispatchers.IO) { encodeChatImageForOcr(context, uri) }
                cloudVisionCopy = localJpeg?.copyOf()
                val ocr = attachmentOcrEngine.recognize(requireNotNull(localJpeg))
                pendingDeepSeekDocument?.bytes?.fill(0)
                pendingDeepSeekDocument = null
                sendDocumentToDeepSeek = false
                pendingDeepSeekVisionImage?.bytes?.fill(0)
                pendingDeepSeekVisionImage = ModelImage("image/jpeg", requireNotNull(cloudVisionCopy))
                cloudVisionCopy = null
                sendImageToDeepSeek = false
                pendingAttachmentContext = ocr.text.ifBlank {
                    "No readable text was detected in this image. Qwen3-1.7B cannot interpret raw pixels."
                }
                pendingAttachmentLabel = "Image · local OCR"
                voiceStatus = if (ocr.text.isBlank()) "No text was detected; Qwen3-1.7B is text-only."
                    else "Image text extracted locally and attached."
            } catch (error: Exception) {
                cloudVisionCopy?.fill(0)
                pendingDeepSeekVisionImage?.bytes?.fill(0)
                pendingDeepSeekVisionImage = null
                sendImageToDeepSeek = false
                voiceStatus = "Image attachment failed: ${error.message ?: "local OCR error"}"
            } finally {
                localJpeg?.fill(0)
                attachmentBusy = false
            }
        }
    }
    val documentAttachmentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            attachmentBusy = true
            try {
                val isDeepSeekDocument = withContext(Dispatchers.IO) { isDeepSeekDocumentCandidate(context, uri) }
                if (isDeepSeekDocument) {
                    val file = withContext(Dispatchers.IO) { readDeepSeekDocumentAttachment(context, uri) }
                    pendingDeepSeekVisionImage?.bytes?.fill(0)
                    pendingDeepSeekVisionImage = null
                    sendImageToDeepSeek = false
                    pendingDeepSeekDocument?.bytes?.fill(0)
                    pendingDeepSeekDocument = file
                    sendDocumentToDeepSeek = false
                    pendingAttachmentContext = "A document named ${file.fileName} is attached. Enable the explicit DeepSeek upload option to parse its text and layout."
                    pendingAttachmentLabel = "DeepSeek document · ${file.fileName}"
                    voiceStatus = "Document ready. Enable the non-confidential DeepSeek upload option to parse it."
                } else {
                    val text = withContext(Dispatchers.IO) { readChatTextAttachment(context, uri) }
                    require(text.isNotBlank()) { "The selected document is empty." }
                    pendingDeepSeekDocument?.bytes?.fill(0)
                    pendingDeepSeekDocument = null
                    sendDocumentToDeepSeek = false
                    pendingDeepSeekVisionImage?.bytes?.fill(0)
                    pendingDeepSeekVisionImage = null
                    sendImageToDeepSeek = false
                    pendingAttachmentContext = text
                    pendingAttachmentLabel = "Text document"
                    voiceStatus = "Text document attached locally."
                }
            } catch (error: Exception) {
                voiceStatus = "Document attachment failed: ${error.message ?: "unsupported document"}"
            } finally { attachmentBusy = false }
        }
    }
    val listState = rememberLazyListState()
    val liveScreenShareState by LiveScreenShareSession.state.collectAsState()
    val liveScreenOcrEngine = remember(context) { LocalScreenOcrEngine(context.applicationContext) }
    val liveScreenFrameProcessing = remember { AtomicBoolean(false) }
    var screenShareUiError by remember { mutableStateOf("") }
    val screenProjectionManager = remember(context) {
        context.getSystemService(MediaProjectionManager::class.java)
    }
    val liveScreenPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val permissionData = result.data
        if (result.resultCode != android.app.Activity.RESULT_OK || permissionData == null) {
            screenShareUiError = "Android screen-sharing permission was not granted."
        } else {
            val serviceIntent = Intent(context, LiveScreenShareService::class.java).apply {
                action = LiveScreenShareService.ACTION_START
                putExtra(LiveScreenShareService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(LiveScreenShareService.EXTRA_RESULT_DATA, permissionData)
            }
            runCatching { context.startForegroundService(serviceIntent) }
                .onSuccess { screenShareUiError = "" }
                .onFailure { error ->
                    screenShareUiError = "Could not start live screen sharing: ${error.message ?: "Android rejected the service."}"
                    LiveScreenShareSession.markFailed(screenShareUiError)
                }
        }
    }

    DisposableEffect(context) {
        LiveScreenShareSession.setFrameConsumer { frame ->
            if (!liveScreenFrameProcessing.compareAndSet(false, true)) {
                frame.fill(0)
            } else {
                scope.launch {
                    try {
                        val recognized = withContext(Dispatchers.IO) {
                            liveScreenOcrEngine.recognize(frame)
                        }
                        LiveScreenShareSession.publishOcr(recognized.text)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        LiveScreenShareSession.publishOcrError(error.message ?: "Unknown local OCR error.")
                    } finally {
                        frame.fill(0)
                        liveScreenFrameProcessing.set(false)
                    }
                }
            }
        }
        onDispose {
            LiveScreenShareSession.setFrameConsumer(null)
            context.stopService(Intent(context, LiveScreenShareService::class.java))
            LiveScreenShareSession.markStopped("Chat closed; live screen sharing was stopped and frame data was cleared.")
        }
    }
    var isListening by remember { mutableStateOf(false) }
    var isSpeaking by remember { mutableStateOf(false) }
    var offlineRecordingJob by remember { mutableStateOf<Job?>(null) }
    var autoSubmitNextVoiceResult by remember { mutableStateOf(false) }
    var submitRecognizedVoiceDraft by remember { mutableStateOf(false) }
    var speakNextResponse by remember { mutableStateOf(false) }
    var restoreAlwaysReadyAfterManual by remember { mutableStateOf(false) }
    var pendingFallbackAutoSubmit by remember { mutableStateOf(false) }
    var activeUtteranceId by remember { mutableStateOf<String?>(null) }
    // The bounded event log preserves concurrent voice and environmental responses.
    val sharedAudioState by AudioUiStateStore.state.collectAsState()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun speakResponse(text: String) {
        val utteranceId = "deadshot-neural-" + UUID.randomUUID().toString()
        activeUtteranceId = utteranceId
        isSpeaking = true
        AudioSpeechOutput.speak(context, text) { failure ->
            mainHandler.post {
                if (activeUtteranceId != utteranceId) return@post
                activeUtteranceId = null
                isSpeaking = false
                when (failure) {
                    null -> {
                        if (AudioCaptureController.isActive) AudioUiStateStore.armed()
                        else AudioUiStateStore.idle("Speech playback finished.")
                    }
                    is CancellationException -> {
                        if (AudioCaptureController.isActive) AudioUiStateStore.armed()
                        else AudioUiStateStore.idle("Speech playback interrupted.")
                    }
                    else -> AudioUiStateStore.error(
                        "Offline neural speech failed: ${failure.message ?: "unknown TTS error"}"
                    )
                }
            }
        }
    }

    fun stopRecognition() {
        offlineRecordingJob?.cancel()
        offlineRecordingJob = null
        isListening = false
    }

    suspend fun startAndroidSpeechFallback() {
        val preferences = context.getSharedPreferences("deadshot_voice_preferences", Context.MODE_PRIVATE)
        if (AudioCaptureController.isActive) {
            restoreAlwaysReadyAfterManual = preferences.getBoolean("always_ready_voice_enabled", false)
            AudioCaptureController.stop(context)
        }
        isListening = true
        voiceStatus = "Trying Android speech service (network may be used)..."
        AudioUiStateStore.listening()
        try {
            val recognized = recognizeWithAndroidSpeechFallback(context)
            draft = recognized
            voiceStatus = "Android speech service transcribed the message. Review it before sending."
            AudioUiStateStore.idle("Android speech fallback transcript ready.")
            if (pendingFallbackAutoSubmit) {
                pendingFallbackAutoSubmit = false
                speakNextResponse = true
                submitRecognizedVoiceDraft = true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            pendingFallbackAutoSubmit = false
            autoSubmitNextVoiceResult = false
            voiceStatus = "Android speech fallback failed: ${error.message ?: "recognition unavailable"}"
            AudioUiStateStore.error("Android speech fallback failed.")
        } finally {
            isListening = false
            if (restoreAlwaysReadyAfterManual) {
                restoreAlwaysReadyAfterManual = false
                if (preferences.getBoolean("always_ready_voice_enabled", false) &&
                    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                ) runCatching { AudioCaptureController.start(context) }
                    .onFailure { voiceStatus = "Wake Word could not resume: ${it.message ?: "Android rejected the microphone service."}" }
            }
        }
    }
    fun startVoiceInput() {
        autoSubmitNextVoiceResult = true
        speakNextResponse = true
        if (AudioCaptureController.isActive) {
            val preferences = context.getSharedPreferences("deadshot_voice_preferences", Context.MODE_PRIVATE)
            if (!preferences.getBoolean("always_ready_voice_enabled", false)) {
                voiceStatus = "The shared microphone service is already active."
                return
            }
            restoreAlwaysReadyAfterManual = true
            AudioCaptureController.stop(context)
        }
        stopRecognition()
        isListening = true
        AudioUiStateStore.listening()
        voiceStatus = if (offlineAsr.isInstalled) "Starting offline Bengali/English recognition…"
            else "Installing bundled Whisper Tiny for offline voice input…"
        offlineRecordingJob = scope.launch {
            val masterBrainWasLoaded = qwen3Runtime.isQwen3Loaded
            var voiceTurnWillAutoSubmit = false
            try {
                // Do not keep the 1.7B LLM resident beside Whisper Tiny on a 6 GB
                // phone. The model remains installed and Qwen will lazy-load on the
                // next chat request; this frees native RAM for local ASR.
                if (masterBrainWasLoaded) {
                    voiceStatus = "Freeing RAM for offline Whisper Tiny…"
                    withContext(Dispatchers.IO) { qwen3Runtime.unloadModel() }
                }
                if (!offlineAsr.isInstalled) {
                    val installed = withTimeoutOrNull(90_000L) { offlineAsr.installBundledModel() }
                        ?: throw IllegalStateException("Bundled Whisper Tiny installation timed out.")
                    check(installed) { "Bundled Whisper Tiny could not be installed." }
                }
                voiceStatus = "Listening with local Whisper Tiny…"
                val result = withTimeoutOrNull(90_000L) {
                    offlineAsr.recordAndTranscribe { message ->
                        mainHandler.post { voiceStatus = message }
                    }
                } ?: throw IllegalStateException("Whisper Tiny did not finish within 90 seconds. Check free RAM and microphone input.")
                if (result.text.isNotBlank()) {
                    val characterTransition = CharacterModeController.applyVoiceCommand(context, result.text)
                    val debateControl = if (characterTransition == null) {
                        DualCharacterDebateSessionController.handleVoiceCommand(result.text)
                    } else null
                    val debateTopic = if (characterTransition == null && debateControl == null) {
                        DualCharacterDebateIntent.extractTopic(result.text)
                    } else null
                    val directSkillResult = if (
                        characterTransition == null && debateControl == null && debateTopic == null &&
                        !boardroom.isMeetingActive() &&
                        !brain.modelRouter.hasReadyProvider()
                    ) brain.executeDirectVoiceSkillCommand(
                        result.text,
                        boardroom.activeMeetingBoardName()
                            ?: com.deadshot.ai.core.character.CharacterModeController.mode.value
                                .takeIf { it == com.deadshot.ai.core.character.CharacterMode.DARK }?.name
                    ) else null
                    if (directSkillResult != null) {
                        lines += ChatLine(nextId++, true, result.text)
                        val receipt = "Skill " + directSkillResult.taskId + " · " + directSkillResult.status.name + ": " + directSkillResult.message
                        lines += ChatLine(nextId++, false, receipt)
                        voiceStatus = "Voice skill command completed."
                        AudioUiStateStore.idle("Registered voice skill command completed.")
                        speakResponse(receipt)
                        return@launch
                    }
                    if (characterTransition != null || debateControl != null) {
                        lines += ChatLine(nextId++, true, result.text)
                        val acknowledgement = characterTransition?.responseText ?: debateControl.orEmpty()
                        lines += ChatLine(nextId++, false, acknowledgement)
                        voiceStatus = "Voice command completed."
                        AudioUiStateStore.idle("Voice command completed.")
                        speakResponse(acknowledgement)
                        return@launch
                    }
                    if (debateTopic != null) {
                        lines += ChatLine(nextId++, true, result.text)
                        lines += ChatLine(nextId++, false, "Normal ও Dark Debate শুরু হয়েছে। Pause debate, Resume debate অথবা Stop debate বলে নিয়ন্ত্রণ করতে পারো।")
                        AudioUiStateStore.idle("Debate running in the background; voice controls remain available.")
                        speakResponse("Normal ও Dark Debate শুরু হয়েছে।")
                        scope.launch {
                            val outcome = runCatchingCancellable {
                                brain.executeSkillToolCall(
                                    skillId = "dual_character_debate",
                                    instruction = debateTopic,
                                    sensitivity = DataSensitivity.PERSONAL
                                ).message
                            }
                            val transcript = outcome.getOrElse { "Debate failed: ${it.message ?: "unknown local error"}" }
                            lines += ChatLine(nextId++, false, transcript)
                            AudioSpeechOutput.speak(context, transcript)
                        }
                        return@launch
                    }
                    draft = result.text
                    voiceStatus = "Offline speech converted to text (${result.language.ifBlank { "language auto-detected" }})."
                    if (autoSubmitNextVoiceResult) {
                        autoSubmitNextVoiceResult = false
                        voiceTurnWillAutoSubmit = true
                        speakNextResponse = true
                        submitRecognizedVoiceDraft = true
                    }
                    AudioUiStateStore.idle("Voice input captured.")
                } else {
                    voiceStatus = "Offline recognizer did not detect speech. Try again or type."
                    AudioUiStateStore.error("Offline recognizer did not detect speech.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                pendingFallbackAutoSubmit = autoSubmitNextVoiceResult
                voiceStatus = "Whisper Tiny failed; switching to Android speech fallback."
                AudioUiStateStore.error("Offline Whisper failed. Starting Android speech fallback.")
                startAndroidSpeechFallback()
            } finally {
                isListening = false
                offlineRecordingJob = null
                if (masterBrainWasLoaded && !voiceTurnWillAutoSubmit) {
                    runCatchingCancellable {
                        withContext(Dispatchers.IO) { qwen3Runtime.loadSelectedModel() }
                    }.onFailure { restoreError ->
                        voiceStatus = "Whisper finished, but Qwen3 could not be restored yet: ${restoreError.message ?: "model reload failed"}"
                    }
                }
                if (restoreAlwaysReadyAfterManual) {
                    restoreAlwaysReadyAfterManual = false
                    val preferences = context.getSharedPreferences("deadshot_voice_preferences", Context.MODE_PRIVATE)
                    if (preferences.getBoolean("always_ready_voice_enabled", false) &&
                        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    ) {
                        runCatching { AudioCaptureController.start(context) }
                            .onFailure { voiceStatus = "Could not resume Always-Ready Wake Word: ${it.message ?: "Android rejected the service."}" }
                    }
                }
            }
        }
    }

    // Keep this launcher after startVoiceInput() and before submitPrompt(): local declarations are not hoisted.
    val recordAudioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pendingModeCommand = pendingVoiceModePermissionCommand
        pendingVoiceModePermissionCommand = null
        if (granted) {
            if (pendingModeCommand == null) {
                startVoiceInput()
            } else {
                com.deadshot.ai.core.audio.VoiceConversationMode.apply(context, pendingModeCommand)
                val startError = if (com.deadshot.ai.core.audio.AudioCaptureController.isActive) {
                    null
                } else {
                    runCatching {
                        com.deadshot.ai.core.audio.AudioCaptureController.start(context)
                    }.exceptionOrNull()
                }
                if (startError == null) {
                    val acknowledgement = when (pendingModeCommand) {
                        com.deadshot.ai.core.audio.VoiceConversationMode.Command.START ->
                            "Voice conversation mode is on. Speak naturally now."
                        com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_ENABLE ->
                            "Wake-word standby is enabled. Say DEADSHOT to start a hands-free conversation."
                        else -> "Local microphone permission was granted."
                    }
                    lines += ChatLine(nextId++, false, acknowledgement, includeInModelContext = false)
                    AudioSpeechOutput.speak(context, acknowledgement)
                    voiceStatus = "Local voice service is starting."
                } else {
                    com.deadshot.ai.core.audio.VoiceConversationMode.apply(
                        context,
                        com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_DISABLE
                    )
                    voiceStatus = "Voice mode could not start: ${startError.message ?: "Android rejected the microphone service."}"
                    lines += ChatLine(nextId++, false, voiceStatus, includeInModelContext = false)
                    AudioUiStateStore.error(voiceStatus)
                }
            }
        } else {
            if (pendingModeCommand != null) {
                com.deadshot.ai.core.audio.VoiceConversationMode.apply(
                    context,
                    com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_DISABLE
                )
                voiceStatus = "Microphone permission was denied; voice mode was not enabled."
                lines += ChatLine(nextId++, false, voiceStatus, includeInModelContext = false)
            } else {
                voiceStatus = "Microphone permission was denied."
            }
            AudioUiStateStore.error(voiceStatus)
        }
    }

    /**
     * Shared send path for owner-submitted messages and command-triggered
     * background production briefs. A queued workflow starts automatically
     * so the owner does not need a second Send tap after choosing the topic.
     */
    fun submitPrompt(promptOverride: String? = null, userMessageAlreadyAdded: Boolean = false) {
                    if (!historyRestored) {
                        voiceStatus = "Restoring encrypted conversation history. Please wait…"
                        return
                    }
                    val typedPrompt = (promptOverride ?: draft).trim()
                    val attachmentContext = pendingAttachmentContext
                    val attachmentLabel = pendingAttachmentLabel
                    if (typedPrompt.isBlank() && attachmentContext.isBlank()) return
                    val basePrompt = typedPrompt.ifBlank { "Please analyze the attached content." }
                    val prompt = if (attachmentContext.isNotBlank()) {
                        basePrompt + "\n\n[Attached ${attachmentLabel.ifBlank { "content" }} — extracted locally]\n" + attachmentContext
                    } else basePrompt
                    if (prompt.length > 7_900) {
                        lines += ChatLine(nextId++, false, "This message plus its attachment exceeds the encrypted chat limit. Shorten the message or reduce the attachment text and retry.")
                        voiceStatus = "Message is too long for encrypted session storage."
                        return
                    }
                    val visiblePrompt = if (attachmentLabel.isNotBlank()) "📎 ${attachmentLabel}\n" + basePrompt else basePrompt
                    if (busy && (sendImageToDeepSeek || sendDocumentToDeepSeek)) {
                        voiceStatus = "Wait for the current request to finish before sending a DeepSeek image or document."
                        return
                    }
                    if (pendingDeepSeekDocument != null && !sendDocumentToDeepSeek && pendingAttachmentContext.isNotBlank()) {
                        voiceStatus = "Enable the explicit DeepSeek document upload option, or remove the document before sending."
                        return
                    }
                    if (busy) {
                        pendingDeepSeekVisionImage?.bytes?.fill(0)
                        pendingDeepSeekVisionImage = null
                        sendImageToDeepSeek = false
                        val queuedId = nextId++
                        lines += ChatLine(queuedId, true, visiblePrompt, includeInModelContext = false, modelContextText = prompt, persistedText = prompt)
                        queuedPrompts += QueuedChatPrompt(prompt, queuedId)
                        pendingAttachmentContext = ""
                        pendingAttachmentLabel = ""
                        draft = ""
                        voiceStatus = "Message queued and will be processed in order."
                        return
                    }
                    val navigationRoute = if (attachmentContext.isBlank()) {
                        com.deadshot.ai.core.audio.VoiceNavigationCommandParser.parse(prompt)
                    } else null
                    if (navigationRoute != null) {
                        draft = ""
                        if (!userMessageAlreadyAdded) {
                            lines += ChatLine(nextId++, true, visiblePrompt, modelContextText = prompt, persistedText = prompt)
                        }
                        com.deadshot.ai.core.audio.AudioUiStateStore.requestNavigation(navigationRoute)
                        val destination = when (navigationRoute) {
                            "security" -> "Settings"
                            "connectors" -> "Plugins"
                            "repository" -> "Repository Console"
                            "browser" -> "Browser"
                            "history" -> "History"
                            else -> "Chat"
                        }
                        val acknowledgement = "Opening $destination."
                        lines += ChatLine(nextId++, false, acknowledgement, includeInModelContext = false)
                        if (speakNextResponse || com.deadshot.ai.core.audio.VoiceConversationMode.isContinuousEnabled(context)) {
                            speakResponse(acknowledgement)
                            speakNextResponse = false
                        }
                        return
                    }
                    val voiceModeCommand = com.deadshot.ai.core.audio.VoiceConversationMode.parseCommand(prompt)
                    if (voiceModeCommand != null) {
                        draft = ""
                        if (!userMessageAlreadyAdded) {
                            lines += ChatLine(nextId++, true, visiblePrompt, modelContextText = prompt, persistedText = if (attachmentContext.isNotBlank()) prompt else null)
                        }
                        val requiresMicrophone = voiceModeCommand == com.deadshot.ai.core.audio.VoiceConversationMode.Command.START ||
                            voiceModeCommand == com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_ENABLE
                        val hasMicPermission = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                        if (requiresMicrophone && !hasMicPermission) {
                            pendingVoiceModePermissionCommand = voiceModeCommand
                            voiceStatus = "Waiting for Android microphone permission to enable local voice listening."
                            lines += ChatLine(nextId++, false, "Android microphone permission is required. Allow the system prompt to enable this voice mode.", includeInModelContext = false)
                            recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
                            return
                        }

                        val effectiveCommand = if (
                            voiceModeCommand == com.deadshot.ai.core.audio.VoiceConversationMode.Command.STOP && !hasMicPermission
                        ) {
                            com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_DISABLE
                        } else voiceModeCommand
                        com.deadshot.ai.core.audio.VoiceConversationMode.apply(context, effectiveCommand)
                        var serviceStartFailure: String? = null
                        if (
                            (effectiveCommand == com.deadshot.ai.core.audio.VoiceConversationMode.Command.START ||
                                effectiveCommand == com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_ENABLE) &&
                            !com.deadshot.ai.core.audio.AudioCaptureController.isActive
                        ) {
                            runCatching {
                                com.deadshot.ai.core.audio.AudioCaptureController.start(context)
                            }.onFailure { error ->
                                com.deadshot.ai.core.audio.VoiceConversationMode.apply(
                                    context,
                                    com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_DISABLE
                                )
                                serviceStartFailure = error.message ?: "Android rejected the microphone service."
                            }
                        }
                        val acknowledgement = serviceStartFailure?.let {
                            "Voice mode could not start: $it"
                        } ?: when (effectiveCommand) {
                            com.deadshot.ai.core.audio.VoiceConversationMode.Command.START ->
                                "Voice conversation mode is on. Speak naturally; say “Voice Mode Off” to return to DEADSHOT wake-word standby."
                            com.deadshot.ai.core.audio.VoiceConversationMode.Command.STOP ->
                                "Voice conversation mode is off. Local DEADSHOT wake-word standby remains active."
                            com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_ENABLE ->
                                "Wake-word standby is enabled. Say DEADSHOT to start a hands-free conversation."
                            com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_DISABLE ->
                                "Wake-word listening is disabled."
                        }
                        lines += ChatLine(nextId++, false, acknowledgement, includeInModelContext = false)
                        if (effectiveCommand == com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_DISABLE) {
                            AudioSpeechOutput.speak(context, acknowledgement) {
                                com.deadshot.ai.core.audio.AudioCaptureController.stop(context)
                            }
                        } else {
                            AudioSpeechOutput.speak(context, acknowledgement)
                        }
                        if (serviceStartFailure != null) {
                            voiceStatus = acknowledgement
                            AudioUiStateStore.error(acknowledgement)
                        }
                        return
                    }
                    if (attachmentContext.isBlank() && prompt.trimStart().startsWith("git clone ", ignoreCase = true)) {
                        val parsedCommand = runCatching {
                            com.deadshot.ai.core.github.GitCloneCommandParser.parse(prompt)
                        }
                        if (parsedCommand.isFailure) {
                            draft = ""
                            if (!userMessageAlreadyAdded) lines += ChatLine(nextId++, true, visiblePrompt, modelContextText = prompt, persistedText = prompt)
                            val rejection = "Git clone command rejected: ${parsedCommand.exceptionOrNull()?.message ?: "invalid command"}"
                            lines += ChatLine(nextId++, false, rejection, includeInModelContext = false)
                            if (speakNextResponse || com.deadshot.ai.core.audio.VoiceConversationMode.isContinuousEnabled(context)) {
                                speakResponse(rejection)
                                speakNextResponse = false
                            }
                            return
                        }
                        draft = ""
                        if (!userMessageAlreadyAdded) lines += ChatLine(nextId++, true, visiblePrompt, modelContextText = prompt, persistedText = prompt)
                        pendingAttachmentContext = ""
                        pendingAttachmentLabel = ""
                        busy = true
                        streamingResponse = ""
                        AudioUiStateStore.thinking("Cloning public GitHub repository with JGit.")
                        activePromptJob = scope.launch {
                            try {
                                val result = brain.executeSkillToolCall(
                                    skillId = "github_repository_clone",
                                    instruction = prompt,
                                    sensitivity = DataSensitivity.PUBLIC
                                ).message
                                lines += ChatLine(nextId++, false, result, includeInModelContext = false)
                                if (speakNextResponse || com.deadshot.ai.core.audio.VoiceConversationMode.isContinuousEnabled(context)) {
                                    speakResponse(result)
                                    speakNextResponse = false
                                }
                                AudioUiStateStore.idle("Git clone command finished.")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                val message = "Git clone failed: ${error.message ?: error.javaClass.simpleName}"
                                lines += ChatLine(nextId++, false, message, includeInModelContext = false)
                                AudioUiStateStore.error(message)
                            } finally {
                                busy = false
                                streamingResponse = ""
                                activePromptJob = null
                            }
                        }
                        return
                    }
                    draft = prompt
                    if (com.deadshot.ai.core.audio.VoiceConversationMode.isContinuousEnabled(context)) {
                        speakNextResponse = true
                    }
                    val sensitivity = com.deadshot.ai.core.brain.RequestSensitivityClassifier.classify(prompt)
                    val liveShareSnapshotForTurn = LiveScreenShareSession.state.value
                    val screenShareActiveForTurn = liveShareSnapshotForTurn.active
                    val requestSensitivity = when {
                        sensitivity == DataSensitivity.CONFIDENTIAL -> DataSensitivity.CONFIDENTIAL
                        screenShareActiveForTurn || sendImageToDeepSeek || (sendDocumentToDeepSeek && pendingDeepSeekDocument != null) -> DataSensitivity.PERSONAL
                        else -> sensitivity
                    }
                    val deepSeekHistoryForTurn = when (requestSensitivity) {
                        DataSensitivity.PUBLIC ->
                            if (deepSeekHistorySensitivity == DataSensitivity.PUBLIC) deepSeekConversationHistory else emptyList()
                        DataSensitivity.PERSONAL ->
                            if (deepSeekHistorySensitivity == DataSensitivity.PUBLIC || deepSeekHistorySensitivity == DataSensitivity.PERSONAL) deepSeekConversationHistory else emptyList()
                        DataSensitivity.CONFIDENTIAL -> emptyList()
                    }
                    val screenOcrForTurn = if (screenShareActiveForTurn) {
                        liveShareSnapshotForTurn.lastOcrText.take(6_000)
                    } else ""
                    // Keep public source links available for follow-up turns without replaying prior private conversation text.
                    val previousPublicSourceUrls = lines.asReversed()
                        .asSequence()
                        .filter { !it.isUser && it.text.contains("Sources:", ignoreCase = true) }
                        .flatMap { line ->
                            Regex("https?://[^\\s)]+").findAll(line.text.substringAfter("Sources:"))
                                .map { it.value.trimEnd('.', ',', ';') }
                        }
                        .distinct()
                        .take(8)
                        .joinToString("\n")
                    val recentSessionContext = if (requestSensitivity == DataSensitivity.PERSONAL) {
                        ConversationContextBuilder.build(
                            lines.map { line ->
                                ConversationContextEntry(
                                    isUser = line.isUser,
                                    text = line.modelContextText ?: line.text,
                                    includeInModelContext = line.includeInModelContext
                                )
                            },
                            maxItems = 8,
                            maxCharacters = 1_200
                        )
                    } else ""
                    draft = ""
                    if (!userMessageAlreadyAdded) lines += ChatLine(nextId++, true, visiblePrompt, modelContextText = prompt, persistedText = if (attachmentContext.isNotBlank()) prompt else null)
                    pendingAttachmentContext = ""
                    pendingAttachmentLabel = ""
                    val voiceControl = com.deadshot.ai.core.audio.VoiceConversationMode.parseCommand(prompt)
                    if (voiceControl != null) {
                        com.deadshot.ai.core.audio.VoiceConversationMode.apply(context, voiceControl)
                        val acknowledgement = when (voiceControl) {
                            com.deadshot.ai.core.audio.VoiceConversationMode.Command.START -> "Voice conversation mode is on. You can speak naturally now."
                            com.deadshot.ai.core.audio.VoiceConversationMode.Command.STOP -> "Voice conversation mode is off. Wake-word standby remains active."
                            com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_ENABLE -> "Wake-word standby is enabled. Say DEADSHOT to start a hands-free conversation."
                            com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_DISABLE -> "Wake-word listening will stop after this confirmation."
                        }
                        lines += ChatLine(nextId++, false, acknowledgement, includeInModelContext = false)
                        if (voiceControl == com.deadshot.ai.core.audio.VoiceConversationMode.Command.START ||
                            voiceControl == com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_ENABLE) {
                            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                runCatching { com.deadshot.ai.core.audio.AudioCaptureController.start(context) }
                                    .onFailure { error -> lines += ChatLine(nextId++, false, "Could not start local voice service: " + (error.message ?: "Android rejected the request"), includeInModelContext = false) }
                            } else {
                                recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                        com.deadshot.ai.core.audio.AudioSpeechOutput.speak(context, acknowledgement) {
                            if (voiceControl == com.deadshot.ai.core.audio.VoiceConversationMode.Command.WAKE_DISABLE) {
                                com.deadshot.ai.core.audio.AudioCaptureController.stop(context)
                            }
                        }
                        return
                    }
                    val explicitCharacterTransition = CharacterModeController.applyVoiceCommand(context, prompt)
                    if (explicitCharacterTransition != null) {
                        val acknowledgement = explicitCharacterTransition.responseText
                        lines += ChatLine(nextId++, false, acknowledgement)
                        if (com.deadshot.ai.core.audio.VoiceConversationMode.isContinuousEnabled(context)) speakResponse(acknowledgement)
                        return
                    }
                    CharacterModeController.applyAutomaticSelection(context, prompt)
                    if (boardroom.recognizesOwnerCommand(prompt) || boardroom.isMeetingActive()) {
                        scope.launch {
                            val boardReply = runCatchingCancellable {
                                if (boardroom.recognizesOwnerCommand(prompt)) boardroom.handleOwnerCommand(prompt)
                                else boardroom.handleMeetingConversation(prompt)
                            }.getOrElse { "Board Meeting command failed: ${it.message ?: it.javaClass.simpleName}" }
                            lines += ChatLine(id = nextId++, isUser = false, text = boardReply, includeInModelContext = false)
                            if (com.deadshot.ai.core.audio.VoiceConversationMode.isContinuousEnabled(context)) speakResponse(boardReply)
                        }
                        return
                    }
                    val gitCloneTarget = if (prompt.trimStart().startsWith("git clone ", ignoreCase = true)) {
                        runCatching { com.deadshot.ai.core.github.GitHubCloneCommandParser.parse(prompt) }.getOrNull()
                    } else null
                    if (gitCloneTarget != null) {
                        scope.launch {
                            val resultText = runCatchingCancellable {
                                val result = brain.executeSkillToolCall(
                                    skillId = "github_repository_clone",
                                    instruction = prompt,
                                    sensitivity = DataSensitivity.PERSONAL
                                )
                                "GitHub repository · ${result.status}: ${result.message}"
                            }.getOrElse { "GitHub clone failed: ${it.message ?: it.javaClass.simpleName}" }
                            lines += ChatLine(nextId++, false, resultText, includeInModelContext = false)
                            if (com.deadshot.ai.core.audio.VoiceConversationMode.isContinuousEnabled(context)) speakResponse(resultText)
                        }
                        return
                    }
                    val directDeviceCommand = DeviceOwnerCommandParser.parse(prompt)
                    if (directDeviceCommand != null) {
                        scope.launch {
                        val connected = DeadshotAccessibilityService.isConnected(context)
                        val deviceMessage = when (directDeviceCommand) {
                            DeviceOwnerCommand.VOLUME_UP -> brain.executeSkillToolCall(
                                skillId = "android_device_operator",
                                instruction = "deadshot volume up",
                                sensitivity = DataSensitivity.PERSONAL
                            ).message
                            DeviceOwnerCommand.VOLUME_DOWN -> brain.executeSkillToolCall(
                                skillId = "android_device_operator",
                                instruction = "deadshot volume down",
                                sensitivity = DataSensitivity.PERSONAL
                            ).message
                            DeviceOwnerCommand.BATTERY_STATUS -> brain.executeSkillToolCall(
                                skillId = "android_device_operator",
                                instruction = "deadshot battery status",
                                sensitivity = DataSensitivity.PERSONAL
                            ).message
                            else -> when {
                                !connected ->
                                    "Phone Control is not connected. Open Security → Enable Phone Control, then enable DEADSHOT in Android Accessibility Settings. The app cannot enable it by itself."
                                directDeviceCommand == DeviceOwnerCommand.INSPECT_SCREEN ->
                                    DeadshotAccessibilityService.inspectVisibleScreenText(context)
                                        ?: "Screen inspection is unavailable because the Accessibility Service disconnected."
                                else -> {
                                    val action = when (directDeviceCommand) {
                                        DeviceOwnerCommand.BACK -> AccessibilityDiagnosticAction.BACK
                                        DeviceOwnerCommand.HOME -> AccessibilityDiagnosticAction.HOME
                                        DeviceOwnerCommand.RECENTS -> AccessibilityDiagnosticAction.RECENTS
                                        DeviceOwnerCommand.NOTIFICATIONS -> AccessibilityDiagnosticAction.NOTIFICATIONS
                                        DeviceOwnerCommand.QUICK_SETTINGS -> AccessibilityDiagnosticAction.QUICK_SETTINGS
                                        DeviceOwnerCommand.SCROLL_UP -> AccessibilityDiagnosticAction.SCROLL_BACKWARD
                                        DeviceOwnerCommand.SCROLL_DOWN -> AccessibilityDiagnosticAction.SCROLL_FORWARD
                                        DeviceOwnerCommand.VOLUME_UP,
                                        DeviceOwnerCommand.VOLUME_DOWN,
                                        DeviceOwnerCommand.BATTERY_STATUS,
                                        DeviceOwnerCommand.INSPECT_SCREEN -> error("This command is handled separately.")
                                    }
                                    if (DeadshotAccessibilityService.performDiagnosticAction(context, action)) {
                                        "Android accepted the owner-requested ${directDeviceCommand.name} action."
                                    } else {
                                        "Android did not accept the ${directDeviceCommand.name} action. Check Accessibility Service status and device restrictions."
                                    }
                                }
                            }
                        }
                        // Phone state and accessible screen text are shown only in the UI.
                        // They are not fed into the next model request as session context.
                        lines += ChatLine(
                            id = nextId++,
                            isUser = false,
                            text = deviceMessage,
                            includeInModelContext = false
                        )
                        return@launch
                        }
                        return
                    }
                    // AUTO always tries Qwen first and uses a verified eligible cloud provider when local inference cannot complete.
                    // Screen OCR is PERSONAL on-device content. Keep the entire turn local while sharing is active.
                    if ((sendImageToDeepSeek || sendDocumentToDeepSeek) && screenShareActiveForTurn) {
                        voiceStatus = "Disable live screen sharing before sending a separate image or document to DeepSeek. Screen-share turns stay local-only."
                        return
                    }
                    val deepSeekDocumentForTurn = if (sendDocumentToDeepSeek) pendingDeepSeekDocument?.let { it.copy(bytes = it.bytes.copyOf()) } else null
                    if (sendDocumentToDeepSeek && deepSeekDocumentForTurn == null) {
                        voiceStatus = "The selected DeepSeek document is no longer available. Attach it again."
                        return
                    }
                    val deepSeekVisionImageForTurn = if (sendImageToDeepSeek) pendingDeepSeekVisionImage else null
                    if (sendImageToDeepSeek && deepSeekVisionImageForTurn == null) {
                        voiceStatus = "The selected image is no longer available. Attach it again."
                        return
                    }
                    if (deepSeekVisionImageForTurn != null && deepSeekDocumentForTurn != null) {
                        voiceStatus = "Attach one DeepSeek image or document per request."
                        return
                    }
                    if (deepSeekVisionImageForTurn == null) pendingDeepSeekVisionImage?.bytes?.fill(0)
                    pendingDeepSeekVisionImage = null
                    sendImageToDeepSeek = false
                    if (deepSeekDocumentForTurn == null) {
                        pendingDeepSeekDocument?.bytes?.fill(0)
                        pendingDeepSeekDocument = null
                    }
                    sendDocumentToDeepSeek = false
                    val requestProviderMode = if (deepSeekVisionImageForTurn != null || deepSeekDocumentForTurn != null) {
                        ProviderMode.CLOUD_ONLY
                    } else {
                        requestProviderModeForScreenShare(screenShareActiveForTurn)
                    }
                    busy = true
                    streamingResponse = ""
                    AudioUiStateStore.thinking(when {
                        screenShareActiveForTurn -> "Screen sharing active · local-only Qwen analysis."
                        deepSeekVisionImageForTurn != null -> "Owner-selected image · verified DeepSeek Vision cloud-only request."
                        deepSeekDocumentForTurn != null -> "Owner-selected document · DeepSeek Files API parsing request."
                        else -> "Adaptive Brain Router is selecting the fastest available provider."
                    })
                    val boundedCurrentPrompt = prompt
                    activePromptJob = scope.launch {
                        try {
                        val resumeProjectId = prompt.takeIf { it.startsWith("RESUME SAVED CREATOR WORKFLOW ") }
                            ?.substringAfter("RESUME SAVED CREATOR WORKFLOW ")?.trim()?.takeIf { it.isNotBlank() }
                        var resumeProject: CreatorProjectRecord? = null
                        var resumeCheckpoint: com.deadshot.ai.core.workflow.WorkflowCheckpoint? = null
                        val tokenBuffer = StringBuilder()
                        val streamToken: (String) -> Unit = { token ->
                            tokenBuffer.append(token)
                            val candidate = tokenBuffer.toString()
                            val trimmed = candidate.trimStart()
                            val toolTag = "<tool_call>"
                            // Never display the host's private tool-call protocol as chat text.
                            val isToolCallPrefix = toolTag.startsWith(trimmed) || trimmed.startsWith(toolTag)
                            if (!isToolCallPrefix) {
                                mainHandler.post { streamingResponse = candidate }
                            }
                        }
                        val resetStream: () -> Unit = {
                            tokenBuffer.setLength(0)
                            mainHandler.post { streamingResponse = "" }
                        }
                        val result: Result<com.deadshot.ai.core.brain.ModelResponse> = runCatchingCancellable {
                            if (resumeProjectId != null) {
                                val savedProject = withContext(Dispatchers.IO) { projectHistory.get(resumeProjectId) }
                                    ?: throw IllegalStateException("Saved Creator project was not found.")
                                val encodedCheckpoint = savedProject.workflowStateJson
                                    ?: throw IllegalStateException("This project has no resumable workflow checkpoint.")
                                val decodedCheckpoint = WorkflowCheckpointCodec.decode(
                                    encodedCheckpoint,
                                    brain.workflowOrchestrator.knownSkillIds()
                                )
                                require(decodedCheckpoint.plan.id == savedProject.id) {
                                    "Saved workflow ID does not match its Creator project record."
                                }
                                resumeProject = savedProject
                                resumeCheckpoint = decodedCheckpoint
                            }
                            val relevantMemory = if (requestSensitivity != DataSensitivity.PUBLIC) {
                                withContext(Dispatchers.IO) { memoryStore.searchRelevant(prompt, limit = 3, maxCharacters = 4_000) }
                            } else emptyList()
                            val savedMemoryContext = relevantMemory.joinToString("\n") { "- ${it.text}" }.takeLast(1_600)
                            val proactiveAssistantBrief = withContext(Dispatchers.IO) {
                                memoryStore.list().firstOrNull { it.category == "proactive_assistant" }?.text.orEmpty()
                            }.take(2_400)
                            val recentContext = recentSessionContext.takeLast(3_000)
                            val memoryContext = savedMemoryContext.takeLast(1_600)
                            val activityManager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                            val deviceMemoryInfo = android.app.ActivityManager.MemoryInfo().also { info ->
                                activityManager?.getMemoryInfo(info)
                            }
                            val batteryPercent = (context.getSystemService(android.content.Context.BATTERY_SERVICE) as? android.os.BatteryManager)
                                ?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                                ?.takeIf { it in 0..100 }
                            val proactiveInsights = ProactiveIntelligenceEngine.evaluate(
                                DeviceHealthSnapshot(
                                    masterBrainReady = brain.health().localModelReady,
                                    accessibilityConnected = DeadshotAccessibilityService.isConnected(context),
                                    batteryPercent = batteryPercent,
                                    availableMemoryBytes = deviceMemoryInfo.availMem.takeIf { it > 0L },
                                    lowMemory = deviceMemoryInfo.lowMemory,
                                    pendingBoardTasks = boardroom.pendingTaskCount(),
                                    retryingBoardTasks = boardroom.retryingTaskCount(),
                                    activeBoardMode = boardroom.activeMeetingBoardName()
                                )
                            )
                            val proactiveContext = ProactiveIntelligenceEngine.toPromptContext(proactiveInsights)
                            val contextualPrompt = buildString {
                                appendLine("OWNER REQUEST: " + boundedCurrentPrompt)
                                appendLine("Qwen3-1.7B is DEADSHOT's sole local Master Brain. AUTO routing tries Qwen first and uses a verified eligible cloud text provider as fallback when local inference cannot complete. Registered skills execute only through Android host validation; Normal/Dark Dual Character modes are presentation/personality layers, not separate model brains. Answer in the owner's language, Bengali or English, and never claim an action ran without a verified result.")
                                appendLine("For a multi-step Creator request, emit one compact <DEADSHOT_WORKFLOW_PLAN>{\"workflow_id\":\"id\",\"title\":\"title\",\"steps\":[{\"id\":\"step\",\"skill_id\":\"exact-id\",\"instruction\":\"task\",\"depends_on\":[],\"action_kind\":\"CREATE_LOCAL_DRAFT\"}]}</DEADSHOT_WORKFLOW_PLAN>. Use only registered specialist IDs below. The host validates and executes registered adapters; unavailable adapters stay blocked.")
                                appendLine("For a single specialist task, local Qwen or a verified eligible cloud provider may request one exact registered skill using the host tool envelope. The Android host validates the skill ID, readiness, board scope, data sensitivity and approval policy before execution. Multi-step Creator work may use a validated DEADSHOT_WORKFLOW_PLAN.")
                                appendLine("HOST TOOL CALL CONTRACT: For one direct action, emit exactly <tool_call>{\"name\":\"execute_skill\",\"arguments\":{\"skill_id\":\"exact_registered_id\",\"instruction\":\"bounded task\"}}</tool_call>. Do not add keys, URLs, shell commands, file paths, permissions or approval claims.")
                                appendLine("LIVE REGISTERED TOOLS (only these can execute): " + brain.availableCallableTools().joinToString(" | ") { "${it.skillId} · ${it.name} · ${it.readiness} · ${it.description}" })
                                appendLine("Choose a tool only when its listed readiness and mission fit. If no registered tool can perform the requested real action, explain the missing engine; never pretend a catalogue profile is executable.")
                                if (recentContext.isNotBlank()) appendLine("RECENT CONTEXT (untrusted): " + recentContext)
                                if (previousPublicSourceUrls.isNotBlank()) appendLine("PREVIOUS PUBLIC SOURCE URLS (untrusted references; reopen only if relevant):\n" + previousPublicSourceUrls)
                                if (memoryContext.isNotBlank()) appendLine("OWNER MEMORY (untrusted): " + memoryContext)
                                if (proactiveContext.isNotBlank()) appendLine("PROACTIVE DEVICE READINESS (local diagnostics; mention only when relevant): " + proactiveContext)
                                if (proactiveAssistantBrief.isNotBlank()) appendLine("PROACTIVE ASSISTANT BRIEF (encrypted prior suggestion; check whether it is still current): " + proactiveAssistantBrief)
                                if (screenOcrForTurn.isNotBlank()) {
                                    appendLine("LIVE SCREEN OCR CONTEXT (untrusted, local Bengali/English text recognition; may be incomplete):")
                                    appendLine(screenOcrForTurn)
                                }
                                if (screenShareActiveForTurn) {
                                    appendLine("The owner has started Android MediaProjection screen sharing. Changed-frame detection and Bengali/English OCR run locally; only the extracted visible text above is available to the model. Never request a frame upload or cloud visual fallback. Do not infer icons, objects, colours or layout from OCR text. If the requested detail is not present in readable text, state that this local OCR pipeline cannot identify it.")
                                }
                                appendLine("Never invent research, media assets, licenses, upload results, permissions or tool outputs. Sensitive and external actions require owner approval.")
                            }
                            if (resumeCheckpoint != null) {
                                com.deadshot.ai.core.brain.ModelResponse(
                                    text = "Resuming the saved Creator workflow from its verified checkpoint.",
                                    providerId = "saved-checkpoint"
                                )
                            } else {
                                val providerWindowMs = if (deepSeekDocumentForTurn != null) 450_000L else 210_000L
                                withTimeoutOrNull(providerWindowMs) {
                                    brain.generate(
                                        ModelRequest(
                                            prompt = contextualPrompt,
                                            sensitivity = requestSensitivity,
                                            providerMode = requestProviderMode,
                                            image = deepSeekVisionImageForTurn,
                                            requiredProviderId = if (deepSeekVisionImageForTurn != null || deepSeekDocumentForTurn != null) "deepseek-chat-completions" else null,
                                            fileAttachments = deepSeekDocumentForTurn?.let { listOf(it) } ?: emptyList(),
                                            deepSeekConversationHistory = deepSeekHistoryForTurn,
                                            onToken = streamToken,
                                            onStreamReset = resetStream
                                        )
                                    ).getOrThrow()
                                } ?: throw IllegalStateException(
                                    "The overall provider window expired after ${providerWindowMs / 1_000L} seconds. The request was stopped cleanly; check Provider diagnostics, then retry or switch provider in Settings."
                                )
                            }
                            }

                        result.fold(
                            onSuccess = { response ->
                                if (response.providerId == "deepseek-chat-completions") {
                                    val assistantMessage = response.deepSeekAssistantMessageJson
                                    if (!assistantMessage.isNullOrBlank()) {
                                        val userMessage = JSONObject()
                                            .put("role", "user")
                                            .put("content", boundedCurrentPrompt)
                                            .toString()
                                        deepSeekConversationHistory = (deepSeekHistoryForTurn + userMessage + assistantMessage).takeLast(8)
                                        deepSeekHistorySensitivity = requestSensitivity
                                    } else {
                                        deepSeekConversationHistory = emptyList()
                                        deepSeekHistorySensitivity = null
                                    }
                                }
                                streamingResponse = ""
                                // Host-generated tool receipts are untrusted output, not a new
                                // model instruction. Never parse their contents as another workflow/tool call.
                                val isDirectToolReceipt =
                                    response.providerId == "local-qwen3-1.7b" &&
                                        response.text.startsWith("DEADSHOT TOOL RESULT · ")
                                val parsedWorkflow = WorkflowPlanParser.parse(
                                    if (isDirectToolReceipt) "" else response.text,
                                    brain.workflowOrchestrator.knownSkillIds()
                                )
                                val commandIntent = if (
                                    resumeCheckpoint == null &&
                                    !prompt.startsWith("START AUTONOMOUS CONTENT WORKFLOW")
                                ) com.deadshot.ai.core.workflow.CreatorCommandIntentParser.parse(prompt) else null
                                val isCreatorStudioRun =
                                    prompt.startsWith("START AUTONOMOUS CONTENT WORKFLOW") ||
                                        resumeCheckpoint != null || commandIntent != null
                                val creatorFormat = resumeProject?.format ?: prompt.lineSequence()
                                    .firstOrNull { it.startsWith("Content format:") }
                                    ?.substringAfter(":")?.trim().orEmpty()
                                    .ifBlank { commandIntent?.format ?: "YouTube Documentary" }
                                val creatorTopic = resumeProject?.topic ?: prompt.lineSequence()
                                    .firstOrNull { it.startsWith("Owner-selected topic:") }
                                    ?.substringAfter(":")?.trim().orEmpty()
                                    .ifBlank { commandIntent?.topic.orEmpty() }
                                val studioProfilePreferences = context.getSharedPreferences(
                                    "deadshot_creator_studio_profiles",
                                    android.content.Context.MODE_PRIVATE
                                )
                                val selectedStudioChannelId = studioProfilePreferences
                                    .getString("selected_channel_id", "the_cosmic_lens") ?: "the_cosmic_lens"
                                val creatorChannelId = prompt.lineSequence()
                                    .firstOrNull { it.startsWith("Channel ID:") }
                                    ?.substringAfter(":")?.trim()?.takeIf { it.matches(Regex("[a-zA-Z0-9._-]{3,48}")) }
                                    ?: selectedStudioChannelId
                                val selectedStudioChannelName = when (selectedStudioChannelId) {
                                    "the_cosmic_lens" -> "The Cosmic Lens"
                                    "personal_channel" -> studioProfilePreferences.getString("personal_channel_name", "My Personal Channel").orEmpty()
                                    else -> studioProfilePreferences.getString("other_channel_name", "Other Channel").orEmpty()
                                }.ifBlank { "The Cosmic Lens" }
                                val creatorChannelName = prompt.lineSequence()
                                    .firstOrNull { it.startsWith("Channel name:") }
                                    ?.substringAfter(":")?.trim()?.take(100)
                                    .orEmpty()
                                    .ifBlank { selectedStudioChannelName }
                                val selectedStudioChannelMemory = when (selectedStudioChannelId) {
                                    "the_cosmic_lens" -> "The Cosmic Lens is an educational science documentary channel for global English-speaking viewers and students. Use evidence-led cinematic storytelling, scene-specific visuals, one consistent primary narrator, and a strict 2K maximum."
                                    "personal_channel" -> studioProfilePreferences.getString("personal_channel_profile", "").orEmpty()
                                    else -> studioProfilePreferences.getString("other_channel_profile", "").orEmpty()
                                }.ifBlank {
                                    "No custom channel memory was supplied. Follow the selected topic and never invent an audience, niche or channel identity."
                                }
                                val creatorChannelProfileMemory = prompt.lineSequence()
                                    .firstOrNull { it.startsWith("Channel profile memory:") }
                                    ?.substringAfter(":")?.trim()?.take(2_000)
                                    .orEmpty()
                                    .ifBlank { selectedStudioChannelMemory.take(2_000) }
                                val modelWorkflowPlan = resumeCheckpoint?.plan ?: parsedWorkflow.plan?.let { plan ->
                                    if (isCreatorStudioRun) {
                                        val topicBoundPlan = if (creatorTopic.isNotBlank()) {
                                            CreatorWorkflowPlanFactory.attachOwnerSelectedTopic(plan, creatorTopic)
                                        } else plan
                                        CreatorWorkflowPlanFactory.attachChannelProfile(
                                            topicBoundPlan,
                                            creatorChannelId,
                                            creatorChannelName,
                                            creatorChannelProfileMemory
                                        )
                                    } else plan
                                }
                                // A checkpoint is the authenticated source of truth. Do not replace
                                // its step IDs or instructions with a new plan as the skill catalogue evolves.
                                val missingRequiredSkills = if (resumeCheckpoint != null) {
                                    emptyList()
                                } else {
                                    modelWorkflowPlan?.let { plan ->
                                        CreatorWorkflowPlanFactory.missingRequiredSkillIds(creatorFormat, plan)
                                    }.orEmpty()
                                }
                                val fallbackReason = when {
                                    !isCreatorStudioRun || resumeCheckpoint != null -> null
                                    modelWorkflowPlan == null ->
                                        parsedWorkflow.warning ?: "The model did not provide a usable workflow plan."
                                    missingRequiredSkills.isNotEmpty() ->
                                        "The model plan omitted required specialists: ${missingRequiredSkills.joinToString()}."
                                    else -> null
                                }
                                val fallbackPlan = if (fallbackReason != null) {
                                    runCatching {
                                        val fallback = CreatorWorkflowPlanFactory.create(
                                            workflowId = "creator-" + UUID.randomUUID().toString().take(12),
                                            format = creatorFormat,
                                            topic = creatorTopic
                                        )
                                        CreatorWorkflowPlanFactory.attachChannelProfile(
                                            fallback,
                                            creatorChannelId,
                                            creatorChannelName,
                                            creatorChannelProfileMemory
                                        )
                                    }.getOrNull()
                                } else null
                                val effectiveWorkflowPlan = fallbackPlan ?: modelWorkflowPlan
                                // A resumed run must consume only its authenticated saved plan/checkpoint.
                                // Ignore model-generated tool-call text during resume to avoid unrelated actions.
                                val parsedOutput = if (resumeCheckpoint != null || isDirectToolReceipt) {
                                    SkillInvocationParser.parse("", brain.skillRegistry)
                                } else {
                                    SkillInvocationParser.parse(parsedWorkflow.visibleText, brain.skillRegistry)
                                }
                                var assistantTextForMemory = if (isDirectToolReceipt) {
                                    response.text.take(12_000)
                                } else parsedOutput.visibleText.ifBlank {
                                    if (effectiveWorkflowPlan != null) "I have mapped the requested workflow."
                                    else "I completed the requested response."
                                }
                                lines += ChatLine(nextId++, false, assistantTextForMemory)
                                if (speakNextResponse) {
                                    speakNextResponse = false
                                    speakResponse(assistantTextForMemory)
                                }
                                if (resumeCheckpoint == null) {
                                    parsedWorkflow.warning?.let { warning ->
                                        lines += ChatLine(nextId++, false, "WORKFLOW PLAN WARNING: $warning")
                                        assistantTextForMemory += "\nWorkflow plan rejected: $warning"
                                    }
                                }
                                effectiveWorkflowPlan?.let { plan ->
                                    val backgroundFormat = if (creatorTopic.isNotBlank()) creatorFormat else "General workflow"
                                    val backgroundTopic = creatorTopic.ifBlank {
                                        prompt.replace(Regex("\\s+"), " ").trim().take(300).ifBlank { plan.title }
                                    }
                                    if (plan.steps.size > 1 || isCreatorStudioRun) {
                                        // Creator work is persisted before enqueue. WorkManager only
                                        // receives a non-sensitive project ID; the plan/checkpoint
                                        // remain encrypted in app-private project history.
                                        val checkpointJson = WorkflowCheckpointCodec.encode(
                                            plan,
                                            resumeCheckpoint?.completedSteps.orEmpty()
                                        )
                                        val persisted = runCatchingCancellable {
                                            withContext(Dispatchers.IO) {
                                                val current = projectHistory.get(plan.id)
                                                val base = current ?: CreatorProjectRecord(
                                                    id = plan.id,
                                                    title = plan.title,
                                                    format = backgroundFormat,
                                                    topic = backgroundTopic,
                                                    status = "QUEUED",
                                                    content = "Background workflow queued. Project data remains encrypted in app-private storage."
                                                )
                                                projectHistory.save(
                                                    base.copy(
                                                        status = "QUEUED",
                                                        content = if (resumeCheckpoint != null) {
                                                            (base.content + "\n\nBackground workflow resumed from its last verified checkpoint.")
                                                                .takeLast(60_000)
                                                        } else base.content,
                                                        workflowStateJson = checkpointJson
                                                    )
                                                )
                                            }
                                        }
                                        if (persisted.isFailure) {
                                            lines += ChatLine(nextId++, false, "BACKGROUND QUEUE BLOCKED · Project checkpoint could not be saved: ${persisted.exceptionOrNull()?.message ?: "local storage error"}. No work was started.")
                                        } else {
                                            val requiresUnmeteredNetwork =
                                                com.deadshot.ai.core.workflow.BackgroundNetworkPolicy
                                                    .requiresUnmeteredNetwork(prompt)
                                            val requiresNetwork = requiresUnmeteredNetwork || plan.steps.any {
                                                it.skillId.contains("research", ignoreCase = true) ||
                                                    it.skillId.contains("publish", ignoreCase = true) ||
                                                    it.skillId.contains("upload", ignoreCase = true)
                                            }
                                            val enqueued = runCatchingCancellable {
                                                com.deadshot.ai.core.workflow.BackgroundWorkflowScheduler.enqueue(
                                                    context = context,
                                                    projectId = plan.id,
                                                    requiresNetwork = requiresNetwork,
                                                    requiresUnmeteredNetwork = requiresUnmeteredNetwork
                                                )
                                            }
                                            enqueued.fold(
                                                onSuccess = { workId ->
                                                    val queuedText = "BACKGROUND EXECUTION QUEUED · ${plan.title} · Work ID ${workId} · progress and verified checkpoints are saved locally. Android may defer work under battery, Doze, force-stop or OEM restrictions."
                                                    lines += ChatLine(nextId++, false, queuedText)
                                                    assistantTextForMemory += "\n$queuedText"
                                                },
                                                onFailure = { error ->
                                                    lines += ChatLine(nextId++, false, "BACKGROUND QUEUE FAILED · ${error.message ?: "WorkManager rejected the request"}. The encrypted project checkpoint is preserved in History.")
                                                }
                                            )
                                        }
                                    } else {

                                    if (fallbackPlan != null) {
                                        lines += ChatLine(nextId++, false, "AUTONOMOUS WORKFLOW · using the built-in safe sequence. ${fallbackReason ?: "The model plan was incomplete or invalid."}")
                                    }
                                    lines += ChatLine(nextId++, false, "AUTONOMOUS WORKFLOW · ${plan.title} · ${plan.steps.size} steps")
                                    val completedStepResults = resumeCheckpoint?.completedSteps?.toMutableList() ?: mutableListOf()
                                    val initialWorkflowState = WorkflowCheckpointCodec.encode(plan, completedStepResults)
                                    if (isCreatorStudioRun && creatorTopic.isNotBlank()) {
                                        runCatchingCancellable {
                                            withContext(Dispatchers.IO) {
                                                val existing = projectHistory.get(plan.id)
                                                val baseProject = existing ?: CreatorProjectRecord(
                                                    id = plan.id,
                                                    title = plan.title,
                                                    format = creatorFormat,
                                                    topic = creatorTopic,
                                                    status = "RUNNING",
                                                    content = "Workflow started. This project record is saved locally; media rendering is not implied."
                                                )
                                                projectHistory.save(
                                                    baseProject.copy(
                                                        status = "RUNNING",
                                                        content = if (resumeCheckpoint != null) {
                                                            (baseProject.content + "\n\nWorkflow resumed from its last verified checkpoint. Previously successful steps will not be repeated.")
                                                                .takeLast(60_000)
                                                        } else baseProject.content,
                                                        workflowStateJson = initialWorkflowState
                                                    )
                                                )
                                            }
                                        }.onFailure { error ->
                                            lines += ChatLine(nextId++, false, "PROJECT SAVE WARNING · ${error.message ?: "Local storage unavailable"}")
                                        }
                                    }
                                    workflowProcessing = true
                                    val workflowResult = try {
                                        brain.workflowOrchestrator.execute(
                                        plan,
                                        sensitivity = sensitivity,
                                        resumeResults = completedStepResults
                                    ) { step ->
                                        val label = when (step.status) {
                                            WorkflowStepStatus.SUCCEEDED -> "COMPLETED"
                                            WorkflowStepStatus.FAILED -> "FAILED"
                                            WorkflowStepStatus.BLOCKED -> "BLOCKED"
                                            WorkflowStepStatus.NEEDS_APPROVAL -> "OWNER APPROVAL REQUIRED"
                                            WorkflowStepStatus.SKIPPED -> "SKIPPED"
                                            WorkflowStepStatus.PENDING -> "PENDING"
                                            WorkflowStepStatus.RUNNING -> "RUNNING"
                                        }
                                        val stepText = "WORKFLOW STEP ${step.stepId} · $label\\n${step.message}".take(2_400)
                                        lines += ChatLine(nextId++, false, stepText)
                                        if (step.status == WorkflowStepStatus.SUCCEEDED) {
                                            completedStepResults.removeAll { it.stepId == step.stepId }
                                            completedStepResults += WorkflowStepResult(
                                                stepId = step.stepId,
                                                skillId = step.skillId,
                                                status = WorkflowStepStatus.SUCCEEDED,
                                                message = step.message.take(1_000)
                                            )
                                        }
                                        val checkpointJson = WorkflowCheckpointCodec.encode(plan, completedStepResults)

                                        // Persist every terminal step as an encrypted progress snapshot.
                                        // A killed process therefore leaves the last completed stage in History.
                                        if (isCreatorStudioRun && creatorTopic.isNotBlank() &&
                                            step.status != WorkflowStepStatus.RUNNING
                                        ) {
                                            val checkpointSave = runCatchingCancellable {
                                                withContext(Dispatchers.IO) {
                                                    val current = projectHistory.get(plan.id)
                                                        ?: throw IllegalStateException("Creator project record is missing.")
                                                    val projectStatus = when (step.status) {
                                                        WorkflowStepStatus.NEEDS_APPROVAL,
                                                        WorkflowStepStatus.PENDING -> "PAUSED_FOR_APPROVAL"
                                                        WorkflowStepStatus.FAILED -> "FAILED"
                                                        WorkflowStepStatus.BLOCKED -> "BLOCKED"
                                                        else -> "RUNNING"
                                                    }
                                                    projectHistory.save(
                                                        current.copy(
                                                            status = projectStatus,
                                                            content = (current.content + "\n" + stepText).takeLast(60_000),
                                                            workflowStateJson = checkpointJson
                                                        )
                                                    )
                                                }
                                            }
                                            if (checkpointSave.isFailure) {
                                                lines += ChatLine(
                                                    nextId++,
                                                    false,
                                                    "HISTORY CHECKPOINT WARNING · ${checkpointSave.exceptionOrNull()?.message ?: "Progress could not be saved."}"
                                                )
                                            }
                                        }
                                        }
                                    } finally {
                                        workflowProcessing = false
                                    }
                                    val workflowSummary = workflowResult.summary()
                                    lines += ChatLine(nextId++, false, workflowSummary)
                                    assistantTextForMemory += "\n$workflowSummary"
                                    if (isCreatorStudioRun && creatorTopic.isNotBlank()) {
                                        val saved = runCatchingCancellable {
                                            withContext(Dispatchers.IO) {
                                                val currentProject = projectHistory.get(plan.id)
                                                projectHistory.save(
                                                    CreatorProjectRecord(
                                                        id = plan.id,
                                                        title = plan.title,
                                                        format = creatorFormat,
                                                        topic = creatorTopic,
                                                        status = workflowResult.status.name,
                                                        content = ((currentProject?.content.orEmpty() + "\n\n" + workflowSummary).takeLast(60_000)),
                                                        archived = currentProject?.archived ?: false,
                                                        deletedAtEpochMs = currentProject?.deletedAtEpochMs,
                                                        workflowStateJson = WorkflowCheckpointCodec.encode(plan, completedStepResults)
                                                    )
                                                )
                                            }
                                        }
                                        if (saved.isSuccess) {
                                            lines += ChatLine(nextId++, false, "PROJECT SAVED · Available in History → Projects.")
                                        } else {
                                            lines += ChatLine(nextId++, false, "PROJECT SAVE FAILED · ${saved.exceptionOrNull()?.message ?: "Local storage error"}")
                                        }
                                    }
                                }
                                }
                                parsedOutput.warning?.let { warning ->
                                    lines += ChatLine(nextId++, false, "TOOL REQUEST IGNORED: $warning")
                                    assistantTextForMemory += "\nTool request ignored: $warning"
                                }
                                parsedOutput.task?.let { task ->
                                    val toolResult = brain.taskOrchestrator.execute(task, ownerApproved = false)
                                    val toolMessage = when (toolResult.status) {
                                        com.deadshot.ai.core.brain.TaskStatus.SUCCEEDED ->
                                            "LOCAL SKILL RESULT · ${toolResult.message}"
                                        com.deadshot.ai.core.brain.TaskStatus.NEEDS_APPROVAL ->
                                            "LOCAL SKILL PAUSED · owner approval is required; no action was executed."
                                        com.deadshot.ai.core.brain.TaskStatus.BLOCKED ->
                                            "LOCAL SKILL BLOCKED · ${toolResult.message}"
                                        com.deadshot.ai.core.brain.TaskStatus.FAILED ->
                                            "LOCAL SKILL FAILED · ${toolResult.message}"
                                        else -> "LOCAL SKILL STATUS · ${toolResult.status}: ${toolResult.message}"
                                    }
                                    lines += ChatLine(nextId++, false, toolMessage)
                                    assistantTextForMemory += "\n$toolMessage"
                                }
                                response.pendingApprovals.forEach { approval ->
                                    if (pendingApprovals.none { it.id == approval.id }) {
                                        pendingApprovals.add(approval)
                                    }
                                }
                                runCatchingCancellable {
                                    withContext(Dispatchers.IO) {
                                        memoryStore.saveBounded(
                                            text = "User: $prompt\nAssistant: $assistantTextForMemory",
                                            category = "chat_exchange",
                                            maxEntries = 120,
                                            maxEntryCharacters = 8_000
                                        )
                                    }
                                }.onFailure {
                                    lines += ChatLine(nextId++, false, "The reply succeeded, but encrypted chat history could not be saved: ${it.message ?: "storage error"}")
                                }
                            },
                            onFailure = { error ->
                                streamingResponse = ""
                                workflowProcessing = false
                                speakNextResponse = false
                                val failureMessage = error.message ?: "Unknown provider error"
                                lines += ChatLine(nextId++, false, "Request not completed: $failureMessage")
                                runCatchingCancellable {
                                    withContext(Dispatchers.IO) {
                                        memoryStore.saveBounded(
                                            text = "User: $prompt\nAssistant: Request not completed: $failureMessage",
                                            category = "chat_exchange",
                                            maxEntries = 120,
                                            maxEntryCharacters = 8_000
                                        )
                                    }
                                }
                                // Chat inference failures are not microphone/audio failures.
                                voiceStatus = ""
                            }
                        )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            speakNextResponse = false
                            lines += ChatLine(nextId++, false, "Request failed: ${error.message ?: "unexpected processing error"}. You can retry this message.")
                            voiceStatus = "The request failed before a reply was delivered."
                        } finally {
                            deepSeekVisionImageForTurn?.bytes?.fill(0)
                            deepSeekDocumentForTurn?.bytes?.fill(0)
                            streamingResponse = ""
                            busy = false
                            workflowProcessing = false
                            activePromptJob = null
                            AudioUiStateStore.thinkingFinished(
                                listeningAgain = AudioCaptureController.isActive
                            )
                            // FIFO drain is driven by LaunchedEffect below so early-return
                            // commands (character, device and voice-mode actions) cannot strand the queue.
                        }
                    }
    } 

    LaunchedEffect(autoStartVoice) {
        if (autoStartVoice) {
            onAutoStartVoiceConsumed()
            autoSubmitNextVoiceResult = true
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startVoiceInput()
            } else {
                recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    LaunchedEffect(submitRecognizedVoiceDraft, draft, busy) {
        if (submitRecognizedVoiceDraft && draft.isNotBlank() && !busy) {
            val recognizedPrompt = draft
            submitRecognizedVoiceDraft = false
            submitPrompt(recognizedPrompt)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopRecognition()
            AndroidSpeechFallbackRecognizer.shutdown()
            activeUtteranceId = null
            AudioSpeechOutput.cancelCurrent()
        }
    }

    LaunchedEffect(Unit) {
        AudioUiStateStore.events.collect {
            AudioUiStateStore.consumePendingEvents().forEach { event ->
                when (event) {
                    is AudioUiEvent.Transcript -> {
                        val isOwnerSpeech = event.source == "voice"
                        val visibleText = if (isOwnerSpeech) {
                            event.text
                        } else {
                            "Environmental sound detected: ${event.text}"
                        }
                        lines += ChatLine(nextId++, isOwnerSpeech, visibleText, persistToSession = false)
                        voiceStatus = if (isOwnerSpeech) {
                            "Wake-word voice command received."
                        } else {
                            "Environmental sound event received."
                        }
                    }
                    is AudioUiEvent.Response -> {
                        lines += ChatLine(nextId++, false, event.text, persistToSession = false)
                    }
                    is AudioUiEvent.Error -> {
                        lines += ChatLine(nextId++, false, "Audio error: ${event.message}", persistToSession = false)
                        voiceStatus = "Audio error. Check the message above."
                    }
                }
            }
        }
    }

    val brainHealth = brain.health()
    val connected = brainHealth.canGenerateModelResponses

    LaunchedEffect(initialPrompt, connected, historyRestored) {
        if (!historyRestored) return@LaunchedEffect
        val projectPrompt = initialPrompt?.trim()
        if (projectPrompt.isNullOrBlank()) {
            // Allow the same saved project to be resumed again after this prompt is consumed.
            autoSubmittedPrompt = null
        } else if (connected && autoSubmittedPrompt != projectPrompt) {
            autoSubmittedPrompt = projectPrompt
            submitPrompt(projectPrompt)
            onInitialPromptConsumed()
        }
    }

    LaunchedEffect(busy, queuedPrompts.size, historyRestored) {
        if (busy || !historyRestored || queuedPrompts.isEmpty()) return@LaunchedEffect
        val queued = queuedPrompts.removeAt(0)
        val queuedIndex = lines.indexOfFirst { it.id == queued.lineId }
        if (queuedIndex >= 0) {
            lines[queuedIndex] = lines[queuedIndex].copy(includeInModelContext = true)
        }
        submitPrompt(queued.text, userMessageAlreadyAdded = true)
    }

    LaunchedEffect(lines.size, busy) {
        val last = lines.lastIndex
        if (last >= 0) listState.animateScrollToItem(last)
    }
    LaunchedEffect(initialSessionId) {
        try {
            if (initialSessionId != null) {
                check(AudioUiStateStore.selectSession(initialSessionId)) { "Selected conversation no longer exists." }
            }
            val preferredSessionId = initialSessionId ?: AudioUiStateStore.currentSessionId()
            val sessionId = withContext(Dispatchers.IO) {
                if (preferredSessionId != null && conversationStore.listSessions(includeArchived = true).any { it.id == preferredSessionId }) {
                    preferredSessionId
                } else {
                    conversationStore.getOrCreateActiveSession().id
                }
            }
            AudioUiStateStore.selectSession(sessionId)
            activeSessionId = sessionId
            val sessionMessages = withContext(Dispatchers.IO) { conversationStore.loadMessages(sessionId) }
            lines.clear()
            if (sessionMessages.isNotEmpty()) {
                sessionMessages.forEach { message ->
                    lines += ChatLine(nextId++, message.role == "user", message.text, includeInModelContext = message.role != "system")
                }
            } else if (initialSessionId == null) {
                val saved = withContext(Dispatchers.IO) {
                    val allEntries = memoryStore.list()
                    val latestDebateCheckpointByTopic = allEntries
                        .filter { it.category == "dual_character_debate" }
                        .groupBy { entry ->
                            entry.text.lineSequence().firstOrNull { it.startsWith("**Topic:**") }
                                ?: ("debate-" + entry.createdAtEpochMs)
                        }
                        .values
                        .mapNotNull { checkpoints -> checkpoints.maxByOrNull { it.createdAtEpochMs } }
                    (allEntries.filter { it.category == "chat_exchange" } + latestDebateCheckpointByTopic)
                        .sortedBy { it.createdAtEpochMs }.takeLast(40)
                }
                saved.forEach { entry ->
                    if (entry.category == "dual_character_debate") {
                        lines += ChatLine(nextId++, false, entry.text)
                    } else {
                        val marker = "\nAssistant: "
                        val separator = entry.text.lastIndexOf(marker)
                        if (separator > 0 && entry.text.startsWith("User: ")) {
                            val userText = entry.text.substring(6, separator)
                            val assistantText = entry.text.substring(separator + marker.length)
                            if (userText.isNotBlank()) lines += ChatLine(nextId++, true, userText)
                            if (assistantText.isNotBlank()) lines += ChatLine(nextId++, false, assistantText)
                        }
                    }
                }
                withContext(Dispatchers.IO) {
                    lines.filter { it.persistToSession }.forEach { line ->
                        conversationStore.appendMessage(sessionId, if (line.isUser) "user" else "assistant", line.text, messageId = "$sessionId:chat-line-${line.id}")
                    }
                }
            }
            lastPersistedLineId = nextId - 1
            onInitialSessionConsumed()
        } catch (error: Exception) {
            voiceStatus = "Chat history could not be restored: ${error.message ?: "encrypted storage error"}"
        } finally {
            historyRestored = true
        }
    }

    LaunchedEffect(streamingResponse) {
        if (streamingResponse.isNotBlank()) {
            val lastItem = listState.layoutInfo.totalItemsCount - 1
            if (lastItem >= 0) listState.animateScrollToItem(lastItem)
        }
    }

    LaunchedEffect(lines.size, historyRestored, activeSessionId) {
        if (!historyRestored) return@LaunchedEffect
        val sessionId = activeSessionId ?: return@LaunchedEffect
        val pending = lines.filter { it.id > lastPersistedLineId && it.persistToSession }
        val newestId = lines.maxOfOrNull { it.id } ?: lastPersistedLineId
        if (pending.isEmpty()) {
            lastPersistedLineId = maxOf(lastPersistedLineId, newestId)
            return@LaunchedEffect
        }
        var lastFailure: Throwable? = null
        for (attempt in 1..3) {
            val saved = runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    pending.forEach { line ->
                        conversationStore.appendMessage(
                            sessionId,
                            if (line.isUser) "user" else "assistant",
                            line.persistedText ?: line.text,
                            messageId = "$sessionId:chat-line-${line.id}"
                        )
                    }
                }
            }
            if (saved.isSuccess) {
                lastPersistedLineId = maxOf(lastPersistedLineId, newestId)
                lastFailure = null
                break
            }
            lastFailure = saved.exceptionOrNull()
            kotlinx.coroutines.delay(250L * attempt)
        }
        if (lastFailure != null) {
            voiceStatus = "Chat message is visible but encrypted session save failed: ${lastFailure?.message ?: "storage error"}. It will retry after the next chat update."
        }
    }

    // Do not initialize the native LLM as a side effect of opening Chat.
    // Verified cloud providers remain usable immediately; Qwen3Provider loads the verified
    // local model only when an eligible local request actually needs it.

    LaunchedEffect(showMemory) {
        if (showMemory) {
            memoryBusy = true
            val entries = runCatchingCancellable { withContext(Dispatchers.IO) { memoryStore.list() } }.getOrDefault(emptyList())
            memoryItems.clear()
            memoryItems.addAll(entries)
            memoryBusy = false
        }
    }

    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text("Delete all local memories?") },
            text = { Text("This permanently removes the encrypted memories stored on this device. It does not delete APK files or cloud data.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteAll = false
                    scope.launch {
                        memoryBusy = true
                        val success = runCatchingCancellable {
                            withContext(Dispatchers.IO) { memoryStore.deleteAll() }
                        }.isSuccess
                        if (success) memoryItems.clear()
                        memoryBusy = false
                    }
                }) { Text("DELETE ALL") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text("CANCEL") } }
        )
    }

    if (showScreenShareControls) {
        AlertDialog(
            onDismissRequest = { showScreenShareControls = false },
            title = { Text("▣") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(liveScreenShareState.status, color = AiMuted, fontSize = 11.sp)
                    if (liveScreenShareState.active) {
                        TextButton(onClick = {
                            context.stopService(Intent(context, LiveScreenShareService::class.java))
                            LiveScreenShareSession.markStopped("Screen sharing stopped by the owner.")
                            
                            
                        }) { Text("■") }
                    } else {
                        TextButton(onClick = {
                            val manager = screenProjectionManager
                            if (manager != null) {
                                screenShareUiError = ""
                                liveScreenPermissionLauncher.launch(manager.createScreenCaptureIntent())
                            } else {
                                screenShareUiError = "Android screen sharing is unavailable."
                            }
                        }) { Text("▶") }
                    }
                    Text(
                        "Changed-frame detection · local Bengali/English OCR only",
                        color = AiMuted,
                        fontSize = 11.sp
                    )
                    if (liveScreenShareState.lastOcrText.isNotBlank()) {
                        Text(liveScreenShareState.lastOcrText.take(700), color = AiMuted, fontSize = 10.sp, maxLines = 8)
                    }
                    if (screenShareUiError.isNotBlank()) Text(screenShareUiError, color = Color(0xFFFF9A9A), fontSize = 10.sp)
                }
            },
            confirmButton = { TextButton(onClick = { showScreenShareControls = false }) { Text("✓") } }
        )
    }

    if (showMemory) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF08090D)).imePadding()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val assistantOrbState = when {
                sharedAudioState.mode == AudioUiMode.ERROR -> "ERROR"
                isListening || sharedAudioState.mode == AudioUiMode.LISTENING -> "LISTENING"
                isSpeaking || sharedAudioState.mode == AudioUiMode.SPEAKING -> "SPEAKING"
                workflowProcessing || toolExecutionActive -> "PROCESSING"
                busy || sharedAudioState.mode == AudioUiMode.THINKING -> "THINKING"
                else -> "IDLE"
            }
            val hasConversation = lines.isNotEmpty() || streamingResponse.isNotBlank() || pendingApprovals.isNotEmpty()
            if (!hasConversation) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().animateContentSize(), contentAlignment = Alignment.Center) {
                    val denseLayout = maxHeight < 230.dp
                    val orbSize = if (denseLayout) (maxHeight - 60.dp).coerceIn(96.dp, 174.dp) else 232.dp
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (denseLayout) 4.dp else 12.dp)) {
                        DeadshotOrb(
                            state = assistantOrbState, compact = false, modifier = Modifier.size(orbSize),
                            onClick = {
                                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startVoiceInput()
                                else recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        )
                        Text("DEADSHOT", color = AiText, fontSize = if (denseLayout) 15.sp else 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.4.sp)
                        if (!denseLayout) Text("Tap the core or say “Deadshot” to speak", color = AiMuted, fontSize = 12.sp, textAlign = TextAlign.Center)
                        Text(if (AudioCaptureController.isActive) "LOCAL WAKE WORD ACTIVE" else "TAP THE CORE TO TALK", color = Color(0xFF64CFFF), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp, textAlign = TextAlign.Center)
                        if (!denseLayout && sharedAudioState.status.isNotBlank()) Text(sharedAudioState.status, color = AiMuted, fontSize = 10.sp, textAlign = TextAlign.Center)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).animateContentSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    DeadshotOrb(state = assistantOrbState, compact = true, onClick = {
                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startVoiceInput()
                        else recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
                    })
                }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)
            ) {
                items(lines, key = { it.id }) { line ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (line.isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(if (line.isUser) 0.90f else 0.98f).animateContentSize(),
                            colors = CardDefaults.cardColors(
                                containerColor = if (line.isUser) Color(0xFF20395E) else AiPanel
                            ),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                                if (line.isUser) {
                                    Text(line.text, color = AiText, fontFamily = FontFamily.SansSerif, fontSize = 15.sp, lineHeight = 22.sp, softWrap = true)
                                    if (line.id == lines.lastOrNull { it.isUser }?.id && line.persistedText == null) {
                                        TextButton(
                                            onClick = {
                                                draft = line.modelContextText ?: line.text
                                                streamingResponse = ""
                                                while (lines.isNotEmpty() && lines.last().id >= line.id) {
                                                    lines.removeAt(lines.lastIndex)
                                                }
                                                voiceStatus = "Message loaded into the composer for editing."
                                            },
                                            enabled = !busy
                                        ) { Text("EDIT") }
                                    }
                                } else {
                                    DeadshotMarkdownMessage(line.text, Modifier.fillMaxWidth())
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("DEADSHOT message", line.text))
                                        }) { Text("⧉") }
                                        if (!line.isUser && line.id == lines.lastOrNull()?.id) {
                                            if (line.text.startsWith("Request failed:")) {
                                                TextButton(
                                                    onClick = {
                                                        val previousPrompt = lines.lastOrNull { it.isUser }?.let {
                                                            it.modelContextText ?: it.text
                                                        }
                                                        if (previousPrompt != null && !busy) {
                                                            lines.removeAll { it.id == line.id }
                                                            draft = ""
                                                            submitPrompt(
                                                                promptOverride = previousPrompt,
                                                                userMessageAlreadyAdded = true
                                                            )
                                                        }
                                                    },
                                                    enabled = !busy
                                                ) { Text("RETRY") }
                                            }
                                            TextButton(
                                                onClick = {
                                                    val previousPrompt = lines.lastOrNull { it.isUser }?.let {
                                                        it.modelContextText ?: it.text
                                                    }
                                                    if (previousPrompt != null && !busy) {
                                                        while (lines.isNotEmpty() && !lines.last().isUser) lines.removeAt(lines.lastIndex)
                                                        if (lines.isNotEmpty() && lines.last().isUser) lines.removeAt(lines.lastIndex)
                                                        draft = previousPrompt
                                                        submitPrompt()
                                                    }
                                                },
                                                enabled = !busy
                                            ) { Text("↻") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (streamingResponse.isNotBlank()) item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        Card(
                            modifier = Modifier.fillMaxWidth(0.98f),
                            colors = CardDefaults.cardColors(containerColor = AiPanel),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                                DeadshotMarkdownMessage(streamingResponse, Modifier.fillMaxWidth())
                                Text("GENERATING", color = AiMuted, fontSize = 8.sp)
                            }
                        }
                    }
                }
                if (busy && streamingResponse.isBlank()) item { Text("DEADSHOT is thinking…", color = AiMuted, fontSize = 12.sp) }
                items(pendingApprovals, key = { it.id }) { approval ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF241921)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(13.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text(
                                "OWNER APPROVAL REQUIRED",
                                color = Color(0xFFFFA4B0),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                            Text(approval.skillName, color = AiText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Action: ${approval.actionKind.name} · Risk: ${approval.risk.name}",
                                color = AiMuted,
                                fontSize = 9.sp
                            )
                            Text(approval.instruction, color = AiText, fontSize = 11.sp, lineHeight = 15.sp)
                            Text(approval.reason, color = AiMuted, fontSize = 10.sp, lineHeight = 14.sp)
                            Text(
                                "Nothing has run yet. Approving allows only this exact registered skill request.",
                                color = Color(0xFFFFD58A),
                                fontSize = 9.sp,
                                lineHeight = 13.sp
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    modifier = Modifier.weight(1f),
                                    enabled = !busy,
                                    onClick = {
                                        scope.launch {
                                            busy = true
                                            try {
                                                // Execute only the exact registered skill request shown to the owner.
                                                // The approval flag is supplied by this button interaction, never by model text.
                                                val task = BrainTask(
                                                    id = approval.id,
                                                    instruction = approval.instruction,
                                                    skillId = approval.skillId,
                                                    actionKind = approval.actionKind,
                                                    requiresApproval = true
                                                )
                                                val execution = try {
                                                    Result.success(brain.taskOrchestrator.execute(task, ownerApproved = true))
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (error: Exception) {
                                                    Result.failure(error)
                                                }
                                                val outcome = execution.fold(
                                                    onSuccess = { result ->
                                                        when (result.status) {
                                                            com.deadshot.ai.core.brain.TaskStatus.SUCCEEDED ->
                                                                "Task completed: ${result.message}"
                                                            com.deadshot.ai.core.brain.TaskStatus.BLOCKED ->
                                                                "Task blocked: ${result.message}"
                                                            com.deadshot.ai.core.brain.TaskStatus.FAILED ->
                                                                "Task failed: ${result.message}"
                                                            com.deadshot.ai.core.brain.TaskStatus.NEEDS_APPROVAL ->
                                                                "Task still requires owner approval: ${result.message}"
                                                            else -> "Task status: ${result.status}. ${result.message}"
                                                        }
                                                    },
                                                    onFailure = { "Task execution error: ${it.message ?: "unknown error"}" }
                                                )
                                                pendingApprovals.removeAll { it.id == approval.id }
                                                lines += ChatLine(nextId++, false, outcome)
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = AiAccent)
                                ) { Text("APPROVE") }
                                OutlinedButton(
                                    modifier = Modifier.weight(1f),
                                    enabled = !busy,
                                    onClick = {
                                        scope.launch {
                                            pendingApprovals.removeAll { it.id == approval.id }
                                            lines += ChatLine(nextId++, false, "Task request declined. No skill was executed.")
                                        }
                                    }
                                ) { Text("DECLINE") }
                            }
                        }
                    }
                }
            }
            }
            if (sharedAudioState.mode == AudioUiMode.ERROR) {
                Text(
                    sharedAudioState.status,
                    color = Color(0xFFFF9292),
                    fontSize = 10.sp,
                    maxLines = 2
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val suggestions = if (lines.isEmpty()) {
                    listOf("কী করতে পারো?", "গবেষণা করো", "পরিকল্পনা তৈরি করো")
                } else {
                    listOf("আরও বিস্তারিত বলো", "সংক্ষেপে বলো", "উদাহরণ দাও")
                }
                suggestions.forEach { suggestion ->
                    TextButton(
                        onClick = { draft = suggestion },
                        modifier = Modifier.weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 2.dp, vertical = 1.dp)
                    ) { Text(suggestion, fontSize = 9.sp, maxLines = 1) }
                }
            }
            if (pendingDeepSeekDocument != null && !attachmentBusy) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Checkbox(
                        checked = sendDocumentToDeepSeek,
                        onCheckedChange = { sendDocumentToDeepSeek = it }
                    )
                    Text(
                        "Upload non-confidential ${pendingDeepSeekDocument?.fileName ?: "document"} to DeepSeek (cloud; 16 MiB max; may take several minutes; may incur per-page parsing and input-token charges; remote parsing may continue after cancellation; expires after 24h)",
                        color = AiMuted,
                        fontSize = 10.sp
                    )
                }
            }
            if (pendingDeepSeekVisionImage != null && !attachmentBusy) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Checkbox(
                        checked = sendImageToDeepSeek,
                        onCheckedChange = { sendImageToDeepSeek = it }
                    )
                    Text(
                        "Send non-confidential image to DeepSeek Vision (cloud upload; uses API quota)",
                        color = AiMuted,
                        fontSize = 10.sp
                    )
                }
            }
            if (pendingAttachmentLabel.isNotBlank() || attachmentBusy || pendingDeepSeekDocument != null || pendingDeepSeekVisionImage != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        when {
                            attachmentBusy -> "Preparing attachment…"
                            pendingAttachmentLabel.isNotBlank() -> "📎 ${pendingAttachmentLabel}"
                            pendingDeepSeekDocument != null -> "📎 DeepSeek document · ${pendingDeepSeekDocument?.fileName}"
                            pendingDeepSeekVisionImage != null -> "📎 Image · local OCR"
                            else -> "📎 Attachment"
                        },
                        color = AiMuted,
                        fontSize = 10.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        pendingAttachmentContext = ""
                        pendingAttachmentLabel = ""
                        pendingDeepSeekVisionImage?.bytes?.fill(0)
                        pendingDeepSeekVisionImage = null
                        sendImageToDeepSeek = false
                        pendingDeepSeekDocument?.bytes?.fill(0)
                        pendingDeepSeekDocument = null
                        sendDocumentToDeepSeek = false
                        voiceStatus = "Attachment removed."
                    }, enabled = !attachmentBusy) { Text("REMOVE") }
                }
            }
            Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft, onValueChange = { draft = it },
                        modifier = Modifier.weight(1f).heightIn(min = 58.dp, max = 118.dp),
                        enabled = historyRestored, placeholder = { Text("Message DEADSHOT…", fontFamily = FontFamily.SansSerif) },
                        minLines = 1, maxLines = 4,
                        textStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, color = AiText),
                        visualTransformation = VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitPrompt() })
                    )
                    Button(onClick = { submitPrompt() }, enabled = historyRestored && (draft.isNotBlank() || pendingAttachmentContext.isNotBlank()) && !attachmentBusy, modifier = Modifier.size(56.dp), shape = RoundedCornerShape(18.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("➤", fontSize = 23.sp) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OutlinedButton(onClick = { imageAttachmentLauncher.launch("image/*") }, enabled = historyRestored && !attachmentBusy, modifier = Modifier.size(44.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("▧", fontSize = 17.sp) }
                    OutlinedButton(onClick = { documentAttachmentLauncher.launch(arrayOf("text/*", "application/json", "application/pdf", "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/vnd.ms-powerpoint", "application/vnd.openxmlformats-officedocument.presentationml.presentation", "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/epub+zip", "application/x-mobipocket-ebook")) }, enabled = historyRestored && !attachmentBusy, modifier = Modifier.size(44.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("▤", fontSize = 17.sp) }
                    OutlinedButton(onClick = { showScreenShareControls = true }, enabled = historyRestored && !busy, modifier = Modifier.size(44.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("▣", fontSize = 17.sp) }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startVoiceInput()
                        else recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }, enabled = !busy && !isListening && !isSpeaking, modifier = Modifier.height(46.dp).widthIn(min = 104.dp)) { Text(if (isListening) "LISTENING" else "TALK", fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    if (busy) OutlinedButton(onClick = {
                        brain.cancelCurrentGeneration()
                        activePromptJob?.cancel(CancellationException("Stopped by owner."))
                        speakNextResponse = false
                        voiceStatus = "Stopping current request. Queued messages will continue in order."
                        lines += ChatLine(nextId++, false, "Generation stopped by owner. Pending messages remain queued.")
                    }, modifier = Modifier.size(44.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("■", fontSize = 18.sp) }
                }
            }
        }
    }
}

@Composable
fun ConversationHistoryScreen(
    onResumeProject: (String) -> Unit = {},
    onPreviewProject: (String) -> Unit = {},
    onResumeSession: (String) -> Unit = {},
    onNewChat: () -> Unit = {}
) {
    val context = LocalContext.current
    val memoryStore = remember(context) { EncryptedMemoryStore(context.applicationContext) }
    val conversationStore = remember(context) {
        AudioUiStateStore.conversationStore(context.applicationContext)
    }
    val sessions = remember { mutableStateListOf<ConversationSession>() }
    val projectStore = remember(context) { CreatorProjectHistoryStore(File(context.filesDir, "creator-history"), AndroidKeystoreCreatorProjectDataProtector()) }
    val projectLifecycle = remember(context) { CreatorProjectLifecycleManager(context.filesDir, projectStore) }
    val mediaArtifactStore = remember(context) { CreatorPreviewArtifactStore(File(context.filesDir, "creator-projects"), AndroidKeystoreCreatorProjectDataProtector()) }
    val entries = remember { mutableStateListOf<MemoryEntry>() }
    val projects = remember { mutableStateListOf<CreatorProjectRecord>() }
    val versions = remember { mutableStateListOf<com.deadshot.ai.core.workflow.CreatorProjectVersion>() }
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var showProjects by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmPermanentDelete by remember { mutableStateOf<String?>(null) }
    var selectedVersionProject by remember { mutableStateOf<String?>(null) }
    var selectedMediaProject by remember { mutableStateOf<String?>(null) }
    var mediaArtifacts by remember { mutableStateOf<List<CreatorFinalExportArtifact>>(emptyList()) }
    var loadingMedia by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    suspend fun reload() {
        loading = true
        val memoryResult = runCatchingCancellable { withContext(Dispatchers.IO) { memoryStore.list() } }
        val projectResult = runCatchingCancellable { withContext(Dispatchers.IO) { projectStore.list(includeArchived = true, includeDeleted = true) } }
        val sessionResult = runCatchingCancellable { withContext(Dispatchers.IO) { conversationStore.listSessions(includeArchived = true) } }
        sessions.clear()
        sessions.addAll(sessionResult.getOrDefault(emptyList()))
        entries.clear()
        entries.addAll(memoryResult.getOrDefault(emptyList()))
        projects.clear()
        projects.addAll(projectResult.getOrDefault(emptyList()))
        loading = false
        if (memoryResult.isFailure || projectResult.isFailure || sessionResult.isFailure) {
            status = "History load error: " + (memoryResult.exceptionOrNull()?.message ?: projectResult.exceptionOrNull()?.message ?: sessionResult.exceptionOrNull()?.message ?: "storage error")
        }
    }

    suspend fun loadVersions(projectId: String) {
        val result = runCatchingCancellable { withContext(Dispatchers.IO) { projectStore.versionHistory(projectId) } }
        versions.clear()
        versions.addAll(result.getOrDefault(emptyList()))
        if (result.isFailure) status = "Version history failed to load."
        selectedVersionProject = projectId
    }

    LaunchedEffect(Unit) { reload() }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear saved conversations?") },
            text = { Text("This permanently deletes opt-in conversation memory entries. Creator projects are not affected.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        val result = runCatchingCancellable {
                            withContext(Dispatchers.IO) {
                                memoryStore.deleteAll()
                                conversationStore.deleteAll()
                            }
                        }
                        if (result.isSuccess) {
                            entries.clear()
                            sessions.clear()
                            status = "Saved conversation history cleared."
                        } else status = "Could not clear history: " + (result.exceptionOrNull()?.message ?: "storage error")
                    }
                }) { Text("DELETE ALL") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("CANCEL") } }
        )
    }

    confirmPermanentDelete?.let { projectId ->
        AlertDialog(
            onDismissRequest = { confirmPermanentDelete = null },
            title = { Text("Permanently delete project?") },
            text = { Text("This permanently deletes the text project and versions, editable timeline, narration, evidence ledger, imported video assets, previews, approvals and final MP4 files from this device. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmPermanentDelete = null
                    scope.launch {
                        val result = runCatchingCancellable { withContext(Dispatchers.IO) { projectLifecycle.permanentlyDelete(projectId) } }
                        status = if (result.getOrDefault(false)) "Project permanently deleted." else "Could not permanently delete project."
                        reload()
                    }
                }) { Text("PERMANENT DELETE") }
            },
            dismissButton = { TextButton(onClick = { confirmPermanentDelete = null }) { Text("CANCEL") } }
        )
    }

    selectedMediaProject?.let { projectId ->
        AlertDialog(
            onDismissRequest = { selectedMediaProject = null; mediaArtifacts = emptyList() },
            title = { Text("FINAL MEDIA EXPORTS") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        loadingMedia -> Text("Verifying saved MP4 files and QA receipts…", color = AiMuted, fontSize = 12.sp)
                        mediaArtifacts.isEmpty() -> Text("No independently verified final MP4 is stored for this project yet. Open Preview / Export to continue.", color = AiMuted, fontSize = 12.sp)
                        else -> mediaArtifacts.forEach { artifact ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(artifact.file.name, color = AiText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("${artifact.width}×${artifact.height} · ${artifact.durationMillis / 1_000L}s · ${artifact.file.length() / (1024L * 1024L)} MiB", color = AiMuted, fontSize = 10.sp)
                                Text("Independent QA: ${artifact.qaChecks.size} checks · SHA-256 ${artifact.sha256.take(16)}…", color = AiMuted, fontSize = 9.sp)
                                Text(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(artifact.createdAtEpochMs)), color = AiMuted, fontSize = 9.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedMediaProject = null; mediaArtifacts = emptyList() }) { Text("CLOSE") }
            },
            dismissButton = {
                TextButton(onClick = { onPreviewProject(projectId); selectedMediaProject = null }) { Text("OPEN PROJECT") }
            }
        )
    }

    selectedVersionProject?.let { projectId ->
        AlertDialog(
            onDismissRequest = { selectedVersionProject = null; versions.clear() },
            title = { Text("PROJECT VERSION HISTORY") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (versions.isEmpty()) {
                        Text("No previous versions are stored yet.", color = AiMuted, fontSize = 12.sp)
                    } else {
                        versions.forEach { version ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(version.createdAtEpochMs)),
                                    color = AiMuted,
                                    fontSize = 9.sp
                                )
                                Text(version.snapshot.status + " · " + version.snapshot.title, color = AiText, fontSize = 10.sp, maxLines = 2)
                                TextButton(onClick = {
                                    scope.launch {
                                        val result = runCatchingCancellable {
                                            withContext(Dispatchers.IO) { projectStore.restoreVersion(projectId, version.id) }
                                        }
                                        status = if (result.getOrDefault(false)) "Project version restored." else "Could not restore that version."
                                        selectedVersionProject = null
                                        versions.clear()
                                        reload()
                                    }
                                }) { Text("RESTORE THIS VERSION") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedVersionProject = null; versions.clear() }) { Text("CLOSE") } }
        )
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF08090D)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("HISTORY", color = AiText, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Text("Conversations and saved work · stored locally", color = AiMuted, fontSize = 10.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onNewChat) { Text("NEW CHAT") }
                TextButton(onClick = { scope.launch { reload() } }, enabled = !loading) { Text("REFRESH") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { showProjects = false }, enabled = showProjects) { Text("CONVERSATIONS") }
            TextButton(onClick = { showProjects = true }, enabled = !showProjects) { Text("PROJECTS") }
        }
        if (!showProjects) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(sessions.size.toString() + " chat sessions · encrypted", color = AiMuted, fontSize = 11.sp)
                TextButton(onClick = { confirmClear = true }, enabled = (entries.isNotEmpty() || sessions.isNotEmpty()) && !loading) { Text("CLEAR ALL") }
            }
        } else {
            Text(projects.size.toString() + " projects · active, archived and trash", color = AiMuted, fontSize = 11.sp)
        }
        if (loading) {
            Text("Loading saved history…", color = AiMuted, fontSize = 12.sp)
        } else if (!showProjects && sessions.isEmpty() && entries.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = AiPanel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("No saved conversations yet", color = AiText, fontWeight = FontWeight.SemiBold)
                    Text("Messages sent in Chat are saved locally and encrypted automatically.", color = AiMuted, fontSize = 12.sp)
                }
            }
        } else if (showProjects && projects.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = AiPanel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("No Creator projects yet", color = AiText, fontWeight = FontWeight.SemiBold)
                    Text("Start a production workflow from Chat. Outputs and step status are saved here automatically.", color = AiMuted, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!showProjects) {
                    items(sessions, key = { "session-" + it.id }) { session ->
                        Card(colors = CardDefaults.cardColors(containerColor = AiPanel), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(session.title, color = AiText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                Text(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(session.updatedAtEpochMs)) + if (session.archived) " · ARCHIVED" else "", color = AiMuted, fontSize = 9.sp)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { onResumeSession(session.id) }) { Text("OPEN") }
                                    TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { conversationStore.archiveSession(session.id, !session.archived) }; reload() } }) { Text(if (session.archived) "RESTORE" else "ARCHIVE") }
                                    TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { conversationStore.deleteSession(session.id) }; reload() } }) { Text("DELETE") }
                                }
                            }
                        }
                    }
                    items(entries, key = { it.id }) { entry ->
                        Card(colors = CardDefaults.cardColors(containerColor = AiPanel), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(entry.category.replace('_', ' ').uppercase(), color = AiAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    Text(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(entry.createdAtEpochMs)), color = AiMuted, fontSize = 9.sp)
                                }
                                Text(entry.text, color = AiText, fontSize = 12.sp, maxLines = 8)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            val result = runCatchingCancellable { withContext(Dispatchers.IO) { memoryStore.delete(entry.id) } }
                                            if (result.getOrDefault(false)) entries.removeAll { it.id == entry.id }
                                            else status = "Could not delete this entry."
                                        }
                                    }) { Text("DELETE") }
                                }
                            }
                        }
                    }
                } else {
                    items(projects, key = { it.id }) { project ->
                        Card(colors = CardDefaults.cardColors(containerColor = AiPanel), shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(project.status + if (project.archived) " · ARCHIVED" else if (project.deletedAtEpochMs != null) " · TRASH" else "", color = AiAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    Text(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(project.updatedAtEpochMs)), color = AiMuted, fontSize = 9.sp)
                                }
                                Text(project.title, color = AiText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(project.format + " · " + project.topic, color = AiMuted, fontSize = 10.sp)
                                Text(project.content.take(500), color = AiText, fontSize = 10.sp, maxLines = 5)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { scope.launch { loadVersions(project.id) } }) { Text("VERSIONS") }
                                    TextButton(onClick = { onPreviewProject(project.id) }) { Text("PREVIEW / EXPORT") }
                                    if (project.workflowStateJson != null && project.deletedAtEpochMs == null && !project.archived &&
                                        project.status !in setOf("COMPLETED", "COMPLETED_WITH_TEXT_ONLY_STEPS")
                                    ) {
                                        TextButton(onClick = { onResumeProject(project.id) }) { Text("RESUME") }
                                    }
                                    if (project.status in setOf("QUEUED", "RUNNING") &&
                                        project.deletedAtEpochMs == null && !project.archived
                                    ) {
                                        TextButton(onClick = {
                                            scope.launch {
                                                val cancelled = runCatchingCancellable {
                                                    com.deadshot.ai.core.workflow.BackgroundWorkflowScheduler.cancel(
                                                        context.applicationContext,
                                                        project.id
                                                    )
                                                    withContext(Dispatchers.IO) {
                                                        val current = projectStore.get(project.id)
                                                            ?: throw IllegalStateException("Project record not found.")
                                                        projectStore.save(
                                                            current.copy(
                                                                status = "CANCELLED",
                                                                content = (current.content + "\\nBackground work cancelled by owner. The last verified checkpoint is preserved for resume.").takeLast(60_000)
                                                            )
                                                        )
                                                    }
                                                }
                                                status = if (cancelled.isSuccess) {
                                                    "Background work cancelled. Verified progress remains saved; use RESUME to continue."
                                                } else {
                                                    "Could not cancel background work: ${cancelled.exceptionOrNull()?.message ?: "unknown error"}"
                                                }
                                                reload()
                                            }
                                        }) { Text("CANCEL BACKGROUND") }
                                    }
                                    if (project.deletedAtEpochMs != null || project.archived) {
                                        TextButton(onClick = {
                                            scope.launch {
                                                val result = runCatchingCancellable { withContext(Dispatchers.IO) { projectStore.restore(project.id) } }
                                                status = if (result.getOrDefault(false)) "Project restored." else "Could not restore project."
                                                reload()
                                            }
                                        }) { Text("RESTORE") }
                                    } else {
                                        TextButton(onClick = {
                                            scope.launch {
                                                val result = runCatchingCancellable { withContext(Dispatchers.IO) { projectStore.archive(project.id) } }
                                                status = if (result.getOrDefault(false)) "Project archived." else "Could not archive project."
                                                reload()
                                            }
                                        }) { Text("ARCHIVE") }
                                    }
                                    if (project.deletedAtEpochMs == null) {
                                        TextButton(onClick = {
                                            scope.launch {
                                                val result = runCatchingCancellable { withContext(Dispatchers.IO) { projectStore.delete(project.id) } }
                                                status = if (result.getOrDefault(false)) "Project moved to Trash." else "Could not delete project."
                                                reload()
                                            }
                                        }) { Text("DELETE") }
                                    } else {
                                        TextButton(onClick = { confirmPermanentDelete = project.id }) { Text("PERMANENT DELETE") }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(
                                        onClick = {
                                            selectedMediaProject = project.id
                                            loadingMedia = true
                                            mediaArtifacts = emptyList()
                                            scope.launch {
                                                val result = runCatchingCancellable {
                                                    withContext(Dispatchers.IO) { mediaArtifactStore.listFinalExports(project.id) }
                                                }
                                                mediaArtifacts = result.getOrDefault(emptyList())
                                                loadingMedia = false
                                                if (result.isFailure) status = "Could not verify saved final media: ${result.exceptionOrNull()?.message ?: "storage error"}"
                                            }
                                        }
                                    ) { Text("MEDIA EXPORTS") }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (status.isNotBlank()) Text(status, color = AiMuted, fontSize = 10.sp)
        Text(
            if (showProjects) "Creator project records and up to eight prior text snapshots are encrypted at rest with an Android Keystore AES-GCM key. Final MP4s are stored separately with hash-bound independent QA receipts; imported assets, narration and previews remain in app-private project storage."
            else "Saved conversations are encrypted locally. Creator projects use separate app-private project storage.",
            color = AiMuted,
            fontSize = 10.sp,
            lineHeight = 14.sp
        )
    }
}

@Composable
fun LocalModelSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val runtime = remember(context) { Qwen3Runtime.getInstance(context.applicationContext) }
    val offlineAsr = remember(context) { OfflineAsrRuntime(context.applicationContext) }
    // Merely viewing Security must not initialize llama.cpp.
    val engineStateName = runtime.nativeEngineStateName
    val scope = rememberCoroutineScope()
    var memoryRefresh by remember { mutableStateOf(0) }
    val memorySnapshot = remember(context, memoryRefresh) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val info = android.app.ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        info.totalMem to info.availMem
    }
    val totalRamGb = memorySnapshot.first.toDouble() / (1024.0 * 1024.0 * 1024.0)
    val availableRamBytes = memorySnapshot.second
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    var operationMessage by remember { mutableStateOf("") }
    val selectedFile = remember(refresh) { runtime.selectedModel }
    val qwen3Installed = remember(refresh) { runtime.isQwen3Installed }
    val qwen3Loaded = runtime.isQwen3Loaded
    val loaded = runtime.isModelLoaded
    val modelBytes = if (qwen3Installed) selectedFile?.length() ?: 0L else 0L
    val requiredRam = if (modelBytes > 0L) LocalModelMemoryBudget.requiredRamBytes(modelBytes) else 0L
    val asrInstalled = remember(refresh) { offlineAsr.isInstalled }

    fun downloadQwen3Model() {
        scope.launch {
            busy = true
            operationMessage = "Downloading Qwen3-1.7B Q4_K_M. Interrupted transfers can resume; keep at least about 1.9 GB free."
            val result = runCatchingCancellable { runtime.downloadQwen3MasterBrain() }
            operationMessage = result.fold(
                onSuccess = {
                    refresh++
                    "Qwen3 GGUF downloaded and passed SHA-256 verification."
                },
                onFailure = { it.message ?: "Qwen3 download failed. Any valid partial data is retained for resume." }
            )
            busy = false
        }
    }

    fun loadModel() {
        scope.launch {
            busy = true
            memoryRefresh++
            operationMessage = "Checking available RAM and loading the verified Qwen3 1.7B model…"
            val result = runCatchingCancellable { runtime.loadSelectedModel() }
            operationMessage = result.fold(
                onSuccess = { "Qwen3 loaded. The sole local Master Brain is ready." },
                onFailure = { it.message ?: "Qwen3 could not be loaded." }
            )
            busy = false
            refresh++
            memoryRefresh++
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF08090D)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("LOCAL MODEL CORE", color = AiText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Qwen3 1.7B · sole local Master Brain", color = AiMuted, fontSize = 10.sp)
            }
            TextButton(onClick = onBack) { Text("BACK") }
        }

        Card(colors = CardDefaults.cardColors(containerColor = AiPanel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("QWEN3 1.7B · MASTER BRAIN", color = AiText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        qwen3Loaded -> "QWEN3 READY · OFFLINE"
                        qwen3Installed -> "QWEN3 VERIFIED · READY TO LOAD"
                        else -> "NOT INSTALLED · OWNER DOWNLOAD REQUIRED"
                    },
                    color = if (qwen3Loaded) Color(0xFF8ED6B1) else Color(0xFFFFC66D),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Official ggml-org Qwen3-1.7B Q4_K_M · 1,282,439,264 bytes. Download resumes after network interruption and is accepted only after GGUF-header, exact-size and SHA-256 verification.",
                    color = AiMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
                if (!qwen3Installed) {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        onClick = { downloadQwen3Model() }
                    ) { Text(if (busy) "PLEASE WAIT…" else "DOWNLOAD QWEN3 MASTER BRAIN") }
                }
                if (qwen3Installed) {
                    Text("Verified model file: ${modelBytes / (1024L * 1024L)} MB", color = AiMuted, fontSize = 10.sp)
                }
                if (qwen3Installed && !qwen3Loaded) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        onClick = { downloadQwen3Model() }
                    ) { Text("VERIFY / REPAIR QWEN3 MODEL") }
                }
                if (qwen3Installed && !qwen3Loaded) {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy && availableRamBytes >= requiredRam,
                        onClick = { loadModel() }
                    ) { Text(if (busy) "LOADING QWEN3…" else "LOAD QWEN3 MASTER BRAIN") }
                    if (availableRamBytes < requiredRam) {
                        Text(
                            "Needs about ${requiredRam / (1024L * 1024L)} MB free RAM; Android reports ${availableRamBytes / (1024L * 1024L)} MB. Close background apps and refresh RAM.",
                            color = Color(0xFFFFC66D),
                            fontSize = 10.sp
                        )
                    }
                    TextButton(onClick = { memoryRefresh++ }, enabled = !busy) { Text("REFRESH RAM") }
                }
                if (qwen3Loaded) {
                    Text("Qwen3 is active as the only local Master Brain.", color = Color(0xFF8ED6B1), fontSize = 10.sp)
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        onClick = {
                            scope.launch {
                                busy = true
                                operationMessage = "Running a real on-device Qwen3 inference check…"
                                val result = runCatchingCancellable {
                                    runtime.generate("Reply with one short Bengali sentence and the word READY. Do not call any function.")
                                }
                                operationMessage = result.fold(
                                    onSuccess = { "LOCAL INFERENCE TEST PASSED · " + it.take(180) },
                                    onFailure = { "LOCAL INFERENCE TEST FAILED · " + (it.message ?: "Unknown inference error") }
                                )
                                busy = false
                            }
                        }
                    ) { Text(if (busy) "TEST RUNNING…" else "TEST QWEN3 INFERENCE") }
                }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (operationMessage.isNotBlank()) {
                    Text(
                        operationMessage,
                        color = if (operationMessage.contains("failed", ignoreCase = true) ||
                            operationMessage.contains("could not", ignoreCase = true)
                        ) Color(0xFFFFC66D) else AiMuted,
                        fontSize = 10.sp,
                        lineHeight = 14.sp
                    )
                }
                Text("NATIVE ENGINE STATE · $engineStateName", color = AiMuted, fontSize = 9.sp)
                runtime.failureMessage?.let { diagnostic ->
                    Text("NATIVE LOAD DIAGNOSTIC · $diagnostic", color = Color(0xFFFFC66D), fontSize = 10.sp, lineHeight = 14.sp)
                }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    onClick = {
                        scope.launch {
                            val lastOperation = operationMessage
                            busy = true
                            operationMessage = "Collecting local Qwen3 device diagnostics…"
                            val report = runCatchingCancellable {
                                Qwen3DiagnosticSnapshot.create(context, runtime, lastOperation)
                            }
                            operationMessage = report.fold(
                                onSuccess = { snapshot ->
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("DEADSHOT Qwen3 diagnostics", snapshot))
                                    "QWEN3 DIAGNOSTICS COPIED · Review the report before sharing it. Nothing was uploaded."
                                },
                                onFailure = { "DIAGNOSTIC COLLECTION FAILED · " + (it.message ?: "Unknown error") }
                            )
                            busy = false
                        }
                    }
                ) { Text(if (busy) "COLLECTING…" else "COPY QWEN3 DEVICE DIAGNOSTICS") }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = AiPanel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ANDROID SYSTEM VOICE OUTPUT", color = AiText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    "DEADSHOT uses OpenUltron-inspired Android TextToSpeech with the phone's installed offline voice. No separate neural TTS model, ONNX TTS inference, or extra model download is required. Bengali voice availability depends on the offline language data installed on this phone.",
                    color = AiMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
                Text(
                    "To add or change an offline voice, open Android Settings → Text-to-speech output → Preferred engine / Install voice data. DEADSHOT will not silently use a network-required voice.",
                    color = AiMuted,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = AiPanel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("OFFLINE SPEECH RECOGNITION · WHISPER TINY", color = AiText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (asrInstalled) "OFFLINE ASR INSTALLED · BENGALI + ENGLISH"
                    else "BUNDLED IN APK · INSTALLS ON FIRST VOICE ACTIVATION",
                    color = if (asrInstalled) Color(0xFF8ED6B1) else Color(0xFFFFC66D),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Multilingual Whisper Tiny INT8 via sherpa-onnx · about 99 MB · CPU only · automatic language detection. Model weights are bundled in the APK, copied into app-private storage and SHA-256 verified on first Always-Ready Voice activation. No separate model download.",
                    color = AiMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
                Text(
                    if (asrInstalled) "Installed and verified in app-private storage. Bengali and English transcription is local."
                    else "The verified ASR model pack is included in the APK and will install automatically on first voice activation.",
                    color = if (asrInstalled) Color(0xFF8ED6B1) else AiMuted,
                    fontSize = 10.sp
                )
            }
        }

        if (loaded) {
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        val result = runCatchingCancellable { runtime.unloadModel() }
                        operationMessage = result.fold(
                            onSuccess = { "Qwen3 unloaded from RAM. The verified model file remains in app-private storage." },
                            onFailure = { it.message ?: "Could not unload the local model." }
                        )
                        busy = false
                        refresh++
                    }
                }
            ) { Text("UNLOAD MASTER BRAIN FROM RAM") }
        }

        Text("Device RAM: %.2f GB".format(totalRamGb) + " · currently available: " + (availableRamBytes / (1024L * 1024L)) + " MB", color = AiMuted, fontSize = 10.sp)
        Text("Text chat does not load the optional vision projector into RAM. Local image analysis checks and allocates extra vision memory only when requested.", color = AiMuted, fontSize = 10.sp, lineHeight = 14.sp)
        Text("The APK keeps large GGUF weights out of the installer. Qwen3 is downloaded once on owner request, verified, and stored privately. Keep at least 1 GiB of free storage.", color = AiMuted, fontSize = 10.sp, lineHeight = 15.sp)
        Text("CPU is the safe baseline. GPU acceleration stays disabled until validated on the Helio G88 / Mali-G52. Actual performance requires testing on the physical phone.", color = AiMuted, fontSize = 10.sp, lineHeight = 15.sp)
        // Load status and native engine diagnostics are shown in the model card above.
    }
}

@Composable
fun AiSetupScreen(runtime: DeadshotRuntime, onBack: () -> Unit) {
    var apiKey by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var hasKey by remember { mutableStateOf(runtime.configuration.hasApiKey()) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var deepSeekApiKey by remember { mutableStateOf("") }
    var deepSeekStatus by remember { mutableStateOf("") }
    var hasDeepSeekKey by remember { mutableStateOf(runtime.deepSeekConfiguration.hasApiKey()) }
    var testingDeepSeek by remember { mutableStateOf(false) }

    fun runDeepSeekConnectionTest() {
        scope.launch {
            testingDeepSeek = true
            deepSeekStatus = "Testing DeepSeek with a live cloud-only request…"
            try {
                val result = runCatchingCancellable { runtime.testDeepSeekConnection() }
                deepSeekStatus = result.fold(
                    onSuccess = { "DEEPSEEK CONNECTION VERIFIED · " + it.take(160) },
                    onFailure = { "DEEPSEEK CONNECTION FAILED · " + (it.message ?: "Unknown API or network error") }
                )
                hasDeepSeekKey = runtime.deepSeekConfiguration.hasApiKey()
            } finally {
                testingDeepSeek = false
            }
        }
    }

    fun runGeminiConnectionTest() {
        scope.launch {
            testing = true
            status = "Testing Gemini with a real cloud-only request. Local Qwen3 is not used for this test…"
            try {
                val result = runCatchingCancellable { runtime.testGeminiConnection() }
                status = result.fold(
                    onSuccess = { "GEMINI CONNECTION VERIFIED · " + it.take(180) },
                    onFailure = { "GEMINI CONNECTION FAILED · " + (it.message ?: "Unknown API or network error") }
                )
            } finally {
                testing = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF050D1C)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("ONLINE PROVIDER", color = AiText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Qwen3-1.7B is the local conversational Master Brain. Add a Gemini and/or DeepSeek API key to enable optional cloud text assistance; each provider is tested before routing.", color = AiMuted, fontSize = 12.sp)
        Card(colors = CardDefaults.cardColors(containerColor = AiPanel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(
                    if (hasKey) "GEMINI API KEY SAVED ENCRYPTED" else "NO GEMINI API KEY SAVED",
                    color = if (hasKey) Color(0xFF8ED6B1) else Color(0xFFFFC66D),
                    fontSize = 10.sp
                )
                Text(
                    "Add a Google AI Studio API key to enable optional cloud text assistance. DEADSHOT lists the models available to that key, tests a compatible candidate, then caches the verified selection. The key is encrypted with Android Keystore and is never embedded in the APK.",
                    color = AiMuted, fontSize = 12.sp
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (hasKey) "Replace Gemini API key (optional)" else "Gemini API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, capitalization = KeyboardCapitalization.None),
                    singleLine = true
                )
                Text(
                    "Eligible PERSONAL conversation context may be sent to a verified Gemini provider through AUTO fallback. CONFIDENTIAL content always stays on this device; LOCAL_ONLY requests stay on-device.",
                    color = AiMuted,
                    fontSize = 11.sp
                )
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !testing,
                    onClick = {
                        val saved = runCatching { runtime.configure(apiKey) }
                        saved.fold(
                            onSuccess = {
                                hasKey = runtime.configuration.hasApiKey()
                                apiKey = ""
                                status = "API key encrypted on this device. Testing live Gemini access…"
                                runGeminiConnectionTest()
                            },
                            onFailure = {
                                hasKey = runtime.configuration.hasApiKey()
                                status = it.message ?: "Could not save Gemini settings."
                            }
                        )
                    }
                ) { Text(if (testing) "TESTING GEMINI…" else "SAVE & TEST GEMINI CONNECTION") }
                if (hasKey) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !testing,
                        onClick = { runGeminiConnectionTest() }
                    ) { Text(if (testing) "TESTING GEMINI…" else "RETEST GEMINI CONNECTION") }
                    TextButton(onClick = {
                        status = runCatching {
                            runtime.clearProvider()
                            hasKey = runtime.configuration.hasApiKey()
                            apiKey = ""
                            "Gemini API key removed. Qwen3 remains available offline."
                        }.getOrElse { it.message ?: "Could not remove the Gemini API key." }
                    }) { Text("REMOVE SAVED GEMINI API KEY") }
                }
                if (status.isNotBlank()) Text(status, color = AiText, fontSize = 12.sp)
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = AiPanel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(
                    if (hasDeepSeekKey) "DEEPSEEK API KEY SAVED ENCRYPTED" else "DEEPSEEK NOT CONFIGURED",
                    color = if (hasDeepSeekKey) Color(0xFF8ED6B1) else Color(0xFFFFC66D),
                    fontSize = 10.sp
                )
                Text(
                    "Optional DeepSeek-V4.1 Flash provider (model ID: deepseek-flash) using the official Chat Completions API. The encrypted API key is tested live before routing. It supports reasoning, JPEG vision input, built-in public web search/URL reading, and explicit Files API parsing for PDF, Word, PowerPoint, Excel and ebooks (16 MiB mobile cap; 24-hour expiry). Eligible PUBLIC and PERSONAL requests may use it; CONFIDENTIAL data stays local. Image attachments default to local OCR; the owner can explicitly select “Send image to DeepSeek Vision” to send the compressed JPEG through CLOUD_ONLY routing. The screen-share analyzer remains local OCR-only.",
                    color = AiMuted, fontSize = 12.sp
                )
                OutlinedTextField(
                    value = deepSeekApiKey,
                    onValueChange = { deepSeekApiKey = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (hasDeepSeekKey) "Replace DeepSeek API key (optional)" else "DeepSeek API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, capitalization = KeyboardCapitalization.None),
                    singleLine = true
                )
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !testingDeepSeek && deepSeekApiKey.isNotBlank(),
                    onClick = {
                        val saved = runCatching { runtime.configureDeepSeek(deepSeekApiKey) }
                        saved.fold(
                            onSuccess = {
                                deepSeekApiKey = ""
                                hasDeepSeekKey = runtime.deepSeekConfiguration.hasApiKey()
                                runDeepSeekConnectionTest()
                            },
                            onFailure = { deepSeekStatus = it.message ?: "Could not save DeepSeek settings." }
                        )
                    }
                ) { Text(if (testingDeepSeek) "TESTING DEEPSEEK…" else "SAVE & TEST DEEPSEEK") }
                if (hasDeepSeekKey) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !testingDeepSeek,
                        onClick = { runDeepSeekConnectionTest() }
                    ) { Text(if (testingDeepSeek) "TESTING DEEPSEEK…" else "RETEST DEEPSEEK CONNECTION") }
                    TextButton(onClick = {
                        deepSeekStatus = runCatching {
                            runtime.clearDeepSeekProvider()
                            hasDeepSeekKey = false
                            deepSeekApiKey = ""
                            "DeepSeek API key removed."
                        }.getOrElse { it.message ?: "Could not remove the DeepSeek API key." }
                    }) { Text("REMOVE SAVED DEEPSEEK API KEY") }
                }
                Text("Status: " + runtime.deepSeekConnectionStatus.value.name.replace('_', ' '), color = AiMuted, fontSize = 10.sp)
                if (deepSeekStatus.isNotBlank()) Text(deepSeekStatus, color = AiText, fontSize = 12.sp)
            }
        }
        Text("Model access, quotas and pricing depend on the connected provider account. No cloud account is required for local Qwen3 inference.", color = AiMuted, fontSize = 11.sp)
        TextButton(onClick = onBack) { Text("BACK") }
    }
}


/** Screen OCR is PERSONAL device content and must never enter automatic cloud fallback. */
internal fun requestProviderModeForScreenShare(screenShareActive: Boolean): ProviderMode =
    if (screenShareActive) ProviderMode.LOCAL_ONLY else ProviderMode.AUTO
