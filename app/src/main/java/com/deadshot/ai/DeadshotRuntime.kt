package com.deadshot.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.deadshot.ai.core.brain.DeadshotBrain
import com.deadshot.ai.core.brain.KnowledgeAugmentingProvider
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.models.BundledModelAssets
import com.deadshot.ai.core.audio.BundledTtsAssets
import com.deadshot.ai.core.audio.AndroidPlatformNarrationEngine
import com.deadshot.ai.core.audio.OfflineAsrRuntime
import com.deadshot.ai.core.audio.AudioModelPackInstaller
import com.deadshot.ai.core.audio.AudioIntelligenceServiceBridge
import com.deadshot.ai.core.audio.DeadshotAudioSessionFactory
import com.deadshot.ai.core.brain.ModelRouter
import com.deadshot.ai.core.knowledge.LocalKnowledgeContextProvider
import com.deadshot.ai.core.providers.GeminiConfigurationStore
import com.deadshot.ai.core.providers.GeminiInteractionsProvider
import com.deadshot.ai.core.providers.LocalLlamaRuntime
import com.deadshot.ai.core.providers.FunctionGemmaLocalProvider
import com.deadshot.ai.core.providers.SelectedLocalGgufReasoningProvider
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.skills.DocumentaryStoryArchitectSkill
import com.deadshot.ai.core.skills.LocalKnowledgeLookupSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.skills.SkillReadiness
import com.deadshot.ai.core.skills.ProfessionalSkillRegistrar
import com.deadshot.ai.core.skills.OpenScholarlyResearchSkill
import com.deadshot.ai.core.skills.YouTubeAccountSpecialistSkill
import com.deadshot.ai.core.skills.YouTubeChannelAnalystSkill
import com.deadshot.ai.core.skills.CreatorAssetProvenanceAuditSkill
import com.deadshot.ai.core.skills.CreatorMediaQualityAuditSkill
import com.deadshot.ai.core.skills.CreatorVoiceoverSkill
import com.deadshot.ai.core.skills.CreatorTimelineMaterializerSkill
import com.deadshot.ai.core.skills.CreatorVideoEditorSkill
import com.deadshot.ai.core.skills.CreatorSoundDesignerSkill
import com.deadshot.ai.core.media.CreatorTimelineProjectStore
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.media.CreatorTrustedAssetLibrary
import com.deadshot.ai.core.workflow.AndroidKeystoreCreatorProjectDataProtector
import com.deadshot.ai.core.workflow.GoogleYouTubeOAuthSession
import com.deadshot.ai.core.workflow.CreatorYouTubeApiClient
import com.deadshot.ai.core.workflow.CreatorYouTubeChannelManager
import com.deadshot.ai.core.workflow.CreatorYouTubePublishJobStore
import com.deadshot.ai.core.workflow.CreatorYouTubeAccountReadGateway
import com.deadshot.ai.core.workflow.CreatorYouTubeAccountActionGateway
import com.deadshot.ai.core.workflow.ConversationalSkillWorkshop
import com.deadshot.ai.core.workflow.EncryptedFileReusableSkillDefinitionStore
import java.io.File
import com.deadshot.ai.core.research.OpenScholarlyResearchRepository
import com.deadshot.ai.core.superpowers.EncryptedProjectMemoryStore
import com.deadshot.ai.core.superpowers.SuperpowerEngineHub
import com.deadshot.ai.core.skills.ProfessionalSkillRuntimeAuditor
import com.deadshot.ai.core.skills.SkillRuntimeAuditReport

