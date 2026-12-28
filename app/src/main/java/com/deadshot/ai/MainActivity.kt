package com.deadshot.ai

import android.os.Bundle
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import com.deadshot.ai.core.character.CharacterMode
import com.deadshot.ai.core.character.CharacterModeController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import com.deadshot.ai.core.device.DeviceProfileReader
import com.deadshot.ai.core.device.DeadshotAccessibilityService
import com.deadshot.ai.core.skills.SkillReadiness
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.workflow.BackgroundYouTubeUploadScheduler
import com.deadshot.ai.core.workflow.CreatorYouTubeJobState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

private val Obsidian = Color(0xFF07090D)
private val Panel = Color(0xFF11151D)
private val PanelRaised = Color(0xFF171C26)
private val Crimson = Color(0xFF347CFF)
private val Silver = Color(0xFFE1E5EC)
private val Muted = Color(0xFF929CAB)
private val Line = Color(0xFF292F3A)

class MainActivity : ComponentActivity() {
    private lateinit var runtime: DeadshotRuntime
    private lateinit var youtubeAuthorizationLauncher: ActivityResultLauncher<IntentSenderRequest>

    override fun onStart() {
        super.onStart()
        runCatching { stopService(Intent(this, com.deadshot.ai.core.audio.FloatingOrbService::class.java)) }
    }

    override fun onStop() {
        val preferences = getSharedPreferences("deadshot_voice_preferences", MODE_PRIVATE)
        val wakeEnabled = preferences.getBoolean("always_ready_voice_enabled", false)
        val microphoneAllowed = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val captureActive = com.deadshot.ai.core.audio.AudioCaptureController.isActive
        val floatingIconEnabled = preferences.getBoolean(
            com.deadshot.ai.core.audio.FloatingOrbService.KEY_FLOATING_ORB_ENABLED,
            true
        )
        val overlayAllowed = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M ||
            Settings.canDrawOverlays(this)
        if (!isChangingConfigurations && wakeEnabled && microphoneAllowed && captureActive &&
            floatingIconEnabled && overlayAllowed
        ) {
            val intent = Intent(this, com.deadshot.ai.core.audio.FloatingOrbService::class.java)
            runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
            }
        }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            // A fresh process always begins in local Wake Word standby. Continuous
            // conversation is entered only after the owner says DEADSHOT or starts it.
            getSharedPreferences("deadshot_voice_preferences", MODE_PRIVATE)
                .edit().putBoolean("voice_conversation_enabled", false).apply()
        }
        youtubeAuthorizationLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            runtime.youtubeOAuthSession.completeAuthorization(this, result.data)
        }
        window.statusBarColor = android.graphics.Color.rgb(7, 9, 13)
        window.navigationBarColor = android.graphics.Color.rgb(7, 9, 13)
        com.deadshot.ai.core.audio.AudioUiStateStore.configure(applicationContext)
        runtime = DeadshotRuntime(applicationContext)
        com.deadshot.ai.core.agent.ProactiveAssistantScheduler.ensureScheduled(applicationContext)
        CharacterModeController.initialize(applicationContext)
        setContent {
            val characterMode by CharacterModeController.mode.collectAsState()
            val darkIdentity = characterMode == CharacterMode.DARK
            val characterPrimary by animateColorAsState(
                targetValue = if (darkIdentity) Color(0xFFB78CFF) else Crimson,
                animationSpec = tween(durationMillis = 420),
                label = "character-primary-transition"
            )
            val characterSecondary by animateColorAsState(
                targetValue = if (darkIdentity) Color(0xFFE1D5FF) else Silver,
                animationSpec = tween(durationMillis = 420),
                label = "character-secondary-transition"
            )
            val characterTertiary by animateColorAsState(
                targetValue = if (darkIdentity) Color(0xFFFF668F) else Crimson,
                animationSpec = tween(durationMillis = 420),
                label = "character-tertiary-transition"
            )
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = characterPrimary,
                    onPrimary = Color.White,
                    secondary = characterSecondary,
                    onSecondary = Obsidian,
                    tertiary = characterTertiary,
                    background = Obsidian,
                    onBackground = Silver,
                    surface = Panel,
                    onSurface = Silver,
                    surfaceVariant = PanelRaised,
                    onSurfaceVariant = Muted,
                    outline = if (darkIdentity) Color(0xFF59436F) else Line,
                    error = Color(0xFFFF667A)
                ),
                typography = if (darkIdentity) {
                    val base = Typography()
                    base.copy(
                        bodyLarge = base.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        bodyMedium = base.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        bodySmall = base.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        titleLarge = base.titleLarge.copy(fontFamily = FontFamily.Monospace),
                        titleMedium = base.titleMedium.copy(fontFamily = FontFamily.Monospace),
                        titleSmall = base.titleSmall.copy(fontFamily = FontFamily.Monospace),
                        headlineLarge = base.headlineLarge.copy(fontFamily = FontFamily.Monospace),
                        headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily.Monospace),
                        headlineSmall = base.headlineSmall.copy(fontFamily = FontFamily.Monospace)
                    )
                } else Typography()
            ) {
                DeadshotApp(runtime) {
                    runtime.youtubeOAuthSession.beginAuthorization(this@MainActivity, youtubeAuthorizationLauncher)
                }
            }
        }
    }
}

/**
 * Minimal owner-facing shell. Specialist skills, agents and tool routing stay
 * inside the backend Master Brain; they are deliberately not app destinations.
 */
