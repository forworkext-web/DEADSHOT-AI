package com.deadshot.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.deadshot.ai.core.brain.DeadshotBrain
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ProviderMode
import com.deadshot.ai.core.brain.KnowledgeAugmentingProvider
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.audio.AndroidPlatformNarrationEngine
import com.deadshot.ai.core.audio.OfflineAsrRuntime
import com.deadshot.ai.core.audio.AudioModelPackInstaller
import com.deadshot.ai.core.audio.AudioIntelligenceServiceBridge
import com.deadshot.ai.core.audio.DeadshotAudioSessionFactory
import com.deadshot.ai.core.brain.ModelRouter
import com.deadshot.ai.core.knowledge.LocalKnowledgeContextProvider
import com.deadshot.ai.core.providers.ActiveLocalModelPolicy
import com.deadshot.ai.core.providers.GeminiConfigurationStore
import com.deadshot.ai.core.providers.GeminiInteractionsProvider
import com.deadshot.ai.core.providers.GeminiModelDiscovery
import com.deadshot.ai.core.providers.DeepSeekConfigurationStore
import com.deadshot.ai.core.providers.DeepSeekChatCompletionsProvider
import com.deadshot.ai.core.providers.Qwen3Provider
import com.deadshot.ai.core.providers.Qwen3Runtime
import com.deadshot.ai.core.providers.Qwen3ModelSpec
import com.deadshot.ai.core.providers.ProviderPerformanceStore
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.mcp.McpServerRegistry
import com.deadshot.ai.core.mcp.McpStreamableHttpClient
import com.deadshot.ai.core.skills.McpToolDiscoverySkill
import com.deadshot.ai.core.skills.McpToolExecutionSkill
import com.deadshot.ai.core.telemetry.ExecutionTelemetry
import com.deadshot.ai.core.skills.LocalKnowledgeLookupSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.skills.SkillReadiness
import com.deadshot.ai.core.skills.ProfessionalSkillRegistrar
import com.deadshot.ai.core.skills.CreativeSpecialistEngineSkill
import com.deadshot.ai.core.skills.OpenScholarlyResearchSkill
import com.deadshot.ai.core.skills.CreatorVoiceoverSkill
import com.deadshot.ai.core.skills.CreatorShortsBatchSkill
import com.deadshot.ai.core.skills.WorkflowOrchestratorSkill
import com.deadshot.ai.core.skills.CreatorTimelineMaterializerSkill
import com.deadshot.ai.core.skills.CreatorVideoEditorSkill
import com.deadshot.ai.core.skills.RealTimeEditingCopilotSkill
import com.deadshot.ai.core.skills.UniversalEventSchedulerSkill
import com.deadshot.ai.core.skills.WorkManagerEventScheduleGateway
import com.deadshot.ai.core.skills.CreatorSoundDesignerSkill
import com.deadshot.ai.core.skills.CreatorThumbnailSkill
import com.deadshot.ai.core.skills.AndroidDeviceOperatorSkill
import com.deadshot.ai.core.skills.OwnerApprovedUiInteractionSkill
import com.deadshot.ai.core.skills.CreatorQualityControllerSkill
import com.deadshot.ai.core.skills.LocalThumbnailDesignEngine
import com.deadshot.ai.core.skills.ProjectMemoryArchivistSkill
import com.deadshot.ai.core.skills.IntelligentDataAnalystSkill
import com.deadshot.ai.core.skills.YouTubeChannelAnalystSkill
import com.deadshot.ai.core.media.CreatorTimelineProjectStore
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.media.CreatorPreviewApprovalStore
import com.deadshot.ai.core.media.CreatorIndependentMediaQa
import com.deadshot.ai.core.media.CreatorResearchEvidenceLedger
import com.deadshot.ai.core.workflow.AndroidKeystoreCreatorProjectDataProtector
import com.deadshot.ai.core.workflow.CreatorProjectHistoryStore
import com.deadshot.ai.core.workflow.GoogleYouTubeOAuthSession
import com.deadshot.ai.core.workflow.CreatorYouTubeApiClient
import com.deadshot.ai.core.workflow.CreatorYouTubeChannelManager
import com.deadshot.ai.core.workflow.CreatorYouTubeAnalyticsReadGateway
import com.deadshot.ai.core.workflow.CreatorYouTubePublishJobStore
import com.deadshot.ai.core.workflow.CreatorYouTubePublishJob
import com.deadshot.ai.core.workflow.CreatorYouTubePublishApproval
import com.deadshot.ai.core.workflow.CreatorYouTubeMetadataDraftFactory
import com.deadshot.ai.core.workflow.CreatorYouTubeVisibility
import com.deadshot.ai.core.workflow.CreatorYouTubeChannelActionApproval
import com.deadshot.ai.core.workflow.CreatorYouTubeActionKind
import com.deadshot.ai.core.workflow.sha256
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import com.deadshot.ai.core.research.OpenScholarlyResearchRepository
import com.deadshot.ai.core.github.GitHubRepositoryInspector
import com.deadshot.ai.core.github.GitHubRepositoryCloneService
import com.deadshot.ai.core.github.GitCommandCloneService
import com.deadshot.ai.core.github.GitHubRepositoryAuditSkill
import com.deadshot.ai.core.skills.CodingEngineerWorkerSkill
import com.deadshot.ai.core.workflow.AndroidKeystoreGitHubTokenStore
import com.deadshot.ai.core.photo.LocalPhotoProcessingEngine
import com.deadshot.ai.core.skills.CreatorYouTubePublishSkill
import com.deadshot.ai.core.skills.CreatorYouTubeCommunityReaderSkill
import com.deadshot.ai.core.skills.CreatorDeliveryPackagingSkill
import com.deadshot.ai.core.skills.CreatorExternalVisualSourcingSkill
import com.deadshot.ai.core.skills.CreatorCopyrightLicensingAuditSkill
import com.deadshot.ai.core.engines.OsvDependencyScanner
import com.deadshot.ai.core.engines.BundledMavenDependencyInventory
import com.deadshot.ai.core.skills.EngineForgeDependencyAuditSkill
import com.deadshot.ai.core.superpowers.AndroidSuperpowerContextFactory
import com.deadshot.ai.core.memory.saveBounded
import com.deadshot.ai.core.superpowers.EncryptedProjectMemoryStore
import com.deadshot.ai.core.superpowers.SuperpowerEngineHub
import com.deadshot.ai.core.superpowers.SuperpowerId
import com.deadshot.ai.core.superpowers.SuperpowerSkillAdapter
import com.deadshot.ai.core.superpowers.QwenLocalSpecialistAgent
import com.deadshot.ai.core.superpowers.ScientificResearchProvider
import com.deadshot.ai.core.superpowers.ResearchFinding
import com.deadshot.ai.core.superpowers.QwenLocalTranslationProvider
import com.deadshot.ai.core.superpowers.CreatorLedgerClaimEvidenceVerifier
import com.deadshot.ai.core.superpowers.LocalScreenOcrMultimodalAnalyzer
import com.deadshot.ai.core.superpowers.McpWorkflowToolConnector
import com.deadshot.ai.core.device.LocalScreenOcrEngine
import com.deadshot.ai.core.device.LiveScreenShareSession
import com.deadshot.ai.core.agent.MasterAgentCoordinator
import com.deadshot.ai.core.workflow.AndroidBackgroundResourceMonitor
import com.deadshot.ai.core.workflow.BackgroundResourceDecision
import com.deadshot.ai.core.skills.DefensiveThreatIntelligenceSkill
import com.deadshot.ai.core.skills.StaticSecurityReviewSkill
import com.deadshot.ai.core.skills.IncidentEvidenceTriageSkill

