package com.deadshot.ai

import android.content.Context
import android.app.Activity
import android.content.ContextWrapper
import android.net.Uri
import androidx.compose.foundation.background
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.deadshot.ai.core.skills.SkillReadiness
import com.deadshot.ai.core.workflow.BackgroundWorkflowScheduler
import com.deadshot.ai.core.workflow.CreatorProjectRecord
import com.deadshot.ai.core.workflow.CreatorYouTubePublishJob
import com.deadshot.ai.core.workflow.CreatorYouTubeJobState
import com.deadshot.ai.core.workflow.CreatorYouTubeVisibility
import com.deadshot.ai.core.workflow.CreatorYouTubeChannelActionApproval
import com.deadshot.ai.core.workflow.CreatorYouTubeActionKind
import com.deadshot.ai.core.workflow.BackgroundYouTubeUploadScheduler
import java.time.DayOfWeek
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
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
    var publishJobs by remember { mutableStateOf<List<CreatorYouTubePublishJob>>(emptyList()) }
    var timeText by remember { mutableStateOf("09:00") }
    var weeklyDayText by remember { mutableStateOf("MONDAY") }
    var delayMinutesText by remember { mutableStateOf("60") }
    var requiresInternet by remember { mutableStateOf(true) }
    var wifiOnly by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val profiles = runtime.brain.professionalSkillProfiles
    val callableTools = runtime.brain.availableCallableTools()
    val readinessById = profiles.associate { it.id to it.readiness }
    val integratedCount = profiles.count { it.readiness == SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED }
    val partialCount = profiles.count { it.readiness == SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS }
    val textOnlyCount = profiles.count { it.readiness == SkillReadiness.MODEL_ASSISTED_TEXT_ONLY }
    val deviceVerifiedCount = profiles.count { it.readiness == SkillReadiness.VERIFIED_ON_TARGET_DEVICE }

    LaunchedEffect(runtime) {
        publishJobs = runtime.youtubePublishJobStore.listAll()
        projectsLoading = true
        projects = withContext(Dispatchers.IO) {
            runtime.creatorProjectHistoryStore.list()
                .filter { !it.workflowStateJson.isNullOrBlank() }
        }
        projectsLoading = false
    }

    fun refreshPublishJobs() { publishJobs = runtime.youtubePublishJobStore.listAll() }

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

        SectionHeading("YOUTUBE PUBLISH CONSOLE", "প্রতিটি final video আলাদা draft, editable metadata, preview approval এবং resumable upload।")
        val youtubeConnected by runtime.youtubeOAuthSession.connectedState
        val youtubeStatus by runtime.youtubeOAuthSession.statusState
        val activityResultLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            val host = context.findActivity()
            val connected = host?.let { runtime.youtubeOAuthSession.completeAuthorization(it, result.data) } ?: false
            message = if (connected) "YouTube account connected." else "YouTube connection was not completed."
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = DashboardPanel),
            shape = RoundedCornerShape(17.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, DashboardBorder)
        ) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Google / YouTube: $youtubeStatus", color = if (youtubeConnected) DashboardCyan else DashboardMuted, fontSize = 10.sp)
                Button(
                    onClick = {
                        val host = context.findActivity()
                        if (host == null) message = "Google authorization needs an Android Activity."
                        else runtime.youtubeOAuthSession.beginAuthorization(host, activityResultLauncher)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (youtubeConnected) "RECONNECT YOUTUBE" else "CONNECT YOUTUBE ACCOUNT") }
                Text(
                    "Upload starts as PRIVATE. Title/description edits invalidate previous approval. UNLISTED or PUBLIC visibility is a separate owner action after upload.",
                    color = DashboardMuted, fontSize = 9.sp, lineHeight = 14.sp
                )
            }
        }
        if (projects.isNotEmpty()) {
            projects.forEach { project ->
                Button(
                    onClick = {
                        runCatching { runtime.createYouTubePrivateUploadDraft(project.id) }
                            .onSuccess { refreshPublishJobs(); message = "Private upload draft created for ${project.title}." }
                            .onFailure { message = "Draft not ready: ${it.message}" }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF234B76))
                ) { Text("CREATE YOUTUBE DRAFT · ${project.title.take(32)}") }
            }
        }
        if (publishJobs.isEmpty()) {
            Text("এখনো কোনো YouTube upload draft নেই। Owner-approved final export থাকলে project থেকে draft তৈরি করুন।", color = DashboardMuted, fontSize = 10.sp)
        } else {
            publishJobs.forEach { job ->
                YouTubePublishDraftCard(
                    job = job,
                    onSave = { title, description ->
                        runCatching {
                            runtime.youtubePublishJobStore.updateDraftMetadata(
                                job.id, job.metadata.copy(title = title, description = description)
                            )
                        }.onSuccess { refreshPublishJobs(); message = "Metadata draft saved; approval reset." }
                            .onFailure { message = "Metadata save failed: ${it.message}" }
                    },
                    onApproveUpload = { title, description ->
                        runCatching {
                            check(youtubeConnected) { "Connect YouTube before uploading." }
                            runtime.youtubePublishJobStore.updateDraftMetadata(
                                job.id, job.metadata.copy(title = title, description = description)
                            )
                            runtime.approveYouTubePrivateUpload(job.id)
                            BackgroundYouTubeUploadScheduler.enqueue(context, job.id)
                        }.onSuccess { refreshPublishJobs(); message = "Owner-approved PRIVATE upload queued." }
                            .onFailure { message = "Upload was not queued: ${it.message}" }
                    },
                    onPublish = { visibility ->
                        scope.launch {
                            runCatching { runtime.publishYouTubeVisibility(job.id, visibility) }
                                .onSuccess { refreshPublishJobs(); message = "YouTube visibility updated to $visibility." }
                                .onFailure { message = "Visibility update failed: ${it.message}" }
                        }
                    },
                    onUploadThumbnail = { uri ->
                        scope.launch {
                            runCatching {
                                check(youtubeConnected) { "Connect YouTube before uploading a thumbnail." }
                                val thumbnail = withContext(Dispatchers.IO) {
                                    val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                                    val extension = when (mime) {
                                        "image/png" -> "png"
                                        "image/jpeg", "image/jpg" -> "jpg"
                                        else -> throw IllegalArgumentException("Choose a PNG or JPEG thumbnail.")
                                    }
                                    val root = runtime.creatorProjectsRootDirectory.canonicalFile
                                    val folder = File(root, "${job.projectId}/youtube-thumbnails").canonicalFile
                                    require(folder.toPath().startsWith(root.toPath()) && folder != root)
                                    if (!folder.exists() && !folder.mkdirs()) error("Cannot create private thumbnail folder.")
                                    val target = File(folder, "youtube-thumbnail-${System.currentTimeMillis()}.$extension")
                                    context.contentResolver.openInputStream(uri)?.use { input ->
                                        FileOutputStream(target).use { output ->
                                            val buffer = ByteArray(16 * 1024)
                                            var total = 0L
                                            while (true) {
                                                val count = input.read(buffer)
                                                if (count < 0) break
                                                total += count
                                                require(total <= 2_000_000L) { "Thumbnail exceeds YouTube's 2 MB upload limit." }
                                                output.write(buffer, 0, count)
                                            }
                                            output.fd.sync()
                                        }
                                    } ?: error("Cannot read the selected thumbnail.")
                                    require(target.length() > 0L)
                                    val header = ByteArray(8)
                                    val headerCount = target.inputStream().use { it.read(header) }
                                    val valid = if (extension == "png") {
                                        headerCount == 8 && header.contentEquals(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a))
                                    } else {
                                        headerCount >= 3 && header[0] == 0xff.toByte() && header[1] == 0xd8.toByte() && header[2] == 0xff.toByte()
                                    }
                                    require(valid) { "Selected thumbnail bytes do not match the image type." }
                                    target
                                }
                                val videoId = job.youtubeVideoId ?: error("Private YouTube upload is not complete.")
                                val digest = thumbnail.sha256File()
                                val payload = "thumbnail:$videoId:$digest".sha256Text()
                                val now = System.currentTimeMillis()
                                runtime.youtubeChannelManager.uploadThumbnail(
                                    videoId, thumbnail,
                                    CreatorYouTubeChannelActionApproval(
                                        action = CreatorYouTubeActionKind.UPLOAD_THUMBNAIL,
                                        resourceId = videoId,
                                        payloadSha256 = payload,
                                        approvedAtEpochMillis = now,
                                        expiresAtEpochMillis = now + 10L * 60L * 1000L,
                                        ownerConfirmed = true
                                    )
                                )
                            }.onSuccess { message = "Thumbnail uploaded to the selected YouTube video." }
                                .onFailure { message = "Thumbnail upload failed: ${it.message}" }
                        }
                    }
                )
            }
        }
        TextButton(onClick = { refreshPublishJobs() }) { Text("REFRESH YOUTUBE JOBS") }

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
private fun YouTubePublishDraftCard(
    job: CreatorYouTubePublishJob,
    onSave: (String, String) -> Unit,
    onApproveUpload: (String, String) -> Unit,
    onPublish: (CreatorYouTubeVisibility) -> Unit,
    onUploadThumbnail: (Uri) -> Unit
) {
    var title by remember(job.id, job.metadataSha256) { mutableStateOf(job.metadata.title) }
    var description by remember(job.id, job.metadataSha256) { mutableStateOf(job.metadata.description) }
    val thumbnailPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onUploadThumbnail(uri)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DashboardPanel),
        shape = RoundedCornerShape(15.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, DashboardBorder)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            AndroidView(
                factory = { viewContext ->
                    android.widget.VideoView(viewContext).apply {
                        setVideoPath(job.videoPath)
                        setOnPreparedListener { player ->
                            player.isLooping = true
                            start()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(190.dp)
            )
            Text(job.metadata.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text("Job: ${job.id} · ${job.state} · ${job.visibility}", color = DashboardMuted, fontSize = 9.sp)
            Text("Video SHA-256: ${job.videoSha256.take(16)}…", color = DashboardMuted, fontSize = 8.sp)
            if (job.state == CreatorYouTubeJobState.DRAFT) {
                OutlinedTextField(value = title, onValueChange = { title = it.take(100) },
                    modifier = Modifier.fillMaxWidth(), label = { Text("YouTube title (max 100)") })
                OutlinedTextField(value = description, onValueChange = { description = it.take(5_000) },
                    modifier = Modifier.fillMaxWidth(), label = { Text("YouTube description") }, minLines = 4)
                Text("Tags: ${job.metadata.tags.joinToString(", ")}", color = DashboardMuted, fontSize = 8.sp)
                Text("Thumbnail: ${job.metadata.thumbnailPath ?: "No thumbnail selected"}", color = DashboardMuted, fontSize = 8.sp)
                Button(onClick = { onSave(title, description) }, modifier = Modifier.fillMaxWidth()) { Text("SAVE METADATA") }
                Button(onClick = { onApproveUpload(title, description) }, modifier = Modifier.fillMaxWidth(),
                    enabled = title.isNotBlank() && description.isNotBlank()) {
                    Text("APPROVE & UPLOAD PRIVATE")
                }
            } else {
                Text("Title: ${job.metadata.title}", color = Color(0xFFDCE8F7), fontSize = 10.sp)
                if (!job.youtubeVideoId.isNullOrBlank()) {
                    Text("https://youtu.be/${job.youtubeVideoId}", color = DashboardCyan, fontSize = 10.sp)
                }
                if (job.state == CreatorYouTubeJobState.UPLOADED_PRIVATE) {
                    Text("Private upload complete. Select a thumbnail and choose a separate visibility action:", color = DashboardMuted, fontSize = 9.sp)
                    Button(onClick = { thumbnailPicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                        Text("SELECT & UPLOAD THUMBNAIL")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { onPublish(CreatorYouTubeVisibility.UNLISTED) }, modifier = Modifier.weight(1f)) { Text("UNLISTED") }
                        Button(onClick = { onPublish(CreatorYouTubeVisibility.PUBLIC) }, modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8A3B43))) { Text("PUBLIC") }
                    }
                }
                if (!job.lastError.isNullOrBlank()) Text(job.lastError, color = Color(0xFFFF9E9E), fontSize = 9.sp)
            }
        }
    }
}

private fun File.sha256File(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().buffered().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun String.sha256Text(): String = MessageDigest.getInstance("SHA-256")
    .digest(toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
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