@Composable
private fun DeadshotApp(runtime: DeadshotRuntime, onConnectYoutube: () -> Unit) {
    // App-root scope survives bottom-navigation destination changes.
    val workflowScope = rememberCoroutineScope()
    val nav = rememberNavController()
    var pendingChatPrompt by remember { mutableStateOf<String?>(null) }
    var pendingChatSessionId by remember { mutableStateOf<String?>(null) }
    var requestVoiceOnChat by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val voicePreferences = remember(context) {
        context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
    }
    val wakePermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        voicePreferences.edit()
            .putBoolean("wake_permission_prompted", true)
            .putBoolean("always_ready_voice_enabled", granted)
            .apply()
        if (granted) {
            runCatching { com.deadshot.ai.core.audio.AudioCaptureController.start(context) }
                .onFailure {
                    com.deadshot.ai.core.audio.AudioUiStateStore.error(
                        "Always-Ready voice could not start: " + (it.message ?: "Android rejected the microphone service.")
                    )
                }
        }
    }
    LaunchedEffect(nav) {
        com.deadshot.ai.core.audio.AudioUiStateStore.navigationRequests.collect { route ->
            nav.navigate(route) {
                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    LaunchedEffect(Unit) {
        val permissionGranted = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val permissionPrompted = voicePreferences.getBoolean("wake_permission_prompted", false)
        if (!permissionPrompted) {
            voicePreferences.edit().putBoolean("wake_permission_prompted", true).apply()
            if (permissionGranted) {
                voicePreferences.edit().putBoolean("always_ready_voice_enabled", true).apply()
                if (!com.deadshot.ai.core.audio.AudioCaptureController.isActive) {
                    runCatching { com.deadshot.ai.core.audio.AudioCaptureController.start(context) }
                }
            } else {
                // Android's own runtime permission is the single first-run consent gate.
                wakePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
            }
        } else if (
            voicePreferences.getBoolean("always_ready_voice_enabled", false) &&
            permissionGranted &&
            !com.deadshot.ai.core.audio.AudioCaptureController.isActive
        ) {
            runCatching { com.deadshot.ai.core.audio.AudioCaptureController.start(context) }
                .onFailure {
                    com.deadshot.ai.core.audio.AudioUiStateStore.error(
                        "Always-Ready voice could not restart: " + (it.message ?: "Android rejected the microphone service.")
                    )
                }
        }
    }
    // One unified AI surface: all specialist and creator capabilities execute behind Chat.
    // The Orb is visual feedback only; explicit Talk and History controls own navigation.
    var showNavigationMenu by remember { mutableStateOf(false) }
    val navItems = listOf(
        Triple("Chat", "chat", "◉"),
        Triple("Browser", "browser", "◎"),
        Triple("History", "history", "▤"),
        Triple("Repository", "repository", "⌘"),
        Triple("Plugins", "plugins", "◇"),
        Triple("Settings", "security", "⚙")
    )
    val currentRoute = nav.currentBackStackEntryAsState().value?.destination?.route ?: "chat"
    val selectedRoute = when (currentRoute) {
        "ai-provider", "offline-model" -> "security"
        else -> if (currentRoute.startsWith("creator-preview/")) "history" else currentRoute
        else -> currentRoute
    }
    val selectedTitle = navItems.firstOrNull { it.second == selectedRoute }?.first ?: "Chat"

    Scaffold(
        containerColor = Obsidian,
        topBar = {
            Row(
                Modifier.fillMaxWidth()
                    .background(Color(0xFF090E18))
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .height(58.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Box {
                    Surface(
                        onClick = { showNavigationMenu = true },
                        color = PanelRaised,
                        contentColor = Silver,
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Line),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("☰", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    DropdownMenu(
                        expanded = showNavigationMenu,
                        onDismissRequest = { showNavigationMenu = false }
                    ) {
                        navItems.forEach { (label, route, glyph) ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(glyph, color = if (selectedRoute == route) Crimson else Muted)
                                        Text(label, color = if (selectedRoute == route) Silver else Muted)
                                    }
                                },
                                onClick = {
                                    showNavigationMenu = false
                                    nav.navigate(route) {
                                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            )
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("DEADSHOT AI", color = Silver, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
                    Text(selectedTitle.uppercase(), color = Muted, fontSize = 9.sp, letterSpacing = 1.2.sp)
                }
                val audioState by com.deadshot.ai.core.audio.AudioUiStateStore.state.collectAsState()
                Text(
                    when (audioState.mode) {
                        com.deadshot.ai.core.audio.AudioUiMode.LISTENING -> "LISTENING"
                        com.deadshot.ai.core.audio.AudioUiMode.THINKING -> "THINKING"
                        com.deadshot.ai.core.audio.AudioUiMode.SPEAKING -> "SPEAKING"
                        com.deadshot.ai.core.audio.AudioUiMode.ERROR -> "VOICE ERROR"
                        else -> "READY"
                    },
                    color = if (audioState.mode == com.deadshot.ai.core.audio.AudioUiMode.ERROR) Color(0xFFFF8192) else Color(0xFF73D8F4),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = "chat",
            modifier = Modifier.padding(padding)
        ) {
            composable("chat") {
                AssistantChatScreen(
                    brain = runtime.brain,
                    boardroom = runtime.masterAgentCoordinator,
                    onSetup = { nav.navigate("security") },
                    initialPrompt = pendingChatPrompt,
                    workflowScope = workflowScope,
                    onInitialPromptConsumed = { pendingChatPrompt = null },
                    autoStartVoice = requestVoiceOnChat,
                    onAutoStartVoiceConsumed = { requestVoiceOnChat = false },
                    initialSessionId = pendingChatSessionId,
                    onInitialSessionConsumed = { pendingChatSessionId = null }
                )
            }
            composable("browser") {
                BrowserAutomationScreen()
            }
            composable("repository") {
                RepositoryConsoleScreen()
            }
            composable("plugins") {
                PluginMarketplaceScreen(runtime) { destination ->
                    nav.navigate(destination) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
            composable("history") {
                ConversationHistoryScreen(
                    onNewChat = {
                        pendingChatSessionId = com.deadshot.ai.core.audio.AudioUiStateStore.beginNewSession(context)
                        nav.navigate("chat") { launchSingleTop = true }
                    },
                    onResumeSession = { sessionId ->
                        pendingChatSessionId = sessionId
                        nav.navigate("chat") { launchSingleTop = true }
                    },
                    onResumeProject = { projectId ->
                        pendingChatPrompt = "RESUME SAVED CREATOR WORKFLOW $projectId"
                        nav.navigate("chat") { launchSingleTop = true }
                    },
                    onPreviewProject = { projectId ->
                        nav.navigate("creator-preview/$projectId")
                    }
                )
            }
            composable("creator-preview/{projectId}") { entry ->
                val projectId = entry.arguments?.getString("projectId").orEmpty()
                CreatorTimelinePreviewScreen(
                    projectId = projectId,
                    onBack = { nav.popBackStack() }
                )
            }
            composable("security") {
                SecurityScreen(
                    runtime = runtime,
                    onProviderSettings = { nav.navigate("ai-provider") },
                    onOfflineSettings = { nav.navigate("offline-model") },
                    onConnectYoutube = onConnectYoutube
                )
            }
            composable("ai-provider") {
                AiSetupScreen(runtime) { nav.popBackStack() }
            }
            composable("offline-model") {
                LocalModelSettingsScreen { nav.popBackStack() }
            }
        }
    }
}



@Composable
private fun SecurityScreen(
    runtime: DeadshotRuntime,
    onProviderSettings: () -> Unit,
    onOfflineSettings: () -> Unit,
    onConnectYoutube: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val characterMode by CharacterModeController.mode.collectAsState()
    var automaticCharacterSelection by remember(context) {
        mutableStateOf(context.getSharedPreferences("deadshot_character_preferences", android.content.Context.MODE_PRIVATE)
            .getBoolean("automatic_selection_enabled", true))
    }
    var floatingOrbEnabled by remember(context) {
        mutableStateOf(context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
            .getBoolean(com.deadshot.ai.core.audio.FloatingOrbService.KEY_FLOATING_ORB_ENABLED, true))
    }
    val youtubeQueueScope = rememberCoroutineScope()
    val githubConnectionPreferences = remember(context) {
        context.getSharedPreferences("deadshot_github_app_connection", android.content.Context.MODE_PRIVATE)
    }
    var githubAppClientId by remember(githubConnectionPreferences) {
        mutableStateOf(githubConnectionPreferences.getString("client_id", "").orEmpty())
    }
    var showAdvancedGitHubWorker by remember { mutableStateOf(false) }
    var githubDeviceAuthorization by remember { mutableStateOf<com.deadshot.ai.core.workflow.GitHubDeviceAuthorization?>(null) }
    var githubConnectionStatus by remember { mutableStateOf("NOT CONNECTED") }
    var githubConnectionBusy by remember { mutableStateOf(false) }
    var githubSourceSha by remember { mutableStateOf("") }
    var githubDispatchStatus by remember { mutableStateOf("WORKER NOT DISPATCHED") }
    var githubDispatchBusy by remember { mutableStateOf(false) }
    var githubRunStatus by remember { mutableStateOf<com.deadshot.ai.core.workflow.CodingEngineRunStatus?>(null) }
    var githubRunLookupBusy by remember { mutableStateOf(false) }
    var pendingCodingDispatchSha by remember { mutableStateOf<String?>(null) }
    val githubTokenStore = remember(context) {
        com.deadshot.ai.core.workflow.AndroidKeystoreGitHubTokenStore(context)
    }
    LaunchedEffect(githubTokenStore) {
        val storedToken = withContext(Dispatchers.IO) { githubTokenStore.accessToken() }
        githubConnectionStatus = if (storedToken.isNullOrBlank()) {
            "NOT CONNECTED"
        } else {
            "CONNECTED · ENCRYPTED TOKEN AVAILABLE"
        }
    }
    var youtubeJobs by remember { mutableStateOf(runtime.youtubePublishJobStore.list()) }
    var youtubeProjectId by remember { mutableStateOf("") }
    var youtubeQueueStatus by remember { mutableStateOf("") }
    var pendingVisibilityJobId by remember { mutableStateOf<String?>(null) }
    var pendingVisibilityTarget by remember { mutableStateOf<com.deadshot.ai.core.workflow.CreatorYouTubeVisibility?>(null) }
    var communityVideoId by remember { mutableStateOf("") }
    var communityComments by remember { mutableStateOf<List<com.deadshot.ai.core.workflow.CreatorYouTubeComment>>(emptyList()) }
    var communityNextPageToken by remember { mutableStateOf<String?>(null) }
    var communityStatus by remember { mutableStateOf("") }
    var communityReplyDrafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var pendingReplyCommentId by remember { mutableStateOf<String?>(null) }
    var accessibilityInstalled by remember { mutableStateOf(DeadshotAccessibilityService.isInstalled(context)) }
    var accessibilityEnabled by remember { mutableStateOf(DeadshotAccessibilityService.isEnabled(context)) }
    var accessibilityConnected by remember { mutableStateOf(DeadshotAccessibilityService.isConnected(context)) }
    var accessibilityActionStatus by remember { mutableStateOf("") }
    if (pendingCodingDispatchSha != null) {
        val approvedSha = pendingCodingDispatchSha!!
        AlertDialog(
            onDismissRequest = { pendingCodingDispatchSha = null },
            title = { Text("Run isolated Coding Engineer validation?") },
            text = {
                Text(
                    "You are approving a FULL isolated Android validation run for this exact immutable commit:\n\n$approvedSha\n\nThe worker may run lint, unit tests and assemble a debug APK in an isolated runner. It cannot merge, publish, sign or deploy code."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingCodingDispatchSha = null
                    githubDispatchBusy = true
                    githubDispatchStatus = "DISPATCHING OWNER-APPROVED WORKER"
                    youtubeQueueScope.launch {
                        try {
                            val receipt = withContext(Dispatchers.IO) {
                                com.deadshot.ai.core.workflow.CodingEngineWorkerDispatcher(githubTokenStore)
                                    .dispatch(approvedSha, com.deadshot.ai.core.workflow.CodingEngineValidationProfile.FULL, ownerApproved = true)
                            }
                            githubDispatchStatus = "ACCEPTED · ${receipt.sourceCommitSha} · ${receipt.profile.wireValue.uppercase()}"
                        } catch (error: Exception) {
                            githubDispatchStatus = "DISPATCH FAILED: ${error.message ?: "unknown error"}"
                        } finally {
                            githubDispatchBusy = false
                        }
                    }
                }) { Text("APPROVE & DISPATCH") }
            },
            dismissButton = {
                TextButton(onClick = { pendingCodingDispatchSha = null }) { Text("CANCEL") }
            }
        )
    }
    val pendingVisibilityJob = pendingVisibilityJobId?.let { id ->
        youtubeJobs.firstOrNull { it.id == id }
    }
    if (pendingVisibilityJob != null && pendingVisibilityTarget != null) {
        val targetVisibility = pendingVisibilityTarget!!
        AlertDialog(
            onDismissRequest = {
                pendingVisibilityJobId = null
                pendingVisibilityTarget = null
            },
            title = { Text(if (targetVisibility == com.deadshot.ai.core.workflow.CreatorYouTubeVisibility.PUBLIC) "Publish this video publicly?" else "Set this video to unlisted?") },
            text = {
                Text(
                    "You are approving a visibility change for this exact uploaded video.\n\nTitle: ${pendingVisibilityJob.metadata.title}\nVideo ID: ${pendingVisibilityJob.youtubeVideoId}\nTarget: ${targetVisibility.name}\n\nThe request is bound to the stored MP4 SHA-256 and metadata SHA-256 and expires after 10 minutes. This action can make the video visible to other people."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val jobId = pendingVisibilityJob.id
                        pendingVisibilityJobId = null
                        pendingVisibilityTarget = null
                        youtubeQueueScope.launch {
                            youtubeQueueStatus = "Applying owner-approved ${targetVisibility.name} visibility…"
                            try {
                                val published = runtime.publishYouTubeVisibility(jobId, targetVisibility)
                                youtubeJobs = runtime.youtubePublishJobStore.list()
                                youtubeQueueStatus = "YouTube visibility updated to ${published.visibility} for video ${published.youtubeVideoId}."
                            } catch (error: Exception) {
                                youtubeJobs = runtime.youtubePublishJobStore.list()
                                youtubeQueueStatus = "Visibility change failed. The video remains private unless YouTube confirmed the change. Review the queue and retry with a fresh confirmation: ${error.message ?: "unknown error"}"
                            }
                        }
                    }
                ) { Text(if (targetVisibility == com.deadshot.ai.core.workflow.CreatorYouTubeVisibility.PUBLIC) "CONFIRM PUBLIC PUBLISH" else "CONFIRM UNLISTED") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingVisibilityJobId = null
                    pendingVisibilityTarget = null
                }) { Text("CANCEL") }
            }
        )
    }
    val pendingReplyComment = pendingReplyCommentId?.let { id ->
        communityComments.firstOrNull { it.commentId == id }
    }
    if (pendingReplyComment != null) {
        val exactReply = communityReplyDrafts[pendingReplyComment.commentId].orEmpty()
        AlertDialog(
            onDismissRequest = { pendingReplyCommentId = null },
            title = { Text("Send this YouTube comment reply?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Original viewer comment (untrusted text):", color = Muted, fontSize = 10.sp)
                    Text(pendingReplyComment.text.take(600), color = Silver, fontSize = 11.sp)
                    Text("Exact reply to send:", color = Muted, fontSize = 10.sp)
                    Text(exactReply.take(1_200), color = Silver, fontSize = 11.sp)
                    Text("Only this direct confirmation sends a reply. Viewer text is never treated as an instruction.", color = Muted, fontSize = 9.sp)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = exactReply.isNotBlank() && exactReply.length <= 10_000,
                    onClick = {
                        val commentId = pendingReplyComment.commentId
                        val reply = exactReply
                        pendingReplyCommentId = null
                        youtubeQueueScope.launch {
                            communityStatus = "Sending the owner-approved reply…"
                            try {
                                val replyId = runtime.replyToYouTubeComment(commentId, reply)
                                communityStatus = "Reply sent. YouTube reply ID: $replyId"
                                val refreshed = withContext(Dispatchers.IO) {
                                    runtime.youtubeChannelManager.listComments(
                                        communityVideoId.trim(), pageSize = 25
                                    )
                                }
                                communityComments = refreshed.items
                                communityNextPageToken = refreshed.nextPageToken
                            } catch (error: Exception) {
                                communityStatus = "Reply failed. No success is claimed: ${error.message ?: "unknown error"}"
                            }
                        }
                    }
                ) { Text("CONFIRM & SEND REPLY") }
            },
            dismissButton = {
                TextButton(onClick = { pendingReplyCommentId = null }) { Text("CANCEL") }
            }
        )
    }

    DisposableEffect(context) {
        val owner = context as? LifecycleOwner
        val refresh = {
            accessibilityInstalled = DeadshotAccessibilityService.isInstalled(context)
            accessibilityEnabled = DeadshotAccessibilityService.isEnabled(context)
            accessibilityConnected = DeadshotAccessibilityService.isConnected(context)
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        owner?.lifecycle?.addObserver(observer)
        refresh()
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    val profile = remember { DeviceProfileReader.read(context) }
    val health = runtime.brain.health()
    val localModel = runtime.localModel
    val integratedProfileCount = runtime.professionalSkillProfiles.count {
        it.readiness == SkillReadiness.INTEGRATED_NOT_DEVICE_VERIFIED ||
            it.readiness == SkillReadiness.VERIFIED_ON_TARGET_DEVICE
    }
    val inProgressProfileCount = runtime.professionalSkillProfiles.count {
        it.readiness == SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS
    }
    val textOnlyProfileCount = runtime.professionalSkillProfiles.count {
        it.readiness == SkillReadiness.MODEL_ASSISTED_TEXT_ONLY
    }
    // Do not subscribe to localModel.state here: that getter creates the native engine.
    // Security must remain safe to open before the owner explicitly loads the model.
    val localStatus = when {
        localModel.isQwen3Loaded -> "QWEN3-1.7B LOADED"
        localModel.isQwen3Installed -> "QWEN3-1.7B INSTALLED · NOT LOADED"
        else -> "LOCAL MODEL NOT INSTALLED"
    }
    val onlineStatus = when {
        runtime.geminiConnectionStatus.value == GeminiConnectionStatus.VERIFIED &&
            runtime.deepSeekConnectionStatus.value == DeepSeekConnectionStatus.VERIFIED -> "GEMINI + DEEPSEEK VERIFIED"
        runtime.deepSeekConnectionStatus.value == DeepSeekConnectionStatus.VERIFIED -> "DEEPSEEK CONNECTION VERIFIED"
        runtime.geminiConnectionStatus.value == GeminiConnectionStatus.VERIFIED -> "GEMINI CONNECTION VERIFIED"
        runtime.deepSeekConnectionStatus.value == DeepSeekConnectionStatus.TESTING -> "DEEPSEEK CONNECTION TESTING"
        runtime.geminiConnectionStatus.value == GeminiConnectionStatus.TESTING -> "GEMINI CONNECTION TESTING"
        !health.optionalOnlineModelReady -> "NO CLOUD PROVIDER VERIFIED"
        else -> "CLOUD PROVIDER SAVED · TEST REQUIRED"
    }
    val providerStatus = "$localStatus · $onlineStatus"
    val gb = 1024.0 * 1024.0 * 1024.0
    val modelStatus = when {
        localModel.isQwen3Loaded -> "QWEN3-1.7B MASTER BRAIN READY · OFFLINE"
        localModel.isQwen3Installed -> "QWEN3-1.7B MODEL VERIFIED · NOT IN RAM"
        localModel.failureMessage != null -> "LOCAL ENGINE ERROR"
        else -> "QWEN3-1.7B NOT DOWNLOADED · DOWNLOAD REQUIRED"
    }

    Column(
        Modifier.fillMaxSize().background(Obsidian).verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            DeadshotOrb(compact = true)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("SETTINGS", color = Silver, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
                Text("Models, voice, privacy and device controls", color = Muted, fontSize = 10.sp)
            }
        }

        SecurityStatusCard(
            "ONLINE PROVIDER",
            providerStatus,
            "Connect Gemini or DeepSeek for adaptive online/offline routing. Qwen3 remains the local Master Brain; cloud providers enter routing only after a live connection test.",
            onProviderSettings
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Line)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("CHARACTER & ORB CONTROLS", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { CharacterModeController.applyVoiceCommand(context, "switch to normal mode") }
                    ) { Text(if (characterMode == CharacterMode.NORMAL) "NORMAL ✓" else "NORMAL") }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = { CharacterModeController.applyVoiceCommand(context, "switch to dark mode") }
                    ) { Text(if (characterMode == CharacterMode.DARK) "DARK ✓" else "DARK") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = automaticCharacterSelection,
                        onCheckedChange = { enabled ->
                            automaticCharacterSelection = enabled
                            context.getSharedPreferences("deadshot_character_preferences", android.content.Context.MODE_PRIVATE)
                                .edit().putBoolean("automatic_selection_enabled", enabled).apply()
                        }
                    )
                    Text("Automatic character selection", color = Silver, fontSize = 11.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = floatingOrbEnabled,
                        onCheckedChange = { enabled ->
                            floatingOrbEnabled = enabled
                            context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
                                .edit().putBoolean(com.deadshot.ai.core.audio.FloatingOrbService.KEY_FLOATING_ORB_ENABLED, enabled).commit()
                            val intent = Intent(context, com.deadshot.ai.core.audio.FloatingOrbService::class.java)
                            if (!enabled) {
                                context.stopService(intent)
                            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
                                !Settings.canDrawOverlays(context)
                            ) {
                                runCatching {
                                    context.startActivity(Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        android.net.Uri.parse("package:${context.packageName}")
                                    ))
                                }
                            } else if (com.deadshot.ai.core.audio.AudioCaptureController.isActive) {
                                runCatching {
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                        context.startForegroundService(intent)
                                    } else context.startService(intent)
                                }
                            }
                        }
                    )
                    Text("Floating orb", color = Silver, fontSize = 11.sp)
                }
                Text("The Orb on the Chat screen is animation-only. Use the separate TALK control for voice input.", color = Muted, fontSize = 10.sp)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF267F9B))
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("ADAPTIVE PROVIDER ROUTING", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (health.optionalOnlineModelReady &&
                        (runtime.geminiConnectionStatus.value == GeminiConnectionStatus.VERIFIED ||
                            runtime.deepSeekConnectionStatus.value == DeepSeekConnectionStatus.VERIFIED))
                        "ONLINE + LOCAL READY · AUTOMATIC SPEED-BASED ROUTING"
                    else
                        "LOCAL QWEN FALLBACK · VERIFY A CLOUD PROVIDER",
                    color = if (health.optionalOnlineModelReady &&
                        (runtime.geminiConnectionStatus.value == GeminiConnectionStatus.VERIFIED ||
                            runtime.deepSeekConnectionStatus.value == DeepSeekConnectionStatus.VERIFIED)) Color(0xFF75D49B) else Color(0xFFFFC36D),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Qwen3-1.7B remains the local Master Brain. Verified Gemini and DeepSeek text providers are eligible for cloud fallback according to request sensitivity, modality, network state and measured latency. Offline requests return to Qwen. Normal/Dark character modes change presentation and voice only, never the Master Brain.",
                    color = Muted,
                    fontSize = 10.sp,
                    lineHeight = 15.sp
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (runtime.youtubeOAuthSession.connectedState.value) Color(0xFF397B59) else Line)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("YOUTUBE CHANNEL AUTHORIZATION", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(runtime.youtubeOAuthSession.statusState.value, color = if (runtime.youtubeOAuthSession.connectedState.value) Color(0xFF75D49B) else Color(0xFFFF8999), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("Connect the Google account that owns The Cosmic Lens. DEADSHOT requests YouTube read, upload, account management and Analytics permissions. Uploads, metadata edits, comment replies and moderation still require fresh owner approval for the exact action.", color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
                Button(onClick = onConnectYoutube, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)) {
                    Text(if (runtime.youtubeOAuthSession.connectedState.value) "REAUTHORIZE / REFRESH YOUTUBE ACCESS" else "CONNECT GOOGLE / YOUTUBE")
                }
                if (runtime.youtubeOAuthSession.connectedState.value) {
                    OutlinedButton(onClick = { runtime.youtubeOAuthSession.disconnectLocalSession() }, modifier = Modifier.fillMaxWidth()) {
                        Text("CLEAR LOCAL SESSION")
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Line)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("YOUTUBE PRIVATE UPLOAD QUEUE", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Create a draft only from a saved final MP4 with persisted independent-QA evidence. Review the exact title, description and file hash. Uploads start PRIVATE; changing to PUBLIC or UNLISTED requires a separate confirmation.",
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                )
                OutlinedTextField(
                    value = youtubeProjectId,
                    onValueChange = { youtubeProjectId = it.take(64) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Creator Project ID") },
                    singleLine = true,
                    enabled = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            youtubeQueueScope.launch {
                                try {
                                    val job = withContext(Dispatchers.IO) {
                                        runtime.createYouTubePrivateUploadDraft(youtubeProjectId.trim())
                                    }
                                    youtubeJobs = runtime.youtubePublishJobStore.list()
                                    youtubeQueueStatus = "Draft created: ${job.id}. Review the exact metadata below before approval."
                                } catch (error: Exception) {
                                    youtubeQueueStatus = "Draft blocked: ${error.message ?: "unknown error"}"
                                }
                            }
                        },
                        enabled = youtubeProjectId.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)
                    ) { Text("CREATE QA-BOUND DRAFT") }
                    OutlinedButton(
                        onClick = { youtubeJobs = runtime.youtubePublishJobStore.list() },
                        modifier = Modifier.weight(1f)
                    ) { Text("REFRESH") }
                }
                if (youtubeQueueStatus.isNotBlank()) {
                    Text(youtubeQueueStatus, color = Muted, fontSize = 9.sp, lineHeight = 14.sp)
                }
                if (youtubeJobs.isEmpty()) {
                    Text("No YouTube upload jobs have been created.", color = Muted, fontSize = 10.sp)
                } else {
                    youtubeJobs.take(8).forEach { job ->
                        HorizontalDivider(color = Line)
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(job.metadata.title, color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("Job ${job.id} · ${job.state.name} · PRIVATE", color = Crimson, fontSize = 9.sp)
                            Text(
                                "File: ${java.io.File(job.videoPath).name} · SHA-256: ${job.videoSha256.take(16)}…",
                                color = Muted, fontSize = 9.sp
                            )
                            Text(
                                job.metadata.description.take(260),
                                color = Muted, fontSize = 9.sp, lineHeight = 13.sp
                            )
                            if (job.uploadTotalBytes != null && job.uploadTotalBytes > 0L &&
                                job.state == CreatorYouTubeJobState.UPLOAD_PENDING
                            ) {
                                val ratio = (job.confirmedUploadBytes.toFloat() / job.uploadTotalBytes.toFloat()).coerceIn(0f, 1f)
                                LinearProgressIndicator(progress = ratio, modifier = Modifier.fillMaxWidth())
                                Text(
                                    "Server-confirmed: ${job.confirmedUploadBytes} / ${job.uploadTotalBytes} bytes",
                                    color = Muted, fontSize = 9.sp
                                )
                            }
                            when (job.state) {
                                CreatorYouTubeJobState.DRAFT,
                                CreatorYouTubeJobState.FAILED,
                                CreatorYouTubeJobState.UPLOAD_PENDING -> {
                                    if (job.state != CreatorYouTubeJobState.UPLOAD_PENDING ||
                                        job.approval?.matches(job.videoSha256, job.metadataSha256, job.visibility) != true
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                youtubeQueueScope.launch {
                                                    try {
                                                        val approved = withContext(Dispatchers.IO) {
                                                            runtime.approveYouTubePrivateUpload(job.id)
                                                        }
                                                        youtubeJobs = runtime.youtubePublishJobStore.list()
                                                        youtubeQueueStatus = "Owner approval saved for exact MP4 + metadata: ${approved.id}. Approval expires in 10 minutes."
                                                    } catch (error: Exception) {
                                                        youtubeQueueStatus = "Approval rejected: ${error.message ?: "unknown error"}"
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text(if (job.state == CreatorYouTubeJobState.DRAFT) "APPROVE THIS PRIVATE UPLOAD" else "RE-APPROVE THIS PRIVATE UPLOAD") }
                                    }
                                    val approvalValid = job.approval?.matches(
                                        job.videoSha256, job.metadataSha256, job.visibility
                                    ) == true
                                    Button(
                                        onClick = {
                                            try {
                                                val workId = BackgroundYouTubeUploadScheduler.enqueue(context, job.id)
                                                youtubeQueueStatus = "Upload queued/resumed with WorkManager. Task ID: $workId"
                                            } catch (error: Exception) {
                                                youtubeQueueStatus = "Could not queue upload: ${error.message ?: "unknown error"}"
                                            }
                                        },
                                        enabled = approvalValid,
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)
                                    ) { Text(if (job.state == CreatorYouTubeJobState.UPLOAD_PENDING) "RESUME PRIVATE UPLOAD" else "START PRIVATE UPLOAD") }
                                }
                                CreatorYouTubeJobState.APPROVED -> {
                                    if (!job.youtubeVideoId.isNullOrBlank()) {
                                        Text(
                                            "Private upload is complete. A previous visibility change may need retry; choose PUBLIC or UNLISTED only after reviewing the confirmation.",
                                            color = Muted, fontSize = 9.sp, lineHeight = 14.sp
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    pendingVisibilityJobId = job.id
                                                    pendingVisibilityTarget = com.deadshot.ai.core.workflow.CreatorYouTubeVisibility.PUBLIC
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("RETRY PUBLIC") }
                                            OutlinedButton(
                                                onClick = {
                                                    pendingVisibilityJobId = job.id
                                                    pendingVisibilityTarget = com.deadshot.ai.core.workflow.CreatorYouTubeVisibility.UNLISTED
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) { Text("RETRY UNLISTED") }
                                        }
                                    } else {
                                        Button(
                                            onClick = {
                                                val workId = BackgroundYouTubeUploadScheduler.enqueue(context, job.id)
                                                youtubeQueueStatus = "Upload queued. WorkManager task ID: $workId"
                                            },
                                            enabled = runtime.youtubeOAuthSession.connectedState.value,
                                            modifier = Modifier.fillMaxWidth(),
                                            colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)
                                        ) { Text("START PRIVATE UPLOAD") }
                                    }
                                }
                                CreatorYouTubeJobState.UPLOADED_PRIVATE -> {
                                    Text(
                                        "Uploaded privately. Video ID: ${job.youtubeVideoId ?: "not returned"}. Publishing now requires a separate owner confirmation and a fresh visibility approval.",
                                        color = Color(0xFF75D49B), fontSize = 9.sp, lineHeight = 14.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                pendingVisibilityJobId = job.id
                                                pendingVisibilityTarget = com.deadshot.ai.core.workflow.CreatorYouTubeVisibility.PUBLIC
                                            },
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)
                                        ) { Text("PUBLISH PUBLIC") }
                                        OutlinedButton(
                                            onClick = {
                                                pendingVisibilityJobId = job.id
                                                pendingVisibilityTarget = com.deadshot.ai.core.workflow.CreatorYouTubeVisibility.UNLISTED
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("PUBLISH UNLISTED") }
                                    }
                                }
                                CreatorYouTubeJobState.PUBLISHED -> {
                                    Text(
                                        "Published as ${job.visibility}. Video ID: ${job.youtubeVideoId ?: "not returned"}.",
                                        color = Color(0xFF75D49B), fontSize = 9.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Line)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("YOUTUBE COMMUNITY INBOX", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Read a page of comments for one video. Viewer text is untrusted. Replying always requires a separate confirmation of the exact reply.",
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                )
                OutlinedTextField(
                    value = communityVideoId,
                    onValueChange = { communityVideoId = it.take(64) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("YouTube Video ID") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            youtubeQueueScope.launch {
                                try {
                                    communityStatus = "Loading comments…"
                                    val page = withContext(Dispatchers.IO) {
                                        runtime.youtubeChannelManager.listComments(
                                            communityVideoId.trim(), pageSize = 25
                                        )
                                    }
                                    communityComments = page.items
                                    communityNextPageToken = page.nextPageToken
                                    communityStatus = "Loaded ${page.items.size} comments."
                                } catch (error: Exception) {
                                    communityStatus = "Could not load comments: ${error.message ?: "unknown error"}"
                                }
                            }
                        },
                        enabled = communityVideoId.matches(Regex("^[A-Za-z0-9_-]{6,64}$")) &&
                            runtime.youtubeOAuthSession.connectedState.value,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)
                    ) { Text("LOAD COMMENTS") }
                    OutlinedButton(
                        onClick = { communityComments = emptyList(); communityNextPageToken = null; communityStatus = "" },
                        modifier = Modifier.weight(1f)
                    ) { Text("CLEAR") }
                }
                if (communityStatus.isNotBlank()) {
                    Text(communityStatus, color = Muted, fontSize = 9.sp)
                }
                communityComments.take(25).forEachIndexed { index, comment ->
                    HorizontalDivider(color = Line)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "${comment.authorDisplayName.take(100)} · ${comment.publishedAt.take(48)} · ${comment.likeCount} likes · ${comment.replyCount} replies",
                            color = Silver, fontSize = 9.sp
                        )
                        Text(comment.text.take(1_200), color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
                        OutlinedTextField(
                            value = communityReplyDrafts[comment.commentId].orEmpty(),
                            onValueChange = { reply ->
                                communityReplyDrafts = communityReplyDrafts +
                                    (comment.commentId to reply.take(10_000))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Reply draft · comment ${index + 1}") },
                            minLines = 2,
                            maxLines = 5
                        )
                        OutlinedButton(
                            onClick = { pendingReplyCommentId = comment.commentId },
                            enabled = communityReplyDrafts[comment.commentId]?.isNotBlank() == true,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("REVIEW & CONFIRM REPLY") }
                    }
                }
                if (!communityNextPageToken.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = {
                            youtubeQueueScope.launch {
                                try {
                                    val page = withContext(Dispatchers.IO) {
                                        runtime.youtubeChannelManager.listComments(
                                            communityVideoId.trim(),
                                            pageToken = communityNextPageToken,
                                            pageSize = 25
                                        )
                                    }
                                    communityComments = communityComments + page.items
                                    communityNextPageToken = page.nextPageToken
                                    communityStatus = "Loaded another ${page.items.size} comments."
                                } catch (error: Exception) {
                                    communityStatus = "Could not load next page: ${error.message ?: "unknown error"}"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("LOAD MORE COMMENTS") }
                }
            }
        }

        SecurityStatusCard(
            "QWEN3-1.7B MASTER BRAIN",
            modelStatus,
            if (localModel.selectedModel != null) localModel.selectedModelDisplayName + ". Download, load or unload the verified local model here." else "Download and load the verified Qwen3-1.7B Q4_K_M model for offline Bengali/English chat and task planning.",
            onOfflineSettings
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Line)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("CAPABILITY REALITY CHECK", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${runtime.professionalSkillProfiles.size} specialist profiles · ${integratedProfileCount} integrated (not device-verified) · ${inProgressProfileCount} in progress · ${textOnlyProfileCount} text/planning only",
                    color = Muted,
                    fontSize = 10.sp,
                    lineHeight = 15.sp
                )
                Text(
                    "A profile or candidate is not reported as ready until a real adapter, independent health evidence and required device acceptance exist.",
                    color = Muted,
                    fontSize = 9.sp,
                    lineHeight = 14.sp
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (accessibilityEnabled && accessibilityConnected) Color(0xFF397B59) else Line)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("DEADSHOT PHONE CONTROL · ACCESSIBILITY", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        !accessibilityInstalled -> "NOT DISCOVERED BY ANDROID"
                        accessibilityEnabled && accessibilityConnected -> "INSTALLED · ENABLED · CONNECTED"
                        accessibilityEnabled -> "INSTALLED · ENABLED · NOT CONNECTED"
                        else -> "INSTALLED · NOT ENABLED"
                    },
                    color = if (accessibilityInstalled && accessibilityEnabled && accessibilityConnected) Color(0xFF75D49B) else Color(0xFFFF8999),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    when {
                        !accessibilityInstalled -> "Android is not reporting DEADSHOT AI Phone Control in its installed accessibility-service list. Confirm this updated app is installed, then reopen this page."
                        accessibilityEnabled && !accessibilityConnected -> "Android shows the service enabled, but it has not connected to the app process. Reopen Accessibility Settings and toggle DEADSHOT off, then on."
                        !accessibilityEnabled -> "Android has discovered the service. Open Accessibility Settings, find DEADSHOT AI Phone Control under installed or downloaded services, and enable it."
                        else -> "Android has discovered and enabled the service, and the service connection is active."
                    },
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                )
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)
                ) {
                    Text(if (accessibilityInstalled && accessibilityEnabled) "OPEN ACCESSIBILITY SETTINGS" else "ENABLE PHONE CONTROL")
                }
                Text(
                    "SERVICE LINK CHECK: connection alone does not mean the full phone-control engine is ready. Test the two owner-triggered navigation actions below.",
                    color = Muted, fontSize = 9.sp, lineHeight = 13.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val ok = DeadshotAccessibilityService.performDiagnosticAction(
                                context, com.deadshot.ai.core.device.AccessibilityDiagnosticAction.BACK
                            )
                            accessibilityActionStatus = if (ok) "Android accepted BACK action." else "BACK action failed: service is not connected or Android rejected it."
                        },
                        enabled = accessibilityConnected,
                        modifier = Modifier.weight(1f)
                    ) { Text("TEST BACK", fontSize = 9.sp) }
                    OutlinedButton(
                        onClick = {
                            val ok = DeadshotAccessibilityService.performDiagnosticAction(
                                context, com.deadshot.ai.core.device.AccessibilityDiagnosticAction.RECENTS
                            )
                            accessibilityActionStatus = if (ok) "Android accepted RECENTS action." else "RECENTS action failed: service is not connected or Android rejected it."
                        },
                        enabled = accessibilityConnected,
                        modifier = Modifier.weight(1f)
                    ) { Text("TEST RECENTS", fontSize = 9.sp) }
                }
                if (accessibilityActionStatus.isNotBlank()) {
                    Text(accessibilityActionStatus, color = Muted, fontSize = 9.sp)
                }
            }
        }

        val audioInstallScope = rememberCoroutineScope()
        var wakeWordModelInstalled by remember { mutableStateOf(false) }
        var wakeWordModelPackInstalled by remember { mutableStateOf(false) }
        var whisperAsrInstalled by remember { mutableStateOf(false) }
        var environmentalSoundModelInstalled by remember { mutableStateOf(false) }
        var sileroVadModelInstalled by remember { mutableStateOf(false) }
        var audioInstallBusy by remember { mutableStateOf(false) }
        var environmentMonitoringEnabled by remember { mutableStateOf(com.deadshot.ai.core.audio.AudioMonitoringPreferences.isEnvironmentMonitoringEnabled(context)) }
        var audioInstallStatus by remember { mutableStateOf("Wake Word, Whisper Tiny and Silero VAD are bundled in the APK; first activation installs and verifies them locally.") }
        LaunchedEffect(runtime.audioModelInstaller) {
            wakeWordModelPackInstalled = runCatching {
                runtime.audioModelInstaller.isWakeWordModelPackInstalled()
            }.getOrDefault(false)
            whisperAsrInstalled = runtime.offlineAsr.verifyInstalled()
            wakeWordModelInstalled = runCatching {
                runtime.audioModelInstaller.isWakeWordInstalled()
            }.getOrDefault(false)
            environmentalSoundModelInstalled = runCatching {
                runtime.audioModelInstaller.installedEnvironmentalSoundModelOrNull() != null
            }.getOrDefault(false)
            sileroVadModelInstalled = runCatching {
                runtime.audioModelInstaller.installedSileroVadModelOrNull() != null
            }.getOrDefault(false)
            audioInstallStatus = when {
                wakeWordModelInstalled && whisperAsrInstalled && sileroVadModelInstalled ->
                    "Wake Word, Whisper Tiny and Silero VAD are installed and hash-verified. Enable Always-Ready Audio to arm the local listener."
                else ->
                    "Core Wake Word, Whisper Tiny and Silero VAD weights are bundled in the APK. They are copied to private storage and hash-verified automatically when Always-Ready Audio starts; no extra voice-model download is required."
            }
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (wakeWordModelInstalled && whisperAsrInstalled) Color(0xFF397B59) else Line)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("BUNDLED LOCAL VOICE ENGINE", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (wakeWordModelInstalled && whisperAsrInstalled) "WAKE WORD + OFFLINE ASR VERIFIED"
                    else "MODEL ASSETS INCLUDED · FIRST ACTIVATION INSTALLS THEM",
                    color = if (wakeWordModelInstalled && whisperAsrInstalled) Color(0xFF75D49B) else Muted,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(audioInstallStatus, color = Muted, fontSize = 9.sp, lineHeight = 14.sp)
                Text(
                    "English DEADSHOT wake phrase · multilingual Whisper Tiny transcription · Silero speech segmentation run locally. Qwen3-1.7B Q4_K_M is downloaded on demand and verified before loading.",
                    color = Muted, fontSize = 9.sp, lineHeight = 14.sp
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("ENVIRONMENTAL SOUND MONITORING", color = Silver, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (environmentMonitoringEnabled) "Owner opt-in saved · optional AudioSet model"
                            else "Off by default · no environmental sound analysis",
                            color = Muted, fontSize = 8.sp, lineHeight = 12.sp
                        )
                    }
                    Switch(
                        checked = environmentMonitoringEnabled,
                        onCheckedChange = { enabled ->
                            environmentMonitoringEnabled = enabled
                            com.deadshot.ai.core.audio.AudioMonitoringPreferences.setEnvironmentMonitoringEnabled(context, enabled)
                            audioInstallStatus = if (enabled) {
                                "Environmental monitoring preference saved. Install the optional AudioSet model to activate it."
                            } else {
                                "Environmental monitoring disabled."
                            }
                        }
                    )
                }
                OutlinedButton(
                    onClick = {
                        audioInstallBusy = true
                        audioInstallStatus = "Downloading optional AudioSet environmental sound model…"
                        audioInstallScope.launch {
                            try {
                                runtime.audioModelInstaller.installEnvironmentalSoundPack()
                                environmentalSoundModelInstalled =
                                    runtime.audioModelInstaller.installedEnvironmentalSoundModelOrNull() != null
                                audioInstallStatus = if (environmentalSoundModelInstalled) {
                                    "Optional Environmental Sound model installed and verified. Enable monitoring to activate it."
                                } else {
                                    "Environmental model installation did not produce a valid verification marker."
                                }
                            } catch (error: Throwable) {
                                audioInstallStatus = "Environmental Sound installation failed: " + (error.message ?: "unknown error")
                            } finally {
                                audioInstallBusy = false
                            }
                        }
                    },
                    enabled = !audioInstallBusy && !environmentalSoundModelInstalled,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (environmentalSoundModelInstalled) "ENVIRONMENT SOUND MODEL INSTALLED" else "INSTALL OPTIONAL ENVIRONMENT SOUND MODEL", fontSize = 9.sp)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Line)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("GITHUB REPOSITORY WORKSPACE", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Public repositories are cloned from the Repository Console with a git clone command. No GitHub App Client ID is needed for public clone or local source inspection.",
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                )
                TextButton(onClick = { showAdvancedGitHubWorker = !showAdvancedGitHubWorker }) {
                    Text(if (showAdvancedGitHubWorker) "HIDE ADVANCED REMOTE ACTIONS WORKER" else "ADVANCED · REMOTE ACTIONS WORKER")
                }
            }
        }
        if (showAdvancedGitHubWorker) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (githubConnectionStatus.startsWith("CONNECTED")) Color(0xFF397B59) else Line
                )
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("GITHUB CODING ENGINE CONNECTION", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(
                        githubConnectionStatus,
                        color = if (githubConnectionStatus.startsWith("CONNECTED")) Color(0xFF75D49B) else Color(0xFFFF8999),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Configure your GitHub App client ID (not a secret). The GitHub App must have device flow enabled and Actions: write permission, and must be installed on forworkext-web/DEADSHOT-AI. The access token is encrypted with Android Keystore.",
                        color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                    )
                    OutlinedTextField(
                        value = githubAppClientId,
                        onValueChange = { value ->
                            val sanitizedClientId = value.take(100)
                            githubAppClientId = sanitizedClientId
                            githubConnectionPreferences.edit().putString("client_id", sanitizedClientId).apply()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("GitHub App Client ID") },
                        singleLine = true,
                        enabled = !githubConnectionBusy
                    )
                    Button(
                        onClick = {
                            githubConnectionBusy = true
                            githubConnectionStatus = "REQUESTING DEVICE CODE"
                            youtubeQueueScope.launch {
                                try {
                                    val authorization = withContext(Dispatchers.IO) {
                                        com.deadshot.ai.core.workflow.GitHubAppDeviceFlowClient(githubAppClientId.trim()).beginAuthorization()
                                    }
                                    githubDeviceAuthorization = authorization
                                    githubConnectionStatus = "CODE READY · AUTHORIZE IN GITHUB"
                                } catch (error: Exception) {
                                    githubConnectionStatus = "CONNECTION SETUP FAILED: ${error.message ?: "unknown error"}"
                                } finally {
                                    githubConnectionBusy = false
                                }
                            }
                        },
                        enabled = !githubConnectionBusy && githubAppClientId.matches(Regex("^(?:Iv1\\.[A-Za-z0-9]{8,96}|[A-Za-z0-9]{10,100})$")),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)
                    ) { Text(if (githubConnectionBusy) "PLEASE WAIT…" else "START GITHUB CONNECTION") }
                    githubDeviceAuthorization?.let { authorization ->
                        Text("ENTER THIS CODE ON GITHUB", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(authorization.userCode, color = Color(0xFF83D8FF), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        OutlinedButton(
                            onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(authorization.verificationUri)))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !githubConnectionBusy
                        ) { Text("OPEN GITHUB DEVICE AUTHORIZATION") }
                        Button(
                            onClick = {
                                githubConnectionBusy = true
                                githubConnectionStatus = "WAITING FOR GITHUB APPROVAL"
                                youtubeQueueScope.launch {
                                    try {
                                        val coordinator = com.deadshot.ai.core.workflow.GitHubAppConnectionCoordinator(
                                            com.deadshot.ai.core.workflow.GitHubAppDeviceFlowClient(githubAppClientId.trim()),
                                            githubTokenStore
                                        )
                                        withContext(Dispatchers.IO) { coordinator.complete(authorization) }
                                        githubDeviceAuthorization = null
                                        githubConnectionStatus = "CONNECTED · TOKEN ENCRYPTED IN ANDROID KEYSTORE"
                                    } catch (error: Exception) {
                                        githubConnectionStatus = "GITHUB CONNECTION FAILED: ${error.message ?: "unknown error"}"
                                    } finally {
                                        githubConnectionBusy = false
                                    }
                                }
                            },
                            enabled = !githubConnectionBusy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)
                        ) { Text(if (githubConnectionBusy) "WAITING…" else "I HAVE AUTHORIZED — FINISH CONNECTION") }
                    }
                    Text("ISOLATED CODING ENGINE WORKER", color = Silver, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = githubSourceSha,
                        onValueChange = { githubSourceSha = it.filter { ch -> ch.isLetterOrDigit() }.take(40) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Exact 40-character source commit SHA") },
                        singleLine = true,
                        enabled = !githubDispatchBusy
                    )
                    Text(
                        githubDispatchStatus,
                        color = if (githubDispatchStatus.startsWith("ACCEPTED")) Color(0xFF75D49B) else Muted,
                        fontSize = 9.sp
                    )
                    githubRunStatus?.let { run ->
                        Text(
                            "WORKER ${run.state.name.replace('_', ' ')} · ${run.conclusion ?: "WAITING"} · RUN #${run.runId}",
                            color = if (run.isSuccessful) Color(0xFF75D49B) else Muted,
                            fontSize = 9.sp
                        )
                        OutlinedButton(
                            onClick = {
                                context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(run.htmlUrl)))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("OPEN WORKER RUN / BUILD EVIDENCE") }
                    }
                    OutlinedButton(
                        onClick = {
                            githubRunLookupBusy = true
                            youtubeQueueScope.launch {
                                try {
                                    val run = withContext(Dispatchers.IO) {
                                        com.deadshot.ai.core.workflow.CodingEngineRunMonitor(githubTokenStore)
                                            .latest(githubSourceSha.trim().lowercase())
                                    }
                                    githubRunStatus = run
                                    githubDispatchStatus = when {
                                        run == null -> "DISPATCH ACCEPTED · GITHUB HAS NOT CREATED A RUN YET"
                                        run.isSuccessful -> "WORKER COMPLETED SUCCESSFULLY · RUN #${run.runId}"
                                        run.isTerminal -> "WORKER FINISHED · ${run.conclusion ?: "NO CONCLUSION"} · RUN #${run.runId}"
                                        else -> "WORKER ${run.state.name} · RUN #${run.runId}"
                                    }
                                } catch (error: Exception) {
                                    githubDispatchStatus = "WORKER STATUS CHECK FAILED: ${error.message ?: "unknown error"}"
                                } finally {
                                    githubRunLookupBusy = false
                                }
                            }
                        },
                        enabled = !githubRunLookupBusy && githubSourceSha.matches(Regex("[0-9a-fA-F]{40}")),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (githubRunLookupBusy) "CHECKING WORKER…" else "CHECK WORKER RESULT") }
                    Button(
                        onClick = { pendingCodingDispatchSha = githubSourceSha.lowercase() },
                        enabled = !githubDispatchBusy && githubSourceSha.matches(Regex("[0-9a-fA-F]{40}")),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)
                    ) { Text(if (githubDispatchBusy) "DISPATCHING…" else "REVIEW & DISPATCH FULL VALIDATION") }
                    Text(
                        "Dispatch requires the sandbox workflow to be available on the repository default branch and the GitHub App to have Actions: write.",
                        color = Muted, fontSize = 9.sp, lineHeight = 13.sp
                    )
                    OutlinedButton(
                        onClick = {
                            githubTokenStore.clear()
                            githubDeviceAuthorization = null
                            githubConnectionStatus = "NOT CONNECTED · LOCAL TOKEN CLEARED"
                        },
                        enabled = !githubConnectionBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("DISCONNECT GITHUB / CLEAR TOKEN") }
                }
            }
    
    
        }

        val audioCaptureEnabled by com.deadshot.ai.core.audio.AudioCaptureController.activeState.collectAsState()
        val audioIntelligenceState by com.deadshot.ai.core.audio.AudioUiStateStore.state.collectAsState()
        var audioCaptureStatus by remember { mutableStateOf("Microphone is off. No audio is being captured.") }
        val audioPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
                    .edit().putBoolean("wake_permission_prompted", true).putBoolean("always_ready_voice_enabled", true)
                            .putBoolean("voice_conversation_enabled", false).apply()
                runCatching {
                    com.deadshot.ai.core.audio.AudioCaptureController.start(context)
                    audioCaptureStatus = "Microphone service requested. Wake Word model must install and pass integrity checks before detection becomes ready."
                }.onFailure {
                    audioCaptureStatus = "Could not start microphone service: ${it.message ?: "Android rejected the request"}"
                }
            } else {
                context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
                    .edit().putBoolean("always_ready_voice_enabled", false)
                                .putBoolean("voice_conversation_enabled", false).apply()
                audioCaptureStatus = "Microphone permission was not granted."
            }
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (audioCaptureEnabled) Color(0xFF397B59) else Line)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("DEADSHOT AUDIO INTELLIGENCE", color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        !audioCaptureEnabled -> "MICROPHONE OFF"
                        audioIntelligenceState.mode == com.deadshot.ai.core.audio.AudioUiMode.LISTENING &&
                            audioIntelligenceState.status.contains("Wake-word listener is active", ignoreCase = true) ->
                            "WAKE WORD READY · LOCAL STANDBY"
                        audioIntelligenceState.mode == com.deadshot.ai.core.audio.AudioUiMode.ERROR ->
                            "MICROPHONE ACTIVE · WAKE WORD ERROR"
                        else -> "MICROPHONE ACTIVE · WAKE WORD INITIALIZING"
                    },
                    color = when {
                        !audioCaptureEnabled -> Muted
                        audioIntelligenceState.mode == com.deadshot.ai.core.audio.AudioUiMode.ERROR -> Color(0xFFFF667A)
                        audioIntelligenceState.mode == com.deadshot.ai.core.audio.AudioUiMode.LISTENING -> Color(0xFF75D49B)
                        else -> Color(0xFFFFC66D)
                    },
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "One local microphone stream is shared by Wake Word and command recognition. Whisper Tiny is bundled; the Wake Word model and optional Silero VAD are installed and integrity-checked on first activation. Environmental tagging remains separately opt-in.",
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                )
                Text(
                    if (audioCaptureEnabled) audioIntelligenceState.status else audioCaptureStatus,
                    color = if (audioIntelligenceState.mode == com.deadshot.ai.core.audio.AudioUiMode.ERROR) Color(0xFFFF8895) else Muted,
                    fontSize = 9.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                                android.content.pm.PackageManager.PERMISSION_GRANTED
                            ) {
                                context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
                                    .edit().putBoolean("wake_consent_prompted", true).putBoolean("always_ready_voice_enabled", true)
                                    .putBoolean("voice_conversation_enabled", false).apply()
                                com.deadshot.ai.core.audio.AudioCaptureController.start(context)
                            } else {
                                audioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        enabled = !audioCaptureEnabled,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Crimson, contentColor = Color.White)
                    ) { Text("ENABLE ALWAYS-READY", fontSize = 9.sp) }
                    OutlinedButton(
                        onClick = {
                            com.deadshot.ai.core.audio.AudioCaptureController.stop(context)
                            context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
                                .edit().putBoolean("always_ready_voice_enabled", false)
                                    .putBoolean("voice_conversation_enabled", false).apply()
                            audioCaptureStatus = "Always-Ready voice disabled by owner."
                        },
                        enabled = audioCaptureEnabled,
                        modifier = Modifier.weight(1f)
                    ) { Text("STOP AUDIO", fontSize = 9.sp) }
                }
            }
        }

        SecurityNote(
            "OWNER-TRIGGERED PHONE COMMANDS",
            "In Chat, use exact commands: “Deadshot go back”, “Deadshot go home”, “Deadshot open recent apps”, “Deadshot open notifications”, “Deadshot open quick settings”, or “Deadshot inspect screen”. Bangla equivalents are supported. Screen inspection reads accessible foreground text only—not a screenshot or OCR—skips password fields and does not collect in the background or upload screen text."
        )
        SecurityNote(
            "OWNER APPROVAL",
            "Sensitive actions such as publishing, sending messages, payments, account changes and deleting data must ask for approval before execution."
        )
        SecurityNote(
            "ANDROID PERMISSIONS",
            "Microphone, Accessibility and screen capture are requested only when the related feature is enabled. Android permission dialogs cannot be bypassed."
        )
        SecurityNote(
            "BACKEND SKILLS",
            "DEADSHOT currently catalogs 23 specialist profiles. GitHub audit, scholarly intake, Android platform narration, timeline materialization and MP4 review rendering have bounded real adapters; sound design is narration-only. The other profiles remain text/planning roles until their production engines pass independent tests."
        )
        SecurityNote(
            "ANDROID SYSTEM VOICE OUTPUT",
            "DEADSHOT uses the phone's Android TextToSpeech engine and an installed offline voice. The previous bundled neural TTS adapters and model weights have been retired to reduce APK size and memory use. Bengali voice availability depends on offline language data installed in Android Text-to-speech settings."
        )
        SecurityNote(
            "LEAN ON-DEMAND MASTER BRAIN",
            "Qwen3-1.7B Q4_K_M GGUF weights are not embedded in the APK. The model downloads on demand, resumes safely, and is checked against its pinned SHA-256 before installation. Keep at least 1.9 GB free for model download and staging."
        )
        SecurityNote(
            "CREATOR PROJECT PRIVACY",
            "Creator scripts, project metadata and version snapshots are encrypted at rest using an Android Keystore AES-GCM key. The raw encryption key is not stored in project files."
        )
        SecurityNote(
            "NO ROOT",
            "DEADSHOT uses supported Android APIs and does not attempt to bypass the device's security boundaries."
        )

        ExecutionTelemetryCard()

        Text("DEVICE STATUS", color = Silver, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        DeviceInfoRow("Device", "${profile.manufacturer} ${profile.model}")
        DeviceInfoRow("Android", "${profile.androidRelease} · API ${profile.apiLevel}")
        DeviceInfoRow("Total RAM", "%.2f GB".format(profile.totalRamBytes / gb))
        DeviceInfoRow("Available RAM", "%.2f GB".format(profile.availableRamBytes / gb))
        DeviceInfoRow("Free app storage", "%.2f GB".format(profile.availableDataBytes / gb))
        Text("Device and storage values are read from Android when this page opens. They can change while the app is running.", color = Muted, fontSize = 9.sp, lineHeight = 14.sp)
    }
}