enum class GeminiConnectionStatus { NOT_CONFIGURED, NOT_TESTED, TESTING, VERIFIED, FAILED }
enum class DeepSeekConnectionStatus { NOT_CONFIGURED, NOT_TESTED, TESTING, VERIFIED, FAILED }

/** Wires local Qwen3 Master Brain, local memory/knowledge, optional Gemini/DeepSeek Cloud and shared audio intelligence. */
class DeadshotRuntime(context: Context) {
    private val localScreenOcrEngine = LocalScreenOcrEngine(context.applicationContext)
    private companion object {
        const val MAX_MODEL_PROBES = 3
    }

    val configuration = GeminiConfigurationStore(context.applicationContext)
    val deepSeekConfiguration = DeepSeekConfigurationStore(context.applicationContext)
    val deepSeekConnectionStatus = androidx.compose.runtime.mutableStateOf(
        when {
            !deepSeekConfiguration.hasApiKey() -> DeepSeekConnectionStatus.NOT_CONFIGURED
            deepSeekConfiguration.verifiedModelId() != null -> DeepSeekConnectionStatus.VERIFIED
            else -> DeepSeekConnectionStatus.NOT_TESTED
        }
    )
    val providerPerformanceStore = ProviderPerformanceStore(context.applicationContext)
    val backgroundResourceMonitor = AndroidBackgroundResourceMonitor(context.applicationContext)
    val mcpServerRegistry = McpServerRegistry(context.applicationContext)
    private val mcpStreamableHttpClient = McpStreamableHttpClient()
    val geminiConnectionStatus = androidx.compose.runtime.mutableStateOf(
        when {
            !configuration.hasApiKey() -> GeminiConnectionStatus.NOT_CONFIGURED
            configuration.verifiedModelId() != null -> GeminiConnectionStatus.VERIFIED
            else -> GeminiConnectionStatus.NOT_TESTED
        }
    )
    val youtubeOAuthSession = GoogleYouTubeOAuthSession(context.applicationContext)
    val youtubePublishJobStore = CreatorYouTubePublishJobStore(
        File(context.filesDir, "creator-projects"),
        AndroidKeystoreCreatorProjectDataProtector()
    )
    val youtubeChannelManager: CreatorYouTubeApiClient = CreatorYouTubeApiClient(
        session = youtubeOAuthSession,
        publishJobStore = youtubePublishJobStore
    )
    /** Shared encrypted project/checkpoint store for background work and the owner dashboard. */
    val creatorProjectHistoryStore = CreatorProjectHistoryStore(
        File(context.filesDir, "creator-history"),
        AndroidKeystoreCreatorProjectDataProtector()
    )
    val creatorProjectsRootDirectory = File(context.filesDir, "creator-projects")
    val creatorTimelineProjectStore = CreatorTimelineProjectStore(
        File(context.filesDir, "creator-media"),
        AndroidKeystoreCreatorProjectDataProtector()
    )
    val creatorPreviewArtifactStore = CreatorPreviewArtifactStore(
        creatorProjectsRootDirectory,
        AndroidKeystoreCreatorProjectDataProtector()
    )
    val creatorPreviewApprovalStore = CreatorPreviewApprovalStore(
        creatorProjectsRootDirectory,
        AndroidKeystoreCreatorProjectDataProtector()
    )
    val localKnowledge = LocalKnowledgeContextProvider(context.applicationContext)
    val offlineAsr = OfflineAsrRuntime(context.applicationContext)
    val audioModelInstaller = AudioModelPackInstaller(context.applicationContext)

    val githubRepositoryInspector = GitHubRepositoryInspector()
    val photoProcessingEngine = LocalPhotoProcessingEngine(context.applicationContext)
    private val qwenSpecialistInferenceMutex = Mutex()
    private val scholarlyResearchRepository = OpenScholarlyResearchRepository()

    /** The 15 Meta-Intelligence engines are exposed through Qwen's host-allowlisted skill registry. */
    lateinit var superpowerHub: SuperpowerEngineHub
        private set