/** Wires online-first Gemini with offline FunctionGemma action routing and local creator skills. */
class DeadshotRuntime(context: Context) {
    val configuration = GeminiConfigurationStore(context.applicationContext)
    val youtubeOAuthSession = GoogleYouTubeOAuthSession(context.applicationContext)
    val youtubeChannelManager: CreatorYouTubeChannelManager = CreatorYouTubeApiClient(youtubeOAuthSession)
    val youtubePublishJobStore = CreatorYouTubePublishJobStore(
        File(context.filesDir, "creator-projects"),
        AndroidKeystoreCreatorProjectDataProtector()
    )
    val localKnowledge = LocalKnowledgeContextProvider(context.applicationContext)
    val modelAssets = BundledModelAssets(context.applicationContext)
    val ttsAssets = BundledTtsAssets(context.applicationContext)
    val offlineAsr = OfflineAsrRuntime(context.applicationContext)
    val audioModelInstaller = AudioModelPackInstaller(context.applicationContext)
    /** Encrypted project memory for the Meta-Intelligence engine layer. */
    val superpowerMemoryStore = EncryptedProjectMemoryStore(
        File(context.filesDir, "meta-intelligence"),
        AndroidKeystoreCreatorProjectDataProtector("deadshot.meta.memory.aes.v1")
    )

    // Specialist roles use bounded text/planning adapters unless a real media/research adapter is registered below.
    // Real external engines remain separately gated and are never implied by this registration.
    /**
     * All specialist roles are always available to the Master Brain as backend
     * text/planning adapters. A text adapter is not a substitute for its named
     * production engine: live research, media rendering, licence verification,
     * analytics, persistent project operations and device control remain blocked
     * until their real integrations are installed and independently validated. The sound designer currently produces a verified narration-only PCM master; full licensed music/ambience/SFX sourcing and mastering remain in progress.
     */
    val professionalSkillProfiles = ProfessionalSkillCatalog.runtimeProfiles()
    val skillRegistry = SkillRegistry().apply {
        register(LocalKnowledgeLookupSkill(localKnowledge))
    }
    val taskOrchestrator = TaskOrchestrator(skillRegistry)
    val skillRuntimeAudit: SkillRuntimeAuditReport
        get() = ProfessionalSkillRuntimeAuditor.audit(professionalSkillProfiles, skillRegistry)
    /** FunctionGemma is the offline action router for verified local skill execution. */
    val localModel = LocalLlamaRuntime.getInstance(context.applicationContext)

    private val functionGemmaProvider = FunctionGemmaLocalProvider(localModel, skillRegistry)
    private val selectedGgufReasoningProvider = SelectedLocalGgufReasoningProvider(
        modelReady = { localModel.isSelectedReasoningModelLoaded },
        infer = { prompt -> localModel.generateSelectedReasoningModel(prompt) }
    )
    private val geminiProvider = KnowledgeAugmentingProvider(
        GeminiInteractionsProvider(
            apiKey = configuration::readApiKey,
            allowPersonalData = configuration::allowPersonalData,
            modelId = configuration::modelId
        ),
        localKnowledge
    )

    /** Discoverable 15-engine layer; missing external providers remain explicitly unconfigured. */
    val metaIntelligence: SuperpowerEngineHub by lazy {
        SuperpowerEngineHub.standard(
            memoryStore = superpowerMemoryStore,
            workflowOrchestrator = brain.workflowOrchestrator
        )
    }

    val brain = DeadshotBrain(
        skillRegistry = skillRegistry,
        modelRouter = ModelRouter(
            initialProviders(),
            onlineAvailable = { hasValidatedInternet(context.applicationContext) }
        ),
        professionalSkillProfiles = professionalSkillProfiles
    )

    /** Conversation-created reusable workflows, encrypted at rest and owner-activated. */
    val skillWorkshop: ConversationalSkillWorkshop by lazy {
        ConversationalSkillWorkshop(
            registry = skillRegistry,
            workflow = brain.workflowOrchestrator,
            store = EncryptedFileReusableSkillDefinitionStore(
                File(context.filesDir, "custom-skills"),
                AndroidKeystoreCreatorProjectDataProtector("deadshot.custom.skills.aes.v1")
            ),
            availableSkillIds = {
                skillRegistry.all().map { it.id }.filterNot { it.startsWith("custom_") }.toSet()
            }
        )
    }