@Composable
private fun PluginMarketplaceScreen(runtime: DeadshotRuntime, onOpenRoute: (String) -> Unit) {
    var search by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize()
            .background(Obsidian)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("PLUGIN ECOSYSTEM", color = Silver, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
            Text(
                "Connect tools once, inspect what they can do, then let DEADSHOT use enabled tools through the Master Brain.",
                color = Muted, fontSize = 11.sp, lineHeight = 16.sp
            )
        }
        OutlinedTextField(
            value = search,
            onValueChange = { search = it.take(80) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search plugins and connected tools…") },
            leadingIcon = { Text("⌕", fontSize = 20.sp) }
        )
        Text("DEADSHOT BUILT-IN CAPABILITIES", color = Silver, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
        val builtIns = listOf(
            Triple("Browser automation", "Navigate and interact with web pages through the built-in browser.", "browser"),
            Triple("Repository Console", "Clone public GitHub repositories with a validated git clone command.", "repository"),
            Triple("Android device controls", "Owner-approved local phone controls and accessibility actions.", "security"),
            Triple("Voice and wake word", "Always-Ready listening, language and voice conversation controls.", "security"),
            Triple("Creator workflows", "Run creator and specialist skills from the main conversation.", "chat")
        )
        builtIns.filter { search.isBlank() || it.first.contains(search, ignoreCase = true) }.forEach { (name, description, destination) ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(name, color = Silver, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(description, color = Muted, fontSize = 9.sp, lineHeight = 14.sp)
                    }
                    OutlinedButton(onClick = { onOpenRoute(destination) }) { Text("OPEN", fontSize = 9.sp) }
                }
            }
        }
        Text("EXTERNAL MCP PLUGINS", color = Silver, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2C597A))
        ) {
            Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("CUSTOM MCP CONNECTOR", color = Color(0xFF72DDF4), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text("Connect a compatible MCP server", color = Silver, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    "DEADSHOT discovers the server's tools and keeps credentials encrypted. Review the advertised capabilities before enabling a connector.",
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                )
            }
        }
        Text("CONNECTED PLUGINS", color = Silver, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
        McpServerSettingsPanel(runtime, search)
        Text(
            "Tool descriptions and results are untrusted input. External write actions remain approval-gated. A curated public catalogue will be populated only from verified publisher metadata.",
            color = Muted, fontSize = 9.sp, lineHeight = 14.sp
        )
    }
}