    // Dedicated creative-specialist engines produce validated role-specific artefacts;
    // media, research, account and device work is dispatched only to its concrete host engine.
    /**
     * Specialist roles execute only through registered backend tools; the front
     * end exposes Chat and History, not a Creator Studio destination. Real media
     * adapters are registered below. Sound design now creates original procedural
     * music/ambience/transition stems when no owner-reviewed import exists, with
     * hash-bound owner review required before final QA/export. Public topic search
     * supplements the connected owner's private YouTube analytics. External
     * licensing, true-peak/LUFS mastering, device listening and end-to-end release
     * acceptance still require independent verification.
     */
    val professionalSkillProfiles = ProfessionalSkillCatalog.runtimeProfiles()
    private val modelAssistedTextSkillIds = professionalSkillProfiles
        .filter { it.readiness == SkillReadiness.MODEL_ASSISTED_TEXT_ONLY }
        .map { it.id }
        .toSet()
    val skillRegistry = SkillRegistry().apply {
        register(LocalKnowledgeLookupSkill(localKnowledge))
    }
    val taskOrchestrator = TaskOrchestrator(skillRegistry)
    /** Qwen3-1.7B is the only selected on-device Master Brain. */
    val localModel = Qwen3Runtime.getInstance(context.applicationContext)

    private val qwenLocalProvider = Qwen3Provider(localModel) { elapsedMillis ->
        providerPerformanceStore.recordFirstSuccessfulMeasurement(
            providerId = "local-qwen3-1.7b",
            modelFingerprint = Qwen3ModelSpec.SHA256,
            measuredLatencyMillis = elapsedMillis
        )
    }
    private val localModelProvider = KnowledgeAugmentingProvider(
        qwenLocalProvider, localKnowledge
    )
    private val deepSeekProvider = KnowledgeAugmentingProvider(
        DeepSeekChatCompletionsProvider(
            apiKey = deepSeekConfiguration::readApiKey,
            modelId = { deepSeekConfiguration.verifiedModelId() ?: DeepSeekConfigurationStore.DEFAULT_MODEL },
            onInferenceMeasured = { elapsedMillis ->
                providerPerformanceStore.recordFirstSuccessfulMeasurement(
                    providerId = "deepseek-chat-completions",
                    modelFingerprint = deepSeekConfiguration.verifiedModelId() ?: DeepSeekConfigurationStore.DEFAULT_MODEL,
                    measuredLatencyMillis = elapsedMillis
                )
            }
        ),
        localKnowledge
    )
    private val geminiProvider = KnowledgeAugmentingProvider(
        GeminiInteractionsProvider(
            apiKey = configuration::readApiKey,
            allowPersonalData = configuration::allowPersonalData,
            modelId = configuration::modelId,
            onInferenceMeasured = { elapsedMillis ->
                providerPerformanceStore.recordFirstSuccessfulMeasurement(
                    providerId = "google-gemini-interactions",
                    modelFingerprint = configuration.verifiedModelId() ?: configuration.modelId(),
                    measuredLatencyMillis = elapsedMillis
                )
            }
        ),
        localKnowledge
    )

    val brain = DeadshotBrain(
        skillRegistry = skillRegistry,
        modelRouter = ModelRouter(
            initialProviders(),
            networkAvailable = {
                val manager = context.applicationContext
                    .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val network = manager?.activeNetwork
                val capabilities = manager?.getNetworkCapabilities(network)
                capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            },
            localInferenceAdmitted = {
                backgroundResourceMonitor.decision() == BackgroundResourceDecision.RUN
            }
        ) { providerId ->
            when (providerId) {
                qwenLocalProvider.id -> qwenLocalProvider.cachedResponseLatencyMillis()
                    ?: providerPerformanceStore.latencyMillis(qwenLocalProvider.id, Qwen3ModelSpec.SHA256)
                "deepseek-chat-completions" -> providerPerformanceStore.latencyMillis(
                    providerId,
                    deepSeekConfiguration.verifiedModelId() ?: DeepSeekConfigurationStore.DEFAULT_MODEL
                ) ?: deepSeekConfiguration.lastProbeLatencyMillis()
                "google-gemini-interactions" -> providerPerformanceStore.latencyMillis(
                    providerId,
                    configuration.verifiedModelId() ?: configuration.modelId()
                ) ?: configuration.lastModelProbeLatencyMillis()
                else -> null
            }
        },
        professionalSkillProfiles = professionalSkillProfiles
    )

    val masterAgentCoordinator = MasterAgentCoordinator(context.applicationContext, brain)

