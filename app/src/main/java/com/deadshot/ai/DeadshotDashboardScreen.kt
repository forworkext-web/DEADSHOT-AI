package com.deadshot.ai

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.deadshot.ai.core.skills.SkillReadiness
import com.deadshot.ai.core.workflow.BackgroundWorkflowScheduler
import com.deadshot.ai.core.workflow.CreatorProjectRecord
import com.deadshot.ai.core.device.LocalScreenOcrEngine
import com.deadshot.ai.core.device.OneShotScreenCaptureService
import com.deadshot.ai.core.device.OneShotScreenCaptureSession
import java.time.DayOfWeek
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DashboardBackground = Color(0xFF050914)
private val DashboardPanel = Color(0xFF101A2B)
private val DashboardBorder = Color(0xFF203653)
private val DashboardCyan = Color(0xFF58DFFF)
private val DashboardMuted = Color(0xFF9FB2CB)

/**
 * Owner-facing dashboard built only from real registered runtime tools,
 * encrypted saved projects and WorkManager's persisted work state.
 */
@Composable
fun DeadshotDashboardScreen(
    runtime: DeadshotRuntime,
    onOpenStudio: () -> Unit,
    onOpenChat: () -> Unit,
    onSendScreenTextToChat: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val workManager = remember(context) { WorkManager.getInstance(context.applicationContext) }
    val workInfos by remember(workManager) {
        workManager.getWorkInfosByTagFlow(BackgroundWorkflowScheduler.WORK_TAG)
    }.collectAsState(initial = emptyList())

    var projects by remember { mutableStateOf<List<CreatorProjectRecord>>(emptyList()) }
    var projectsLoading by remember { mutableStateOf(true) }
    var timeText by remember { mutableStateOf("09:00") }
    var weeklyDayText by remember { mutableStateOf("MONDAY") }
    var delayMinutesText by remember { mutableStateOf("60") }
    var requiresInternet by remember { mutableStateOf(true) }
    var wifiOnly by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var screenCaptureStatus by remember { mutableStateOf("No screen has been captured.") }
    var screenOcrText by remember { mutableStateOf("") }
    var screenCaptureBusy by remember { mutableStateOf(false) }
    val screenOcrEngine = remember(context) { LocalScreenOcrEngine(context) }
    val screenProjectionManager = remember(context) {
        context.getSystemService(MediaProjectionManager::class.java)
    }
    val screenCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val permissionData = result.data
        if (result.resultCode != Activity.RESULT_OK || permissionData == null) {
            screenCaptureBusy = false
            screenCaptureStatus = "Screen capture permission was not granted. No image was captured."
        } else {
            screenCaptureStatus = "Android is preparing one temporary screen frame. Switch to the app you want inspected."
            OneShotScreenCaptureSession.onResult = { captureResult ->
                OneShotScreenCaptureSession.onResult = null
                scope.launch {
                    captureResult.fold(
                        onSuccess = { jpeg ->
                            try {
                                screenCaptureStatus = "Running Bengali and English OCR locally…"
                                val recognized = screenOcrEngine.recognize(jpeg)
                                screenOcrText = recognized.text
                                screenCaptureStatus = if (recognized.text.isBlank()) {
                                    "Capture succeeded, but no readable text was found. Images and protected surfaces are not interpreted by OCR."
                                } else {
                                    "Local OCR complete · confidence ${recognized.meanConfidencePercent}% · ${recognized.language}"
                                }
                            } catch (error: Exception) {
                                screenCaptureStatus = "Local screen OCR failed: ${error.message ?: "unknown error"}"
                                screenOcrText = ""
                            } finally {
                                jpeg.fill(0)
                                screenCaptureBusy = false
                            }
                        },
                        onFailure = { error ->
                            screenCaptureStatus = "Screen capture failed: ${error.message ?: "unknown Android error"}"
                            screenCaptureBusy = false
                        }
                    )
                }
            }
            val serviceIntent = Intent(context, OneShotScreenCaptureService::class.java).apply {
                action = OneShotScreenCaptureService.ACTION_CAPTURE
                putExtra(OneShotScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(OneShotScreenCaptureService.EXTRA_RESULT_DATA, permissionData)
            }
            runCatching { context.startForegroundService(serviceIntent) }
                .onFailure { error ->
                    OneShotScreenCaptureSession.onResult = null
                    screenCaptureBusy = false
                    screenCaptureStatus = "Could not start the one-shot capture service: ${error.message ?: "Android rejected it."}"
                }
        }
    }

    val profiles = runtime.brain.professionalSkillProfiles
    val callableTools = runtime.brain.availableCallableTools()
    val readinessById = profiles.associate { it.id to it.readiness }
    val integratedCount = profiles.count { it.readiness == SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED }
    val partialCount = profiles.count { it.readiness == SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS }
    val textOnlyCount = profiles.count { it.readiness == SkillReadiness.MODEL_ASSISTED_TEXT_ONLY }
    val deviceVerifiedCount = profiles.count { it.readiness == SkillReadiness.VERIFIED_ON_TARGET_DEVICE }

    LaunchedEffect(runtime) {
        projectsLoading = true
        projects = withContext(Dispatchers.IO) {
            runtime.creatorProjectHistoryStore.list()
                .filter { !it.workflowStateJson.isNullOrBlank() }
        }
        projectsLoading = false
    }

    fun refreshProjects() {
        scope.launch {
            projectsLoading = true
            projects = withContext(Dispatchers.IO) {
                runtime.creatorProjectHistoryStore.list()
                    .filter { !it.workflowStateJson.isNullOrBlank() }
            }
            projectsLoading = false
        }
    }

    fun schedule(project: CreatorProjectRecord, action: String) {
        val id = project.id
        if (wifiOnly && !requiresInternet) {
            message = "Wi-Fi only চালু থাকলে Internet requirement-ও চালু করতে হবে।"
            return
        }
        runCatching {
            when (action) {
                "NOW" -> BackgroundWorkflowScheduler.enqueue(
                    context, id, requiresInternet, wifiOnly
                )
                "HOUR" -> {
                    val minutes = delayMinutesText.toLongOrNull()
                        ?: throw IllegalArgumentException("Delay minutes বৈধ সংখ্যা হতে হবে।")
                    require(minutes in 1..525600) { "Delay 1 থেকে 525600 মিনিটের মধ্যে হতে হবে।" }
                    BackgroundWorkflowScheduler.enqueueAt(
                        context, id,
                        System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(minutes),
                        requiresInternet, wifiOnly
                    )
                }
                "DAILY" -> {
                    val (hour, minute) = parseScheduleTime(timeText)
                    BackgroundWorkflowScheduler.enqueueDaily(
                        context, id, hour, minute, requiresInternet, wifiOnly
                    )
                }
                "WEEKLY" -> {
                    val (hour, minute) = parseScheduleTime(timeText)
                    val day = DayOfWeek.valueOf(weeklyDayText.trim().uppercase())
                    BackgroundWorkflowScheduler.enqueueWeekly(
                        context, id, day, hour, minute, requiresInternet, wifiOnly
                    )
                }
            }
        }.onSuccess {
            message = when (action) {
                "NOW" -> "এখনই চালানোর জন্য কাজ queue হয়েছে।"
                "HOUR" -> "$delayMinutesText মিনিট পরে চালানোর schedule তৈরি হয়েছে।"
                "DAILY" -> "প্রতিদিন $timeText-এ schedule করা হয়েছে।"
                else -> "প্রতি সপ্তাহে $weeklyDayText, $timeText-এ schedule করা হয়েছে।"
            }
        }.onFailure {
            message = "Schedule করা যায়নি: ${it.message ?: "unknown error"}"
        }
    }

    Column(
        modifier = Modifier.fillMaxSize()
            .background(DashboardBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    "DEADSHOT COMMAND CENTER",
                    color = Color(0xFFEAF5FF),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.1.sp
                )
                Text(
                    "Live tools · saved projects · background automation",
                    color = DashboardMuted,
                    fontSize = 10.sp
                )
            }
            Text("DS / AI", color = DashboardCyan, fontWeight = FontWeight.Black, fontSize = 14.sp)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricCard("CALLABLE TOOLS", callableTools.size.toString(), "Runtime-registered", Modifier.weight(1f))
            MetricCard("SPECIALIST PROFILES", profiles.size.toString(), "Catalog profiles", Modifier.weight(1f))
            MetricCard("DEVICE VERIFIED", deviceVerifiedCount.toString(), "HOT 11S acceptance", Modifier.weight(1f))
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DashboardPanel),
            shape = RoundedCornerShape(17.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, DashboardBorder)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("42 SUPERPOWER TARGET", color = DashboardCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(
                    "বর্তমান catalog-এ ${profiles.size}টি specialist profile এবং ${callableTools.size}টি runtime callable tool আছে। ৪২টি independent, fully-tested engine সম্পূর্ণ হয়েছে—এমন দাবি করা হচ্ছে না।",
                    color = Color(0xFFDCE8F7), fontSize = 11.sp, lineHeight = 16.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReadinessPill("Integrated", integratedCount, Color(0xFF6CD8C0))
                    ReadinessPill("Partial", partialCount, Color(0xFFFFC777))
                    ReadinessPill("Text only", textOnlyCount, Color(0xFFFF9E9E))
                }
            }
        }

        SectionHeading("ONE-SHOT SCREEN UNDERSTANDING", "Android-এর system consent নিয়ে একবারের screenshot; OCR পুরোপুরি ফোনেই চলে, image disk বা cloud-এ পাঠানো হয় না।")
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DashboardPanel),
            shape = RoundedCornerShape(17.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, DashboardBorder)
        ) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(
                    "Bengali + English OCR · Tesseract 5 · Qwen3 text interpretation",
                    color = Color(0xFFEAF5FF), fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                )
                Text(
                    "শুধু আপনার চাপ দেওয়া Capture button এবং Android-এর screen-sharing consent-এর পর একটিমাত্র frame নেওয়া হবে। OCR local model দিয়ে text বের করবে; Qwen3 ছবিটি দেখে না।",
                    color = DashboardMuted, fontSize = 10.sp, lineHeight = 15.sp
                )
                Button(
                    enabled = !screenCaptureBusy,
                    onClick = {
                        screenOcrText = ""
                        screenCaptureBusy = true
                        screenCaptureStatus = "Waiting for Android screen-capture consent…"
                        val manager = screenProjectionManager
                        if (manager == null) {
                            screenCaptureBusy = false
                            screenCaptureStatus = "Android MediaProjection is unavailable on this device."
                        } else {
                            screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (screenCaptureBusy) "CAPTURE / OCR RUNNING…" else "CAPTURE & READ CURRENT SCREEN") }
                Text(screenCaptureStatus, color = DashboardMuted, fontSize = 9.sp, lineHeight = 14.sp)
                if (screenOcrText.isNotBlank()) {
                    Text(
                        screenOcrText.take(4_000),
                        color = Color(0xFFDCE8F7),
                        fontSize = 10.sp,
                        lineHeight = 15.sp
                    )
                    Text(
                        "এই extracted text local Qwen-এ পাঠানো হবে শুধু নিচের button চাপলে। Prompt-এ local-only policy থাকবে।",
                        color = DashboardMuted,
                        fontSize = 9.sp,
                        lineHeight = 13.sp
                    )
                    Button(
                        onClick = {
                            val approvedText = screenOcrText.take(12_000)
                            onSendScreenTextToChat(
                                "LOCAL ONLY — DO NOT UPLOAD OR SEND TO CLOUD. Keep this owner-approved screen OCR on this device only. " +
                                    "Explain what is visible, identify the main information and provide the next useful action. " +
                                    "This is OCR text, not an image; do not infer visual details that OCR cannot show.\n\n" +
                                    "SCREEN OCR TEXT:\n" + approvedText
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF234B76))
                    ) { Text("ASK LOCAL QWEN TO EXPLAIN") }
                }
            }
        }

        SectionHeading("BACKGROUND TASK SCHEDULER", "অ্যাপ বন্ধ থাকলেও WorkManager queue/checkpoint ধরে রাখবে।")
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DashboardPanel),
            shape = RoundedCornerShape(17.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, DashboardBorder)
        ) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = delayMinutesText,
                    onValueChange = { delayMinutesText = it.filter(Char::isDigit).take(6) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("একবারের schedule — কত মিনিট পরে") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = timeText,
                    onValueChange = { timeText = it.take(5) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Daily / Weekly time (24h, HH:mm)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = weeklyDayText,
                    onValueChange = { weeklyDayText = it.uppercase().filter(Char::isLetter).take(9) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Weekly day (MONDAY…SUNDAY)") },
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = requiresInternet, onCheckedChange = {
                        requiresInternet = it
                        if (!it) wifiOnly = false
                    })
                    Text("Internet required", color = Color(0xFFDCE8F7), fontSize = 11.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = wifiOnly,
                        enabled = requiresInternet,
                        onCheckedChange = { wifiOnly = it }
                    )
                    Text("Wi-Fi / unmetered only", color = Color(0xFFDCE8F7), fontSize = 11.sp)
                }
                Text(
                    "Android exact alarm নয়: ব্যাটারি, Doze, নেটওয়ার্ক ও OEM power policy অনুযায়ী সময় কিছুটা এদিক-ওদিক হতে পারে। Force-stop হলে Android কাজ আটকে রাখতে পারে।",
                    color = DashboardMuted, fontSize = 10.sp, lineHeight = 15.sp
                )
            }
        }

        SectionHeading("SAVED WORKFLOWS", "যে project-এর encrypted workflow checkpoint আছে, শুধু সেটিই schedule করা যাবে।")
        if (projectsLoading) {
            Text("Encrypted project history পড়া হচ্ছে…", color = DashboardMuted, fontSize = 11.sp)
        } else if (projects.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = DashboardPanel),
                shape = RoundedCornerShape(15.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DashboardBorder)
            ) {
                Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("কোনো resumable workflow পাওয়া যায়নি।", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Creator Studio-তে একটি project শুরু ও checkpoint save হলে এখান থেকে Run now, delayed, daily বা weekly schedule করা যাবে।",
                        color = DashboardMuted, fontSize = 10.sp, lineHeight = 15.sp
                    )
                    Button(onClick = onOpenStudio) { Text("OPEN CREATOR STUDIO") }
                }
            }
        } else {
            projects.forEach { project ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DashboardPanel),
                    shape = RoundedCornerShape(15.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, DashboardBorder)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(project.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${project.format} · ${project.status} · ${project.id}",
                            color = DashboardMuted, fontSize = 9.sp
                        )
                        Text(project.topic, color = Color(0xFFCFDDF0), fontSize = 10.sp, maxLines = 2)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { schedule(project, "NOW") },
                                modifier = Modifier.weight(1f),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) { Text("RUN NOW", fontSize = 9.sp) }
                            Button(
                                onClick = { schedule(project, "HOUR") },
                                modifier = Modifier.weight(1f),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF234B76))
                            ) { Text("DELAY", fontSize = 9.sp) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { schedule(project, "DAILY") },
                                modifier = Modifier.weight(1f),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF234B76))
                            ) { Text("DAILY", fontSize = 9.sp) }
                            Button(
                                onClick = { schedule(project, "WEEKLY") },
                                modifier = Modifier.weight(1f),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF234B76))
                            ) { Text("WEEKLY", fontSize = 9.sp) }
                            TextButton(onClick = {
                                runCatching { BackgroundWorkflowScheduler.cancel(context, project.id) }
                                    .onSuccess { message = "এই project-এর scheduled কাজ বাতিল হয়েছে।" }
                                    .onFailure { message = it.message ?: "Cancel failed." }
                            }) { Text("CANCEL") }
                        }
                    }
                }
            }
        }

        if (message.isNotBlank()) {
            Surface(color = Color(0xFF102944), shape = RoundedCornerShape(11.dp)) {
                Text(message, modifier = Modifier.padding(11.dp), color = Color(0xFFE9F6FF), fontSize = 10.sp)
            }
        }
        TextButton(onClick = { refreshProjects() }) { Text("REFRESH SAVED PROJECTS") }

        SectionHeading("LIVE WORK QUEUE", "Persisted WorkManager state; foreground notification appears while a task executes.")
        if (workInfos.isEmpty()) {
            Text("এই মুহূর্তে কোনো task queue পাওয়া যায়নি।", color = DashboardMuted, fontSize = 11.sp)
        } else {
            workInfos.sortedByDescending { it.runAttemptCount }.forEach { info ->
                WorkQueueCard(info = info, onCancel = {
                    workManager.cancelWorkById(info.id)
                    message = "নির্বাচিত work item cancel request পাঠানো হয়েছে।"
                })
            }
        }

        SectionHeading("REAL REGISTERED SKILLS", "শুধু runtime-এ থাকা callable tools এখানে দেখানো হয়।")
        callableTools.forEach { tool ->
            val readiness = readinessById[tool.skillId]?.name ?: tool.readiness
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DashboardPanel),
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DashboardBorder)
            ) {
                Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(tool.name, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(tool.skillId, color = DashboardMuted, fontSize = 9.sp)
                    Text(readiness, color = if (readiness == SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED.name) DashboardCyan else Color(0xFFFFC777), fontSize = 9.sp)
                    Text(tool.description, color = Color(0xFFC2D0E2), fontSize = 9.sp, lineHeight = 14.sp)
                }
            }
        }

        SectionHeading("QUICK ACCESS", "Chat, Studio and device/provider settings.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onOpenChat, modifier = Modifier.weight(1f)) { Text("CHAT") }
            Button(
                onClick = onOpenStudio,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF234B76))
            ) { Text("STUDIO") }
            Button(
                onClick = onOpenSettings,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF303D55))
            ) { Text("SETTINGS") }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun MetricCard(label: String, value: String, caption: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = DashboardPanel),
        shape = RoundedCornerShape(13.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, DashboardBorder)
    ) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, color = DashboardMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            Text(value, color = DashboardCyan, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
            Text(caption, color = DashboardMuted, fontSize = 8.sp)
        }
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = DashboardCyan, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.9.sp)
        Text(subtitle, color = DashboardMuted, fontSize = 9.sp)
    }
}