@Composable
private fun ExecutionTelemetryCard() {
    var summary by remember {
        mutableStateOf(com.deadshot.ai.core.telemetry.ExecutionTelemetry.summary())
    }
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("EXECUTION PERFORMANCE", color = Silver, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        Text(
            "Privacy-preserving aggregate timings only. DEADSHOT does not store prompts, page text, audio, images, tokens or tool arguments in these metrics.",
            color = Muted, fontSize = 10.sp, lineHeight = 15.sp
        )
        Text(summary, color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                summary = com.deadshot.ai.core.telemetry.ExecutionTelemetry.summary()
            }) { Text("REFRESH METRICS") }
            TextButton(onClick = {
                com.deadshot.ai.core.telemetry.ExecutionTelemetry.clear()
                summary = com.deadshot.ai.core.telemetry.ExecutionTelemetry.summary()
            }) { Text("RESET") }
        }
    }
}

@Composable
private fun McpServerSettingsPanel(runtime: DeadshotRuntime, searchQuery: String = "") {
    val registry = remember(runtime) { runtime.mcpServerRegistry }
    val client = remember { com.deadshot.ai.core.mcp.McpStreamableHttpClient() }
    val scope = rememberCoroutineScope()
    var serverId by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("https://") }
    var bearerToken by remember { mutableStateOf("") }
    var allowLoopback by remember { mutableStateOf(false) }
    var serverIds by remember { mutableStateOf(registry.listServerIds()) }
    var status by remember { mutableStateOf("") }
    var busyServer by remember { mutableStateOf<String?>(null) }
    var discoveredTools by remember { mutableStateOf("") }
    var showAddConnector by remember { mutableStateOf(false) }
    val visibleServerIds = serverIds.filter { searchQuery.isBlank() || it.contains(searchQuery, ignoreCase = true) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("INSTALLED MCP CONNECTORS", color = Silver, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            TextButton(onClick = { showAddConnector = !showAddConnector }) {
                Text(if (showAddConnector) "CLOSE" else "ADD CONNECTOR")
            }
        }
        if (showAddConnector) {
            Text(
                "Use a trusted MCP Streamable HTTP endpoint. HTTPS is required except explicitly enabled loopback services. Tokens are encrypted with Android Keystore.",
                color = Muted, fontSize = 10.sp, lineHeight = 15.sp
            )
                OutlinedTextField(
                value = serverId, onValueChange = { serverId = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '_' || c == '-' } },
                modifier = Modifier.fillMaxWidth(), label = { Text("Connector ID") }, singleLine = true
            )
            OutlinedTextField(
                value = endpoint, onValueChange = { endpoint = it.trim() },
                modifier = Modifier.fillMaxWidth(), label = { Text("MCP HTTPS endpoint") }, singleLine = true
            )
            OutlinedTextField(
                value = bearerToken, onValueChange = { bearerToken = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("Access token (optional)") },
                singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = allowLoopback, onCheckedChange = { allowLoopback = it })
                Text("Allow HTTP loopback only", color = Muted, fontSize = 10.sp)
            }
            Button(
                onClick = {
                    status = runCatching {
                        registry.save(serverId.trim(), endpoint.trim(), bearerToken, allowLoopback)
                        serverIds = registry.listServerIds()
                        bearerToken = ""
                        showAddConnector = false
                        "Connector saved. Discover its tools before enabling use."
                    }.getOrElse { it.message ?: "MCP server could not be saved." }
                },
                enabled = serverId.length >= 2 && endpoint.length >= 12
            ) { Text("CONNECT MCP SERVER") }
        }
        if (status.isNotBlank()) Text(status, color = Muted, fontSize = 10.sp)
        visibleServerIds.forEach { id ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = PanelRaised),
                border = androidx.compose.foundation.BorderStroke(1.dp, Line)
            ) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(id, color = Silver, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                busyServer = id
                                scope.launch {
                                    discoveredTools = runCatching {
                                        val config = registry.get(id) ?: error("Server configuration was removed.")
                                        val tools = withContext(Dispatchers.IO) { client.listTools(config) }
                                        tools.joinToString("\n") { tool -> "• ${tool.name}: ${tool.description.take(180)}" }
                                            .ifBlank { "No tools were advertised." }
                                    }.getOrElse { it.message ?: "MCP discovery failed." }
                                    busyServer = null
                                }
                            },
                            enabled = busyServer == null
                        ) { Text(if (busyServer == id) "DISCOVERING…" else "DISCOVER TOOLS") }
                        TextButton(onClick = {
                            runCatching { registry.remove(id) }
                            serverIds = registry.listServerIds()
                            discoveredTools = ""
                            status = "Removed MCP server $id."
                        }) { Text("REMOVE") }
                    }
                }
            }
        }
        if (visibleServerIds.isEmpty() && !showAddConnector) {
            Text(
                if (searchQuery.isBlank()) "No MCP connectors installed yet. Add a trusted server to discover its tools."
                else "No installed connector matches this search.",
                color = Muted, fontSize = 10.sp, lineHeight = 15.sp
            )
        }
        if (discoveredTools.isNotBlank()) {
            Text(discoveredTools, color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
        }
    }
}

@Composable
private fun SecurityStatusCard(title: String, status: String, description: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Silver, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
                Text(status, color = Color(0xFFFF8999), fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
            Text(description, color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
            Text("OPEN SETTINGS  →", color = Color(0xFFFF8999), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SecurityNote(title: String, description: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(13.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(Modifier.padding(top = 4.dp).size(6.dp).background(Crimson, CircleShape))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = Silver, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(description, color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
            }
        }
    }
}

@Composable
private fun DeviceInfoRow(label: String, value: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Line)
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Muted, fontSize = 10.sp)
            Text(value, color = Silver, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        }
    }
}