    init {
        ExecutionTelemetry.configure(context.applicationContext)
        skillRegistry.register(com.deadshot.ai.core.skills.BrowserAutomationSkill())
        skillRegistry.register(McpToolDiscoverySkill(mcpServerRegistry, mcpStreamableHttpClient))
        skillRegistry.register(McpToolExecutionSkill(mcpServerRegistry, mcpStreamableHttpClient))
        skillRegistry.register(DefensiveThreatIntelligenceSkill())
        skillRegistry.register(StaticSecurityReviewSkill())
        skillRegistry.register(IncidentEvidenceTriageSkill())
        // Voice- and chat-callable debate and character-specific agent council tools.
        // Both use the one local Qwen Master Brain; no secondary LLM is created.
        skillRegistry.register(
            com.deadshot.ai.core.character.DualCharacterDebateSkill(
                generate = { request -> brain.generateTextOnly(request) },
                persistTranscript = { transcript ->
                    withContext(Dispatchers.IO) {
                        com.deadshot.ai.core.memory.EncryptedMemoryStore(context.applicationContext)
                            .saveBounded(
                                text = transcript,
                                category = "dual_character_debate",
                                maxEntries = 120,
                                maxEntryCharacters = 10_000
                            )
                    }
                }
            )
        )
        skillRegistry.register(
            com.deadshot.ai.core.character.CharacterAgentCouncilSkill(
                generate = { request -> brain.generateTextOnly(request) },
                activeMode = { com.deadshot.ai.core.character.CharacterModeController.mode.value },
                executeDarkCapability = { instruction, boardMode ->
                    val selectedBoardMode = boardMode ?: if (
                        com.deadshot.ai.core.character.CharacterModeController.mode.value ==
                        com.deadshot.ai.core.character.CharacterMode.DARK
                    ) "DARK" else null
                    val toolResult = brain.executeSkillToolCall(
                        skillId = "dark_capability_bridge",
                        instruction = instruction,
                        sensitivity = DataSensitivity.PUBLIC,
                        boardMode = selectedBoardMode
                    )
                    "HOST_TOOL_RECEIPT\nSKILL_ID: dark_capability_bridge\nSTATUS: ${toolResult.status.name}\nRESULT: ${toolResult.message}"
                }
            )
        )
        skillRegistry.register(
            com.deadshot.ai.core.character.DarkCapabilityBridgeSkill(
                activeMode = { com.deadshot.ai.core.character.CharacterModeController.mode.value },
                delegate = { skillId, instruction ->
                    val toolResult = brain.executeSkillToolCall(
                        skillId = skillId,
                        instruction = instruction,
                        sensitivity = DataSensitivity.PUBLIC,
                        boardMode = if (com.deadshot.ai.core.skills.SkillBoardPermissionPolicy.isDarkBoardOnly(skillId)) "DARK" else null
                    )
                    "HOST_TOOL_RECEIPT\nSKILL_ID: $skillId\nSTATUS: ${toolResult.status.name}\nRESULT: ${toolResult.message}"
                }
            )
        )
        val githubRepositoryCloneService = GitHubRepositoryCloneService(context.applicationContext, githubRepositoryInspector)
        skillRegistry.register(GitHubRepositoryAuditSkill(githubRepositoryInspector, githubRepositoryCloneService))
        skillRegistry.register(com.deadshot.ai.core.github.GitHubRepositoryCloneCommandSkill(GitCommandCloneService(context.applicationContext)))
        // External images are staged as UNREVIEWED and need exact owner approval before export.
        skillRegistry.register(CreatorExternalVisualSourcingSkill(creatorProjectsRootDirectory))
        skillRegistry.register(
            CreatorCopyrightLicensingAuditSkill(
                profile = professionalSkillProfiles.first { it.id == "copyright_licensing_auditor" },
                projectsRootDirectory = creatorProjectsRootDirectory
            )
        )
        // Qwen can request a bounded validation/status action; dispatch still needs exact-SHA owner approval.
        skillRegistry.register(CodingEngineerWorkerSkill(AndroidKeystoreGitHubTokenStore(context.applicationContext)))
        // Qwen-callable schedules are stored durably and every mutation requires owner approval.
        skillRegistry.register(UniversalEventSchedulerSkill(creatorProjectHistoryStore::get, WorkManagerEventScheduleGateway(context.applicationContext)))
        skillRegistry.register(IntelligentDataAnalystSkill())
        skillRegistry.register(
            CreatorYouTubePublishSkill(
                profile = professionalSkillProfiles.first { it.id == "youtube_private_upload_executor" },
                applicationContext = context.applicationContext,
                jobs = youtubePublishJobStore,
                projectsRootDirectory = creatorProjectsRootDirectory
            )
        )
        skillRegistry.register(
            CreatorYouTubeCommunityReaderSkill(
                profile = professionalSkillProfiles.first { it.id == "youtube_community_reader" },
                channelManager = youtubeChannelManager
            )
        )
        val deliveryPackagingSkill = CreatorDeliveryPackagingSkill(
            profile = professionalSkillProfiles.first { it.id == "creator_delivery_packager" },
            projectsRootDirectory = creatorProjectsRootDirectory,
            previewArtifactStore = creatorPreviewArtifactStore
        )
        skillRegistry.register(deliveryPackagingSkill)
        skillRegistry.register(
            EngineForgeDependencyAuditSkill(
                profile = professionalSkillProfiles.first { it.id == "engine_forge_dependency_audit" },
                scanner = OsvDependencyScanner(),
                bundledInventory = BundledMavenDependencyInventory {
                    context.applicationContext.assets.open("dependency-audit/maven-dependencies.json")
                }
            )
        )
        AudioIntelligenceServiceBridge.factory = DeadshotAudioSessionFactory(
            installer = audioModelInstaller,
            asr = offlineAsr,
            brain = brain,
            boardroom = masterAgentCoordinator,
            activeCharacterMode = { com.deadshot.ai.core.character.CharacterModeController.mode.value.name }
        )
        listOf(
            "documentary_story_architect",
            "documentary_scriptwriter",
            "cinematic_storyboard_director",
            "motion_graphics_typography"
        ).forEach { specialistId ->
            val profile = professionalSkillProfiles.first { it.id == specialistId }
            skillRegistry.register(
                CreativeSpecialistEngineSkill(profile) { request ->
                    brain.generateTextOnly(request)
                }
            )
        }
        ProfessionalSkillRegistrar.registerModelAssistedTextAdapters(
            registry = skillRegistry,
            profiles = professionalSkillProfiles,
            generate = { request -> brain.generateTextOnly(request) },
            excludedSkillIds = setOf("research_verification", "professional_video_editor", "thumbnail_metadata_strategist", "project_memory_archivist", "android_device_operator", "documentary_quality_controller", "youtube_channel_analyst", "creator_delivery_packager", "copyright_licensing_auditor")
        )
        val voiceProfile = professionalSkillProfiles.first { it.id == "voice_director" }
        skillRegistry.register(
            CreatorVoiceoverSkill(
                profile = voiceProfile,
                engine = AndroidPlatformNarrationEngine(context.applicationContext)
            )
        )
        val soundProfile = professionalSkillProfiles.first { it.id == "sound_designer" }
        skillRegistry.register(
            CreatorSoundDesignerSkill(
                profile = soundProfile,
                projectsRootDirectory = File(context.filesDir, "creator-projects")
            )
        )
        val timelineProfile = professionalSkillProfiles.first { it.id == "creator_timeline_materializer" }
        val timelineStore = creatorTimelineProjectStore
        skillRegistry.register(
            CreatorTimelineMaterializerSkill(
                profile = timelineProfile,
                projectsRootDirectory = creatorProjectsRootDirectory,
                projectStore = timelineStore,
                generate = { request -> brain.generateTextOnly(request) }
            )
        )
        val editorProfile = professionalSkillProfiles.first { it.id == "professional_video_editor" }
        val previewArtifactStore = creatorPreviewArtifactStore
        val videoEditorSkill = CreatorVideoEditorSkill(
            profile = editorProfile,
            projectsRootDirectory = creatorProjectsRootDirectory,
            timelineStore = timelineStore,
            previewArtifactStore = previewArtifactStore,
            approvalStore = creatorPreviewApprovalStore
        )
        skillRegistry.register(videoEditorSkill)
        // Reversible timeline edits remain backend tools; no standalone Creator/Studio destination.
        skillRegistry.register(RealTimeEditingCopilotSkill(timelineStore))
        val thumbnailProfile = professionalSkillProfiles.first { it.id == "thumbnail_metadata_strategist" }
        skillRegistry.register(
            CreatorThumbnailSkill(
                profile = thumbnailProfile,
                projectsRootDirectory = creatorProjectsRootDirectory,
                engine = LocalThumbnailDesignEngine(creatorProjectsRootDirectory),
                generate = { request -> brain.generateTextOnly(request) }
            )
        )
        val projectArchivistHistory = creatorProjectHistoryStore
        skillRegistry.register(ProjectMemoryArchivistSkill(projectArchivistHistory, creatorProjectsRootDirectory))
        skillRegistry.register(AndroidDeviceOperatorSkill(context.applicationContext))
        skillRegistry.register(OwnerApprovedUiInteractionSkill(context.applicationContext))
        val qualityControllerSkill = CreatorQualityControllerSkill(
            projectsRootDirectory = creatorProjectsRootDirectory,
            previewArtifacts = previewArtifactStore,
            projectHistory = projectArchivistHistory
        )
        skillRegistry.register(qualityControllerSkill)
        val researchProfile = professionalSkillProfiles.first { it.id == "research_verification" }
        skillRegistry.register(
            OpenScholarlyResearchSkill(
                profile = researchProfile,
                repository = scholarlyResearchRepository,
                projectsRootDirectory = File(context.filesDir, "creator-projects"),
                generate = { request -> brain.generateTextOnly(request) }
            )
        )
        val shortsBatchProfile = professionalSkillProfiles.first { it.id == "creator_shorts_batch" }
        skillRegistry.register(
            CreatorShortsBatchSkill(
                profile = shortsBatchProfile,
                workflows = brain.workflowOrchestrator,
                projectsRootDirectory = creatorProjectsRootDirectory,
                videoFinalizer = videoEditorSkill,
                qualityGate = qualityControllerSkill,
                deliveryPackager = deliveryPackagingSkill
            )
        )
        val workflowProfile = professionalSkillProfiles.first { it.id == "workflow_orchestrator" }
        skillRegistry.register(WorkflowOrchestratorSkill(workflowProfile, brain.workflowOrchestrator))
        skillRegistry.register(YouTubeChannelAnalystSkill(CreatorYouTubeAnalyticsReadGateway(youtubeChannelManager)))
        // Fail fast instead of silently exposing an incomplete specialist inventory to Qwen.
        val expectedProfileIds = professionalSkillProfiles.map { it.id }.toSet()
        val registeredProfileIds = skillRegistry.all().map { it.id }.toSet()
        val missingProfileIds = expectedProfileIds - registeredProfileIds
        check(missingProfileIds.isEmpty()) {
            "DEADSHOT startup blocked: specialist profiles have no registered backend adapter: " +
                missingProfileIds.sorted().joinToString()
        }
        val missingTextAdapterIds = modelAssistedTextSkillIds - registeredProfileIds
        check(missingTextAdapterIds.isEmpty()) {
            "DEADSHOT startup blocked: model-assisted specialist adapters are missing: " +
                missingTextAdapterIds.sorted().joinToString()
        }

        // Integrate the audited Meta-Intelligence engines with the active Qwen3 tool registry.
        // Approval, capabilities, private-data policy and network state are host-owned.
        val superpowerMemory = EncryptedProjectMemoryStore(
            File(context.filesDir, "superpower-memory"),
            AndroidKeystoreCreatorProjectDataProtector("deadshot.superpower.memory.aes.v1")
        )
        // Mission checkpoints are isolated from user-searchable/deletable general memory.
        val missionCheckpointMemory = EncryptedProjectMemoryStore(
            File(context.filesDir, "mission-checkpoint-memory"),
            AndroidKeystoreCreatorProjectDataProtector("deadshot.mission.checkpoint.aes.v1")
        )
        superpowerHub = SuperpowerEngineHub.standard(
            memoryStore = superpowerMemory,
            missionCheckpointMemory = missionCheckpointMemory,
            workflowOrchestrator = brain.workflowOrchestrator,
            connectors = listOf(McpWorkflowToolConnector(mcpServerRegistry, mcpStreamableHttpClient)),
            multimodalAnalyzer = LocalScreenOcrMultimodalAnalyzer(
                latestFrame = { LiveScreenShareSession.latestFrameCopy() },
                isSharing = { LiveScreenShareSession.state.value.active },
                recognize = { frame -> localScreenOcrEngine.recognize(frame) },
                generate = { request -> brain.generateTextOnly(request) },
                publishOcr = { text -> LiveScreenShareSession.publishOcr(text) },
                publishOcrError = { message -> LiveScreenShareSession.publishOcrError(message) },
                frameCapturedAtEpochMillis = { LiveScreenShareSession.state.value.lastFrameAtEpochMillis }
            ),
            translator = QwenLocalTranslationProvider(qwenSpecialistInferenceMutex) { request ->
                brain.generateTextOnly(request)
            },
            scientificProvider = object : ScientificResearchProvider {
                override val remoteOnly: Boolean = true

                override suspend fun search(query: String): List<ResearchFinding> {
                    val report = scholarlyResearchRepository.search(query)
                    return report.sources.mapNotNull { source ->
                        val reference = source.url.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
                        val identity = source.doi.ifBlank { source.title }.take(500)
                        ResearchFinding(
                            sourceId = "${source.provider}:$identity",
                            reference = reference,
                            excerpt = source.abstractText.ifBlank { source.title }.take(3_000),
                            publishedAt = source.year.takeIf { it.isNotBlank() }
                        )
                    }
                }
            },
            agents = listOf(
                QwenLocalSpecialistAgent(
                    agentId = "evidence_research",
                    roleInstruction = "Evaluate evidence quality, missing citations, contradictions and which claims are only provisional. Never invent a source.",
                    inferenceMutex = qwenSpecialistInferenceMutex,
                    generate = { request -> brain.generateTextOnly(request) }
                ),
                QwenLocalSpecialistAgent(
                    agentId = "narrative_continuity",
                    roleInstruction = "Review chronology, causal logic, audience clarity, narrative continuity and unsupported transitions.",
                    inferenceMutex = qwenSpecialistInferenceMutex,
                    generate = { request -> brain.generateTextOnly(request) }
                ),
                QwenLocalSpecialistAgent(
                    agentId = "production_risk",
                    roleInstruction = "Review production dependencies, device/resource risks, asset-rights gaps, approval gates and failure recovery.",
                    inferenceMutex = qwenSpecialistInferenceMutex,
                    generate = { request -> brain.generateTextOnly(request) }
                )
            ),
            claimEvidenceVerifier = CreatorLedgerClaimEvidenceVerifier {
                // Truth auditing is scoped only when there is exactly one active project.
                // A model cannot choose a project path or promote pending evidence.
                creatorProjectHistoryStore.list().singleOrNull()?.id?.let { projectId ->
                    File(creatorProjectsRootDirectory, projectId)
                }
            }
        )
        val superpowerContextFactory = AndroidSuperpowerContextFactory(
            context = context.applicationContext,
            currentProjectId = {
                // Until the owner selects a project explicitly, allow memory scope only when
                // exactly one active non-archived/non-deleted project exists.
                creatorProjectHistoryStore.list().singleOrNull()?.id
            },
            // A verified Gemini or DeepSeek connection enables eligible PERSONAL-data cloud workflows. CONFIDENTIAL data remains local-only.
            cloudDataTransferAllowed = { brain.modelRouter.hasReadyOnlineProvider() }
        )
        SuperpowerId.entries.forEach { engineId ->
            skillRegistry.register(
                SuperpowerSkillAdapter(engineId, superpowerHub) { request ->
                    superpowerContextFactory.create(request)
                }
            )
        }

        // Publish only live, host-registered specialist tools to Qwen before its next model load.
        localModel.configureSkillTools(
            brain.availableCallableTools().map { tool ->
                tool.skillId to "${tool.name}: ${tool.description} [${tool.readiness}]"
            }
        )
    }