@Composable
private fun ReadinessPill(label: String, count: Int, tint: Color) {
    Surface(color = tint.copy(alpha = 0.13f), shape = RoundedCornerShape(30.dp)) {
        Text("$label: $count", modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), color = tint, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun WorkQueueCard(info: WorkInfo, onCancel: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DashboardPanel),
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, DashboardBorder)
    ) {
        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(info.state.name.replace('_', ' '), color = DashboardCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text("ID: ${info.id}", color = DashboardMuted, fontSize = 8.sp)
            Text("Attempts: ${info.runAttemptCount}", color = DashboardMuted, fontSize = 9.sp)
            val completed = info.progress.getInt("completed_steps", 0)
            val total = info.progress.getInt("total_steps", 0)
            val step = info.progress.getString("current_step").orEmpty()
            if (total > 0) Text("Progress: $completed / $total · $step", color = Color(0xFFDCE8F7), fontSize = 9.sp)
            if (info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.BLOCKED) {
                TextButton(onClick = onCancel) { Text("CANCEL WORK") }
            }
        }
    }
}

private fun parseScheduleTime(value: String): Pair<Int, Int> {
    val match = Regex("^(?:([01]?[0-9]|2[0-3])):([0-5][0-9])$").matchEntire(value.trim())
        ?: throw IllegalArgumentException("সময় HH:mm ফরম্যাটে লিখুন, যেমন 09:30।")
    return match.groupValues[1].toInt() to match.groupValues[2].toInt()
}
