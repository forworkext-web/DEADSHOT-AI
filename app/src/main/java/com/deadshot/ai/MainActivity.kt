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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import com.deadshot.ai.core.device.DeviceProfileReader
import com.deadshot.ai.core.device.DeadshotAccessibilityService
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.workflow.TopicIdea
import com.deadshot.ai.core.workflow.TopicIdeaParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val Obsidian = Color(0xFF07090D)
private val Panel = Color(0xFF11151D)
private val PanelRaised = Color(0xFF171C26)
private val Crimson = Color(0xFF347CFF)
private val Silver = Color(0xFFE1E5EC)
private val Muted = Color(0xFF929CAB)
private val Line = Color(0xFF292F3A)

private val COSMIC_LENS_CHANNEL_MEMORY = """
    The Cosmic Lens is an educational science documentary channel for global English-speaking general viewers and students.
    Content pillars: space, astronomy, planetary science, Earth science, physics, scientific history and evidence-led mysteries.
    Default language: English (en-US). Tone: balanced, curious, cinematic, authoritative but accessible, with a strong question-led hook and clear narrative payoff.
    Visual identity: hybrid cinematic visuals, meaningful scene-specific motion, diagrams and animations, advanced kinetic typography; every meaningful narration unit must map to a relevant visual; never use a static-image slideshow.
    Video cap: 2560x1440 (2K QHD), never 4K. Originality, source transparency, factual accuracy and monetization-safe educational presentation are mandatory; never invent trends, citations or metrics and never copy competitor designs.
    Fixed narrator character: The Cosmic Lens Narrator. Use one consistent primary voice identity across all chapters and projects, with warm, calm, confident, articulate, intelligent documentary delivery and measured pacing. A second voice is rare and allowed only for a justified expert quote, dialogue or dramatic contrast.
""".trimIndent()