    /**
     * Creates a PRIVATE YouTube draft only from an immutable final-export
     * artifact that already has an authenticated persisted QA receipt.
     * Research claims remain pending unless the evidence ledger independently
     * marks them verified; this draft factory receives no invented sources.
     */
    fun createYouTubePrivateUploadDraft(projectId: String): CreatorYouTubePublishJob {
        require(projectId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Creator project ID is invalid." }
        creatorProjectHistoryStore.get(projectId)
            ?: throw IllegalArgumentException("Creator project history record was not found.")
        val timeline = creatorTimelineProjectStore.load(projectId)
            ?: throw IllegalStateException("An editable saved Creator timeline is required.")
        val finalArtifact = creatorPreviewArtifactStore.listFinalExports(projectId).firstOrNull()
            ?: throw IllegalStateException("No owner-approved final MP4 with a persisted QA receipt exists for this project.")
        val qa = CreatorIndependentMediaQa().inspectStandalone(finalArtifact.file)
        require(qa.passed && qa.issues.isEmpty() &&
            qa.sha256.equals(finalArtifact.sha256, ignoreCase = true)) {
            "The final MP4 no longer passes independent media QA; no YouTube draft was created."
        }
        val metadata = CreatorYouTubeMetadataDraftFactory.create(
            project = timeline,
            evidence = CreatorResearchEvidenceLedger(File(creatorProjectsRootDirectory, projectId)).listRecords(),
            language = "en",
            categoryId = "27",
            madeForKids = false
        )
        require(metadata.validate().isEmpty()) {
            "Generated YouTube metadata draft is invalid: ${metadata.validate().joinToString()}"
        }
        val job = CreatorYouTubePublishJob(
            id = "yt_" + UUID.randomUUID().toString().replace("-", ""),
            projectId = projectId,
            videoPath = finalArtifact.file.canonicalPath,
            videoSha256 = qa.sha256,
            metadata = metadata,
            metadataSha256 = metadata.sha256(),
            visibility = CreatorYouTubeVisibility.PRIVATE
        )
        return youtubePublishJobStore.saveDraft(job)
    }

    /** Explicit UI click creates an expiring approval for this exact private MP4 and metadata snapshot. */
    fun approveYouTubePrivateUpload(jobId: String): CreatorYouTubePublishJob {
        val job = youtubePublishJobStore.get(jobId)
            ?: throw IllegalArgumentException("YouTube upload job was not found.")
        require(job.visibility == CreatorYouTubeVisibility.PRIVATE) {
            "This approval helper only approves PRIVATE staging uploads."
        }
        val now = System.currentTimeMillis()
        return youtubePublishJobStore.approve(
            jobId,
            CreatorYouTubePublishApproval(
                videoSha256 = job.videoSha256,
                metadataSha256 = job.metadataSha256,
                visibility = CreatorYouTubeVisibility.PRIVATE,
                approvedAtEpochMillis = now,
                ownerConfirmed = true,
                expiresAtEpochMillis = now + 10L * 60L * 1000L
            )
        )
    }

    /**
     * Sends a reply only after a direct owner UI confirmation. Qwen can read
     * comments and prepare reply text, but this mutation is not exposed through
     * the SkillRegistry or background workflow tools.
     */
    suspend fun replyToYouTubeComment(commentId: String, replyText: String): String {
        require(commentId.matches(Regex("^[A-Za-z0-9_.-]{4,256}$"))) {
            "YouTube comment ID is invalid."
        }
        require(replyText.isNotBlank() && replyText.length <= 10_000) {
            "Reply must contain 1 to 10,000 characters."
        }
        val now = System.currentTimeMillis()
        val payloadHash = MessageDigest.getInstance("SHA-256")
            .digest(replyText.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val approval = CreatorYouTubeChannelActionApproval(
            action = CreatorYouTubeActionKind.REPLY_COMMENT,
            resourceId = commentId,
            payloadSha256 = payloadHash,
            approvedAtEpochMillis = now,
            expiresAtEpochMillis = now + 10L * 60L * 1000L,
            ownerConfirmed = true
        )
        return youtubeChannelManager.replyToComment(commentId, replyText, approval)
    }

    /**
     * Performs a separately owner-approved visibility transition for an already
     * uploaded PRIVATE video. The exact source MP4 + metadata digests are bound
     * into the expiring approval; the Data API write is never called by Qwen or
     * background workers. A failed API call remains in APPROVED state and may
     * be explicitly re-approved/retried by the owner.
     */
    suspend fun publishYouTubeVisibility(
        jobId: String,
        visibility: CreatorYouTubeVisibility
    ): CreatorYouTubePublishJob {
        require(visibility != CreatorYouTubeVisibility.PRIVATE) {
            "Choose PUBLIC or UNLISTED; private upload is already complete."
        }
        val existing = youtubePublishJobStore.get(jobId)
            ?: throw IllegalArgumentException("YouTube publish job was not found.")
        require(
            existing.state == com.deadshot.ai.core.workflow.CreatorYouTubeJobState.UPLOADED_PRIVATE ||
                (existing.state == com.deadshot.ai.core.workflow.CreatorYouTubeJobState.APPROVED &&
                    !existing.youtubeVideoId.isNullOrBlank())
        ) { "Only an uploaded private video can be published." }
        val videoId = existing.youtubeVideoId
            ?: throw IllegalStateException("The private upload has no YouTube video ID.")
        require(existing.videoSha256.matches(Regex("^[a-fA-F0-9]{64}$")) &&
            existing.metadataSha256.equals(existing.metadata.sha256(), true) &&
            existing.metadata.validate().isEmpty()
        ) { "The uploaded media or metadata integrity check failed." }

        val now = System.currentTimeMillis()
        val expiry = now + 10L * 60L * 1000L
        val receipt = CreatorYouTubePublishApproval(
            videoSha256 = existing.videoSha256,
            metadataSha256 = existing.metadataSha256,
            visibility = visibility,
            approvedAtEpochMillis = now,
            ownerConfirmed = true,
            expiresAtEpochMillis = expiry
        )
        val approved = youtubePublishJobStore.approveVisibilityChange(jobId, receipt)
        val payloadHash = MessageDigest.getInstance("SHA-256")
            .digest("visibility:$visibility".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val actionApproval = CreatorYouTubeChannelActionApproval(
            action = CreatorYouTubeActionKind.CHANGE_VISIBILITY,
            resourceId = videoId,
            payloadSha256 = payloadHash,
            approvedAtEpochMillis = now,
            expiresAtEpochMillis = expiry,
            ownerConfirmed = true
        )
        check(approved.youtubeVideoId == videoId &&
            approved.approval?.matches(
                approved.videoSha256, approved.metadataSha256, visibility
            ) == true
        ) { "Stored visibility approval did not match the exact uploaded content." }

        // YouTube API confirms the visibility patch; only then mark the durable job published.
        youtubeChannelManager.changeVideoVisibility(videoId, visibility, actionApproval)
        return youtubePublishJobStore.markPublished(jobId)
    }

    /** Key-only setup: model discovery and a live probe happen in testGeminiConnection(). */
    fun configure(apiKeyInput: String) {
        if (apiKeyInput.isNotBlank()) configuration.saveApiKey(apiKeyInput)
        check(configuration.hasApiKey()) { "Enter a Gemini API key before connecting the online conversation engine." }
        // A saved key is not connected until a live model probe succeeds. Once verified,
        // AUTO may send PERSONAL and CONFIDENTIAL context to Gemini when local inference
        // cannot complete. LOCAL_ONLY remains an explicit hard on-device boundary.
        geminiConnectionStatus.value = if (configuration.verifiedModelId() != null) {
            GeminiConnectionStatus.VERIFIED
        } else {
            GeminiConnectionStatus.NOT_TESTED
        }
        refreshProviders()
    }

    /**
     * Discover model IDs for this key, then verify candidates with a real
     * stateless Interactions API request. The successful selection is cached;
     * ordinary chat turns never repeat discovery or benchmarking.
     */
    suspend fun testGeminiConnection(): String {
        val secret = configuration.readApiKey()?.trim().orEmpty()
        check(secret.isNotEmpty()) {
            geminiConnectionStatus.value = GeminiConnectionStatus.NOT_CONFIGURED
            "Gemini API key is not configured."
        }
        geminiConnectionStatus.value = GeminiConnectionStatus.TESTING
        return try {
            val catalog = withContext(Dispatchers.IO) {
                GeminiModelDiscovery.discover(secret)
            }
            val candidates = GeminiModelDiscovery.rankedCandidateIds(catalog).take(MAX_MODEL_PROBES)
            check(candidates.isNotEmpty()) {
                "Google returned no compatible Gemini text-generation models for this API key."
            }

            var lastFailure: Exception? = null
            for (candidate in candidates) {
                val probeProvider = GeminiInteractionsProvider(
                    apiKey = { secret },
                    allowPersonalData = { false },
                    modelId = { candidate }
                )
                val startedAt = System.currentTimeMillis()
                try {
                    val response = probeProvider.generate(
                        ModelRequest(
                            prompt = "Reply with exactly: DEADSHOT GEMINI READY",
                            sensitivity = DataSensitivity.PUBLIC,
                            providerMode = ProviderMode.CLOUD_ONLY
                        )
                    ).getOrThrow()
                    val answer = response.text.trim()
                    check(answer.contains("DEADSHOT GEMINI READY", ignoreCase = true)) {
                        "Gemini model $candidate responded, but the connection probe could not be verified."
                    }
                    val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
                    configuration.recordVerifiedModel(candidate, elapsed)
                    refreshProviders()
                    geminiConnectionStatus.value = GeminiConnectionStatus.VERIFIED
                    return "GEMINI VERIFIED · Auto-selected $candidate · probe ${elapsed} ms"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    lastFailure = error
                    if (findGeminiHttpStatus(error) in setOf(401, 403, 429)) break
                }
            }

            geminiConnectionStatus.value = GeminiConnectionStatus.FAILED
            throw IllegalStateException(
                "The key could list Gemini models, but no candidate passed the live Interactions API test. " +
                    "Check API access, model availability and quota. " +
                    (lastFailure?.message ?: "No usable model was found."),
                lastFailure
            )
        } catch (cancelled: CancellationException) {
            geminiConnectionStatus.value = GeminiConnectionStatus.NOT_TESTED
            throw cancelled
        } catch (error: Exception) {
            geminiConnectionStatus.value = GeminiConnectionStatus.FAILED
            refreshProviders()
            throw error
        }
    }

    private fun findGeminiHttpStatus(error: Throwable): Int? {
        var current: Throwable? = error
        repeat(8) {
            val apiError = current as? com.deadshot.ai.core.providers.GeminiHttpException
            if (apiError != null) return apiError.statusCode
            current = current?.cause
        }
        return null
    }

    /** Compatibility for older UI callers; normal setup no longer asks for a model ID. */
    @Deprecated("Model selection is automatic after API-key discovery.")
    fun configure(apiKeyInput: String, modelId: String) {
        configure(apiKeyInput)
        if (modelId.isNotBlank()) configuration.setModelId(modelId)
    }

    fun configureDeepSeek(apiKeyInput: String) {
        deepSeekConfiguration.saveApiKey(apiKeyInput)
        deepSeekConnectionStatus.value = if (deepSeekConfiguration.verifiedModelId() != null) {
            DeepSeekConnectionStatus.VERIFIED
        } else {
            DeepSeekConnectionStatus.NOT_TESTED
        }
        refreshProviders()
    }

    suspend fun testDeepSeekConnection(): String {
        val secret = deepSeekConfiguration.readApiKey()
            ?: throw IllegalStateException("DeepSeek API key is not configured.")
        deepSeekConnectionStatus.value = DeepSeekConnectionStatus.TESTING
        try {
            val provider = DeepSeekChatCompletionsProvider(
                apiKey = { secret },
                modelId = { DeepSeekConfigurationStore.DEFAULT_MODEL }
            )
            val startedAt = System.nanoTime()
            val response = provider.generate(
                ModelRequest(
                    prompt = "Reply with exactly: DEADSHOT_DEEPSEEK_CONNECTION_OK",
                    sensitivity = DataSensitivity.PUBLIC,
                    providerMode = ProviderMode.CLOUD_ONLY
                )
            ).getOrThrow()
            require(response.text.contains("DEADSHOT_DEEPSEEK_CONNECTION_OK", ignoreCase = true)) {
                "DeepSeek responded, but the connection probe could not be verified."
            }
            val latency = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(1L)
            deepSeekConfiguration.recordVerifiedModel(DeepSeekConfigurationStore.DEFAULT_MODEL, latency)
            deepSeekConnectionStatus.value = DeepSeekConnectionStatus.VERIFIED
            refreshProviders()
            return "DeepSeek " + DeepSeekConfigurationStore.DEFAULT_MODEL + " verified in " + latency + " ms."
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            deepSeekConnectionStatus.value = if (deepSeekConfiguration.verifiedModelId() != null) {
                DeepSeekConnectionStatus.VERIFIED
            } else {
                DeepSeekConnectionStatus.NOT_TESTED
            }
            throw cancelled
        } catch (error: Exception) {
            deepSeekConfiguration.clearVerification()
            deepSeekConnectionStatus.value = DeepSeekConnectionStatus.FAILED
            refreshProviders()
            throw error
        }
    }

    fun clearDeepSeekProvider() {
        deepSeekConfiguration.clearApiKey()
        deepSeekConnectionStatus.value = DeepSeekConnectionStatus.NOT_CONFIGURED
        refreshProviders()
    }

    @Deprecated("Personal chat routing is automatic when Gemini is connected.")
    fun configure(apiKeyInput: String, modelId: String, allowPersonalData: Boolean) {
        configure(apiKeyInput, modelId)
        configuration.setAllowPersonalData(allowPersonalData)
        refreshProviders()
    }

    fun clearProvider() {
        configuration.clearApiKey()
        configuration.setAllowPersonalData(false)
        geminiConnectionStatus.value = GeminiConnectionStatus.NOT_CONFIGURED
        refreshProviders()
    }

    fun refreshProviders() {
        brain.modelRouter.replaceProviders(initialProviders())
    }

    private fun initialProviders(): List<ModelProvider> =
        ActiveLocalModelPolicy.validate(buildList {
            // A cloud provider enters normal routing only after its key and model pass a live probe.
            add(localModelProvider)
            if (configuration.hasApiKey() && configuration.verifiedModelId() != null) add(geminiProvider)
            if (deepSeekConfiguration.hasApiKey() && deepSeekConfiguration.verifiedModelId() != null) add(deepSeekProvider)
        })
}
