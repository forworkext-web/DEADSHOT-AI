package com.deadshot.ai

import android.content.Context
import com.deadshot.ai.core.brain.DeadshotBrain
import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ProviderMode
import com.deadshot.ai.core.brain.KnowledgeAugmentingProvider
import com.deadshot.ai.core.brain.ModelProvider
import com.deadshot.ai.core.brain.TaskOrchestrator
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
import com.deadshot.ai.core.providers.GeminiModelCatalog
import com.deadshot.ai.core.providers.GeminiModelOption
import com.deadshot.ai.core.providers.FunctionGemmaProvider
import com.deadshot.ai.core.providers.FunctionGemmaRuntime
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.skills.LocalKnowledgeLookupSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.skills.SkillReadiness
import com.deadshot.ai.core.skills.ProfessionalSkillRegistrar
import com.deadshot.ai.core.skills.OpenScholarlyResearchSkill
import com.deadshot.ai.core.skills.CreatorVoiceoverSkill
import com.deadshot.ai.core.skills.CreatorTimelineMaterializerSkill
import com.deadshot.ai.core.skills.CreatorVideoEditorSkill
import com.deadshot.ai.core.skills.CreatorSoundDesignerSkill
import com.deadshot.ai.core.media.CreatorTimelineProjectStore
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.workflow.AndroidKeystoreCreatorProjectDataProtector
import com.deadshot.ai.core.workflow.GoogleYouTubeOAuthSession
import com.deadshot.ai.core.workflow.CreatorYouTubeApiClient
import com.deadshot.ai.core.workflow.CreatorYouTubeChannelManager
import com.deadshot.ai.core.workflow.CreatorYouTubePublishJobStore
import java.io.File
import com.deadshot.ai.core.research.OpenScholarlyResearchRepository

/** Wires local FunctionGemma Master Brain, local memory/knowledge, optional Gemini Cloud and shared audio intelligence. */
class DeadshotRuntime(context: Context) {
    val configuration = GeminiConfigurationStore(context.applicationContext)
    val youtubeOAuthSession = GoogleYouTubeOAuthSession(context.applicationContext)
    val youtubeChannelManager: CreatorYouTubeChannelManager = CreatorYouTubeApiClient(youtubeOAuthSession)
    val youtubePublishJobStore = CreatorYouTubePublishJobStore(
        File(context.filesDir, "creator-projects"),
        AndroidKeystoreCreatorProjectDataProtector()
    )
    val localKnowledge = LocalKnowledgeContextProvider(context.applicationContext)
    val ttsAssets = BundledTtsAssets(context.applicationContext)
    val offlineAsr = OfflineAsrRuntime(context.applicationContext)
    val audioModelInstaller = AudioModelPackInstaller(context.applicationContext)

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
    private val modelAssistedTextSkillIds = professionalSkillProfiles
        .filter { it.readiness == SkillReadiness.MODEL_ASSISTED_TEXT_ONLY }
        .map { it.id }
        .toSet()
    val skillRegistry = SkillRegistry().apply {
        register(LocalKnowledgeLookupSkill(localKnowledge))
    }
    val taskOrchestrator = TaskOrchestrator(skillRegistry)
    /** FunctionGemma 270M is the only selected on-device Master Brain. */
    val localModel = FunctionGemmaRuntime.getInstance(context.applicationContext)

    private val localModelProvider = KnowledgeAugmentingProvider(
        FunctionGemmaProvider(localModel), localKnowledge
    )
    private val geminiProvider = KnowledgeAugmentingProvider(
        GeminiInteractionsProvider(
            apiKey = configuration::readApiKey,
            allowPersonalData = configuration::allowPersonalData,
            modelId = { configuration.modelId().takeIf { configuration.isModelVerified() }.orEmpty() }
        ),
        localKnowledge
    )

    val brain = DeadshotBrain(
        skillRegistry = skillRegistry,
        modelRouter = ModelRouter(initialProviders()),
        professionalSkillProfiles = professionalSkillProfiles
    )

    init {
        AudioIntelligenceServiceBridge.factory = DeadshotAudioSessionFactory(
            installer = audioModelInstaller,
            asr = offlineAsr,
            brain = brain,
        )
        ProfessionalSkillRegistrar.registerModelAssistedTextAdapters(
            registry = skillRegistry,
            profiles = professionalSkillProfiles,
            generate = { request -> brain.generate(request) },
            excludedSkillIds = setOf("research_verification", "professional_video_editor")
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
                generate = { request -> brain.generate(request) }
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
                generate = { request -> brain.generate(request) }
            )
        )
    }

    /** Lists models available to the supplied or already-saved API key. */
    suspend fun discoverGeminiModels(apiKeyInput: String): List<GeminiModelOption> {
        val key = apiKeyInput.takeIf { it.isNotBlank() } ?: configuration.readApiKey().orEmpty()
        return GeminiModelCatalog.mergeSuggestions(GeminiModelCatalog.discover(key))
    }

    fun configure(apiKeyInput: String, modelId: String) {
        if (apiKeyInput.isNotBlank()) configuration.saveApiKey(apiKeyInput)
        check(configuration.hasApiKey()) { "Enter a Gemini API key before connecting the online conversation engine." }
        configuration.setModelId(modelId)
        configuration.setAllowPersonalData(true)
        refreshProviders()
    }

    /** Tests a proposed key/model before saving them; the probe contains no personal data. */
    suspend fun testGeminiConnection(
        apiKeyInput: String,
        modelIdInput: String
    ): String {
        val key = apiKeyInput.takeIf { it.isNotBlank() } ?: configuration.readApiKey().orEmpty()
        require(key.isNotBlank()) { "Gemini API key is not configured." }
        val model = modelIdInput.trim()
        require(GeminiInteractionsProvider.MODEL_ID.matches(model)) { "Select a valid discovered Gemini model." }
        val candidate = GeminiInteractionsProvider(
            apiKey = { key },
            allowPersonalData = { false },
            modelId = { model }
        )
        val response = candidate.generate(
            ModelRequest(
                prompt = "Reply with exactly: DEADSHOT GEMINI READY",
                sensitivity = DataSensitivity.PUBLIC,
                providerMode = ProviderMode.CLOUD_ONLY
            )
        ).getOrThrow()
        return response.text
    }

    suspend fun testGeminiConnection(): String =
        testGeminiConnection("", configuration.modelId())

    /** Backward-compatible call shape; the owner's new default is automatic personal-chat routing. */
    @Deprecated("Personal chat routing is automatic when Gemini is connected.")
    fun configure(apiKeyInput: String, modelId: String, allowPersonalData: Boolean) {
        configure(apiKeyInput, modelId)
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
        // Gemini handles online conversation when connected; FunctionGemma stays local/offline.
        if (configuration.hasApiKey()) add(geminiProvider)
        add(localModelProvider)
    }
}