class MainActivity : ComponentActivity() {
    private lateinit var runtime: DeadshotRuntime
    private lateinit var youtubeAuthorizationLauncher: ActivityResultLauncher<IntentSenderRequest>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        youtubeAuthorizationLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            runtime.youtubeOAuthSession.completeAuthorization(this, result.data)
        }
        window.statusBarColor = android.graphics.Color.rgb(7, 9, 13)
        window.navigationBarColor = android.graphics.Color.rgb(7, 9, 13)
        runtime = DeadshotRuntime(applicationContext)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Crimson,
                    onPrimary = Color.White,
                    secondary = Silver,
                    onSecondary = Obsidian,
                    tertiary = Crimson,
                    background = Obsidian,
                    onBackground = Silver,
                    surface = Panel,
                    onSurface = Silver,
                    surfaceVariant = PanelRaised,
                    onSurfaceVariant = Muted,
                    outline = Line,
                    error = Color(0xFFFF667A)
                )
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
    var studioPrompt by remember { mutableStateOf<String?>(null) }
    var requestVoiceOnChat by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val voicePreferences = remember(context) {
        context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
    }
    var showWakeConsent by remember {
        mutableStateOf(!voicePreferences.getBoolean("wake_consent_prompted", false))
    }
    val wakePermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        voicePreferences.edit()
            .putBoolean("wake_consent_prompted", true)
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
        showWakeConsent = false
    }
    LaunchedEffect(Unit) {
        if (voicePreferences.getBoolean("always_ready_voice_enabled", false) &&
            context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !com.deadshot.ai.core.audio.AudioCaptureController.isActive
        ) {
            runCatching { com.deadshot.ai.core.audio.AudioCaptureController.start(context) }
        }
    }
    if (showWakeConsent) {
        AlertDialog(
            onDismissRequest = {
                voicePreferences.edit().putBoolean("wake_consent_prompted", true).apply()
                showWakeConsent = false
            },
            title = { Text("Enable Always-Ready Wake Word?") },
            text = {
                Text(
                    "DEADSHOT can keep one Android microphone foreground service active and listen locally for the English wake phrase “Deadshot”. Raw audio is not uploaded or saved. Android will show an ongoing microphone notification, and you can stop listening at any time."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        voicePreferences.edit()
                            .putBoolean("wake_consent_prompted", true)
                            .putBoolean("always_ready_voice_enabled", true)
                            .apply()
                        runCatching { com.deadshot.ai.core.audio.AudioCaptureController.start(context) }
                        showWakeConsent = false
                    } else {
                        wakePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                    }
                }) { Text("ENABLE") }
            },
            dismissButton = {
                TextButton(onClick = {
                    voicePreferences.edit()
                        .putBoolean("wake_consent_prompted", true)
                        .putBoolean("always_ready_voice_enabled", false)
                        .apply()
                    showWakeConsent = false
                }) { Text("NOT NOW") }
            }
        )
    }
    val navItems = listOf(
        Triple("Home", "home", "⌂"),
        Triple("History", "history", "▤"),
        Triple("Security", "security", "◇")
    )
    val currentRoute = nav.currentBackStackEntryAsState().value?.destination?.route ?: "home"
    val selectedRoute = when (currentRoute) {
        "ai-provider", "offline-model" -> "security"
        "chat" -> "home"
        else -> currentRoute
    }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFF07101F),
                drawerContentColor = Color(0xFFE1E5EC)
            ) {
                Text("DEADSHOT AI", modifier = Modifier.padding(start = 22.dp, top = 28.dp, bottom = 20.dp),
                    color = Color(0xFF55DFFF), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                navItems.forEach { (label, route, glyph) ->
                    NavigationDrawerItem(
                        label = { Text(label) },
                        icon = { Text(glyph, fontSize = 20.sp) },
                        selected = selectedRoute == route,
                        onClick = {
                            workflowScope.launch {
                                drawerState.close()
                                nav.navigate(route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = Color(0xFF102D50),
                            selectedTextColor = Color(0xFF55DFFF),
                            selectedIconColor = Color(0xFF55DFFF),
                            unselectedTextColor = Color(0xFFE1E5EC),
                            unselectedIconColor = Color(0xFF9AAAC0)
                        )
                    )
                }
            }
        }
    ) {
        Scaffold(
            containerColor = Obsidian,
            topBar = {
                Surface(color = Color(0xFF050C18), shadowElevation = 5.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
                            .height(58.dp).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { workflowScope.launch { drawerState.open() } }) {
                            Text("☰", color = Color(0xFF55DFFF), fontSize = 25.sp)
                        }
                        Text("DEADSHOT AI", color = Silver, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        ) { padding ->
        NavHost(
            navController = nav,
            startDestination = "home",
            modifier = Modifier.padding(padding)
        ) {
            composable("home") {
                DeadshotHomeScreen(
                    runtime = runtime,
                    onTalk = { requestVoiceOnChat = true; nav.navigate("chat") },
                    onSettings = { nav.navigate("security") },
                    onProviderSettings = { nav.navigate("ai-provider") },
                    onModelSettings = { nav.navigate("offline-model") }
                )
            }
            composable("chat") {
                AssistantChatScreen(
                    brain = runtime.brain,
                    boardroom = runtime.masterAgentCoordinator,
                    onSetup = { nav.navigate("security") },
                    initialPrompt = studioPrompt,
                    workflowScope = workflowScope,
                    onInitialPromptConsumed = { studioPrompt = null },
                    autoStartVoice = requestVoiceOnChat,
                    onAutoStartVoiceConsumed = { requestVoiceOnChat = false }
                )
            }
            composable("history") {
                ConversationHistoryScreen(
                    onResumeProject = { projectId ->
                        studioPrompt = "RESUME SAVED CREATOR WORKFLOW $projectId"
                        nav.navigate("chat") { launchSingleTop = true }
                    },
                    onPreviewProject = { projectId ->
                        nav.navigate("creator-preview/$projectId")
                    }
                )
            }
            composable("research-evidence") {
                CreatorResearchEvidenceScreen(onBack = { nav.popBackStack() })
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
}

@Composable
private fun SecurityScreen(
    runtime: DeadshotRuntime,
    onProviderSettings: () -> Unit,
    onOfflineSettings: () -> Unit,
    onConnectYoutube: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var accessibilityInstalled by remember { mutableStateOf(DeadshotAccessibilityService.isInstalled(context)) }
    var accessibilityEnabled by remember { mutableStateOf(DeadshotAccessibilityService.isEnabled(context)) }
    var accessibilityConnected by remember { mutableStateOf(DeadshotAccessibilityService.isConnected(context)) }
    var accessibilityActionStatus by remember { mutableStateOf("") }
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
    val providerStatus = when {
        health.localModelReady && health.optionalOnlineModelReady -> "QWEN LOCAL + QWEN CLOUD ONLINE READY"
        health.optionalOnlineModelReady -> "QWEN CLOUD ONLINE READY"
        health.localModelReady -> "QWEN LOCAL READY · QWEN CLOUD NOT CONNECTED"
        else -> "NO MODEL READY · CONFIGURE OR LOAD A MODEL"
    }
    val localModel = runtime.localModel
    val localEngineState by localModel.state.collectAsState()
    val gb = 1024.0 * 1024.0 * 1024.0
    val modelStatus = when {
        localModel.isQwen3Loaded -> "QWEN 3 MASTER BRAIN READY · OFFLINE"
        localModel.isQwen3Installed -> "QWEN MODEL VERIFIED · NOT IN RAM"
        localEngineState::class.simpleName == "Error" -> "LOCAL ENGINE ERROR"
        else -> "QWEN NOT DOWNLOADED · OWNER ACTION REQUIRED"
    }

    Column(
        Modifier.fillMaxSize().background(Obsidian).verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            DeadshotOrb(compact = true)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("SECURITY", color = Silver, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
                Text("Privacy, permissions and device controls", color = Muted, fontSize = 10.sp)
            }
        }

        SecurityStatusCard(
            "ONLINE PROVIDER",
            providerStatus,
            "Manage optional Qwen Cloud credentials and data-routing preferences.",
            onProviderSettings
        )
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

        SecurityStatusCard(
            "QWEN 3 1.7B MASTER BRAIN",
            modelStatus,
            if (localModel.selectedModel != null) localModel.selectedModelDisplayName + ". Download, load or unload the verified local model here." else "Download and load the Qwen 3 1.7B model for offline reasoning.",
            onOfflineSettings
        )

        OneShotScreenVisionCard(runtime = runtime, onProviderSettings = onProviderSettings)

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
                    "English “Deadshot” wake phrase · multilingual Whisper Tiny transcription · Silero speech segmentation. These run locally on the phone. Large Qwen Master Brain weights are the only separately downloaded brain model.",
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

        val audioCaptureEnabled by com.deadshot.ai.core.audio.AudioCaptureController.activeState.collectAsState()
        var audioCaptureStatus by remember { mutableStateOf("Microphone is off. No audio is being captured.") }
        val audioPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
                    .edit().putBoolean("wake_consent_prompted", true).putBoolean("always_ready_voice_enabled", true).apply()
                runCatching {
                    com.deadshot.ai.core.audio.AudioCaptureController.start(context)
                    audioCaptureStatus = "Always-Ready microphone service requested. Bundled Wake Word and Whisper models install and verify automatically on first activation."
                }.onFailure {
                    audioCaptureStatus = "Could not start microphone service: ${it.message ?: "Android rejected the request"}"
                }
            } else {
                context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
                    .edit().putBoolean("always_ready_voice_enabled", false).apply()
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
                    if (audioCaptureEnabled) "MICROPHONE ACTIVE · SHARED STREAM RUNNING" else "MICROPHONE OFF",
                    color = if (audioCaptureEnabled) Color(0xFF75D49B) else Muted,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "This enables the single shared local microphone stream. Bundled DEADSHOT Wake Word, Whisper Tiny ASR and Silero VAD models install and verify on first activation. Environmental tagging remains separately opt-in.",
                    color = Muted, fontSize = 10.sp, lineHeight = 15.sp
                )
                Text(audioCaptureStatus, color = Muted, fontSize = 9.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                                android.content.pm.PackageManager.PERMISSION_GRANTED
                            ) {
                                context.getSharedPreferences("deadshot_voice_preferences", android.content.Context.MODE_PRIVATE)
                                    .edit().putBoolean("wake_consent_prompted", true).putBoolean("always_ready_voice_enabled", true).apply()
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
                                .edit().putBoolean("always_ready_voice_enabled", false).apply()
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
            "All 15 specialist roles stay behind the Master Brain. Research can fetch public scholarly metadata from Crossref and Europe PMC; the remaining production roles still need their real media, analytics and account engines."
        )
        SecurityNote(
            "OFFLINE BANGLA & MULTILINGUAL TTS ASSETS",
            if (runtime.ttsAssets.isBundled) {
                val models = runtime.ttsAssets.models().joinToString(" + ") { it.name }
                val sizeMb = runtime.ttsAssets.bundledSizeBytes() / (1024L * 1024L)
                "$models · about $sizeMb MB bundled in this APK. These are model assets only; the native eSpeak/ONNX and Mithi Android inference adapters must pass validation before they are shown as active offline voices."
            } else {
                "tiny-swara and Mithi Tiny assets are not present in this APK build."
            }
        )
        SecurityNote(
            "LEAN ON-DEMAND MASTER BRAIN",
            "Qwen 3 1.7B GGUF weights are not embedded in the APK. The owner starts a one-time resumable download; the completed file is checked against its pinned SHA-256 and kept in app-private storage. Keep at least 1 GiB free."
        )
        SecurityNote(
            "CREATOR PROJECT PRIVACY",
            "Creator scripts, project metadata and version snapshots are encrypted at rest using an Android Keystore AES-GCM key. The raw encryption key is not stored in project files."
        )
        SecurityNote(
            "NO ROOT",
            "DEADSHOT uses supported Android APIs and does not attempt to bypass the device's security boundaries."
        )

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