    init {
        AudioIntelligenceServiceBridge.factory = DeadshotAudioSessionFactory(
            installer = audioModelInstaller,
            asr = offlineAsr,
            brain = brain,
        )
        ProfessionalSkillRegistrar.registerModelAssistedTextAdapters(
            registry = skillRegistry,
            profiles = professionalSkillProfiles,
            generate = { request -> brain.generate(request, requireGeneralReasoning = true) },
            excludedSkillIds = setOf("research_verification", "professional_video_editor", "documentary_story_architect")
        )
        val storyArchitectProfile = professionalSkillProfiles.first { it.id == "documentary_story_architect" }
        skillRegistry.register(
            DocumentaryStoryArchitectSkill(
                profile = storyArchitectProfile,
                generate = { request -> brain.generate(request, requireGeneralReasoning = true) }
            )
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
        val timelineStore = CreatorTimelineProjectStore(
            File(context.filesDir, "creator-media"),
            AndroidKeystoreCreatorProjectDataProtector()
        )
        skillRegistry.register(
            CreatorTimelineMaterializerSkill(
                profile = timelineProfile,
                projectsRootDirectory = File(context.filesDir, "creator-projects"),
                projectStore = timelineStore,
                generate = { request -> brain.generate(request, requireGeneralReasoning = true) }
            )
        )
        val editorProfile = professionalSkillProfiles.first { it.id == "professional_video_editor" }
        val previewArtifactStore = CreatorPreviewArtifactStore(
            File(context.filesDir, "creator-projects"),
            AndroidKeystoreCreatorProjectDataProtector()
        )
        skillRegistry.register(
            CreatorVideoEditorSkill(
                profile = editorProfile,
                projectsRootDirectory = File(context.filesDir, "creator-projects"),
                timelineStore = timelineStore,
                previewArtifactStore = previewArtifactStore
            )
        )
        val researchProfile = professionalSkillProfiles.first { it.id == "research_verification" }
        skillRegistry.register(
            OpenScholarlyResearchSkill(
                profile = researchProfile,
                repository = OpenScholarlyResearchRepository(),
                projectsRootDirectory = File(context.filesDir, "creator-projects"),
                generate = { request -> brain.generate(request, requireGeneralReasoning = true) }
            )
        )
        skillRegistry.register(
            CreatorAssetProvenanceAuditSkill(CreatorTrustedAssetLibrary(File(context.filesDir, "creator-assets")))
        )
        skillRegistry.register(CreatorMediaQualityAuditSkill(File(context.filesDir, "creator-projects")))
        // Read-only analytics strategist uses the same scoped live YouTube API gateway.
        skillRegistry.register(YouTubeChannelAnalystSkill(CreatorYouTubeAccountReadGateway(youtubeChannelManager)))
        // Real OAuth-backed YouTube account reads plus a separate exact-approval-gated mutation adapter.
        skillRegistry.register(
            YouTubeAccountSpecialistSkill(
                gateway = CreatorYouTubeAccountReadGateway(youtubeChannelManager),
                actions = CreatorYouTubeAccountActionGateway(youtubeChannelManager)
            )
        )
        // Fail fast if a base profile is missing its declared engine or is wired to the wrong type.
        val audit = skillRuntimeAudit
        check(audit.isHealthy) { audit.summary() }
        // Restored custom recipes can reference only currently registered production skills.
        skillWorkshop.loadSavedSkills()
    }

    fun configure(apiKeyInput: String, modelId: String, allowPersonalData: Boolean) {
        if (apiKeyInput.isNotBlank()) configuration.saveApiKey(apiKeyInput)
        check(configuration.hasApiKey()) { "Enter a Gemini API key before connecting the optional cloud provider." }
        configuration.setModelId(modelId)
        configuration.setAllowPersonalData(allowPersonalData)
        refreshProviders()
    }

    fun clearProvider() {
        configuration.clearApiKey()
        configuration.setAllowPersonalData(false)
        refreshProviders()
    }

    fun refreshProviders() {
        brain.modelRouter.replaceProviders(initialProviders())
    }

    private fun initialProviders(): List<ModelProvider> = buildList {
        // With validated internet Gemini is preferred. Offline, the already-loaded selected GGUF
        // (Qwen Master Brain) handles reasoning; FunctionGemma remains a narrow tool-router fallback.
        if (configuration.hasApiKey()) add(geminiProvider)
        add(selectedGgufReasoningProvider)
        add(functionGemmaProvider)
    }

    private fun hasValidatedInternet(context: Context): Boolean = runCatching {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivity.activeNetwork ?: return@runCatching false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return@runCatching false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)
}
