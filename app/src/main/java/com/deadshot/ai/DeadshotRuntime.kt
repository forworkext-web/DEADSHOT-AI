package com.deadshot.ai

import android.content.Context
import android.net.Uri
import com.deadshot.ai.core.brain.DeadshotBrain
import com.deadshot.ai.core.agent.MasterAgentCoordinator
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
import com.deadshot.ai.core.providers.LocalLlamaProvider
import com.deadshot.ai.core.providers.LocalLlamaRuntime
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.skills.LocalKnowledgeLookupSkill
import com.deadshot.ai.core.skills.ProfessionalSkillCatalog
import com.deadshot.ai.core.skills.SkillReadiness
import com.deadshot.ai.core.skills.DefensiveThreatIntelligenceSkill
import com.deadshot.ai.core.skills.StaticSecurityReviewSkill
import com.deadshot.ai.core.skills.IncidentEvidenceTriageSkill
import com.deadshot.ai.core.skills.ProfessionalSkillRegistrar
import com.deadshot.ai.core.skills.OpenScholarlyResearchSkill
import com.deadshot.ai.core.skills.CreatorVoiceoverSkill
import com.deadshot.ai.core.skills.CreatorTimelineMaterializerSkill
import com.deadshot.ai.core.skills.CreatorVideoEditorSkill
import com.deadshot.ai.core.skills.CreatorTesseractOcrSkill
import com.deadshot.ai.core.media.CreatorTesseractDataStore
import com.deadshot.ai.core.workflow.CreatorTesseractOcrWorker
import com.deadshot.ai.core.skills.CreatorTesseractOcrSkill
import com.deadshot.ai.core.media.CreatorTesseractDataStore
import com.deadshot.ai.core.skills.CreatorSoundDesignerSkill
import com.deadshot.ai.core.media.CreatorTimelineProjectStore
import com.deadshot.ai.core.media.CreatorPreviewArtifactStore
import com.deadshot.ai.core.workflow.AndroidKeystoreCreatorProjectDataProtector
import com.deadshot.ai.core.workflow.GoogleYouTubeOAuthSession
import com.deadshot.ai.core.workflow.CreatorYouTubeApiClient
import com.deadshot.ai.core.workflow.CreatorYouTubeChannelManager
import com.deadshot.ai.core.workflow.CreatorYouTubePublishJobStore
import com.deadshot.ai.core.workflow.CreatorYouTubePublishCoordinator
import com.deadshot.ai.core.workflow.CreatorYouTubePublishApproval
import com.deadshot.ai.core.workflow.CreatorYouTubePublishWorker
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import com.deadshot.ai.core.workflow.CreatorShortsBatchRunner
import com.deadshot.ai.core.workflow.CreatorShortsBatchJournal
import com.deadshot.ai.core.workflow.CreatorShortsBatchWorker
import com.deadshot.ai.core.workflow.CreatorWorkflowPlanFactory
import java.util.UUID
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import com.deadshot.ai.core.research.OpenScholarlyResearchRepository

/** Wires local Qwen Master Brain, local memory/knowledge, optional Gemini Cloud and shared audio intelligence. */
class DeadshotRuntime(context: Context) {
    private val appContext = context.applicationContext
    val configuration = GeminiConfigurationStore(context.applicationContext)
    val youtubeOAuthSession = GoogleYouTubeOAuthSession(context.applicationContext)
    private val youtubeApiClient = CreatorYouTubeApiClient(youtubeOAuthSession)
    val youtubeChannelManager: CreatorYouTubeChannelManager = youtubeApiClient
    val youtubePublishJobStore = CreatorYouTubePublishJobStore(
        File(context.filesDir, "creator-projects"),
        AndroidKeystoreCreatorProjectDataProtector()
    )
    val youtubePublishCoordinator = CreatorYouTubePublishCoordinator(
        youtubeChannelManager,
        youtubePublishJobStore
    )
    /** Persist exact owner approval first, then enqueue a background private upload by journal ID only. */
    suspend fun approveAndQueueYouTubePrivateUpload(
        jobId: String,
        approval: CreatorYouTubePublishApproval
    ): UUID {
        youtubePublishCoordinator.approvePrivateUpload(jobId, approval)
        return CreatorYouTubePublishWorker.enqueuePrivateUpload(appContext, jobId)
    }

    /** Public/unlisted release is a separate voice-confirmed approval and background operation. */
    suspend fun approveAndQueueYouTubeVisibilityChange(
        jobId: String,
        approval: CreatorYouTubePublishApproval
    ): UUID {
        youtubePublishCoordinator.approveVisibilityChange(jobId, approval)
        return CreatorYouTubePublishWorker.enqueueVisibilityPublish(appContext, jobId)
    }

    val localKnowledge = LocalKnowledgeContextProvider(context.applicationContext)
    val modelAssets = BundledModelAssets(context.applicationContext)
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
     * until their real integrations are installed and independently validated. The sound designer now applies pinned RNNoise, produces a verified narration-only PCM master and measures integrated LUFS; native build/device validation, full licensed music/ambience/SFX sourcing and true-peak mastering remain in progress.
     */
    val professionalSkillProfiles = ProfessionalSkillCatalog.runtimeProfiles()
    private val modelAssistedTextSkillIds = professionalSkillProfiles
        .filter { it.readiness == SkillReadiness.MODEL_ASSISTED_TEXT_ONLY }
        .map { it.id }
        .toSet()
    val tesseractDataStore = CreatorTesseractDataStore(context.applicationContext)
    val tesseractDataStore = CreatorTesseractDataStore(context.applicationContext)
    val skillRegistry = SkillRegistry().apply {
        register(LocalKnowledgeLookupSkill(localKnowledge))
    }
    val taskOrchestrator = TaskOrchestrator(skillRegistry)
    /** WorkManager bridge for durable execution of any real registered skill. */
    val skillWorkerGateway = com.deadshot.ai.core.skills.SkillWorkerGateway(context.applicationContext)
    /** Qwen 3 1.7B is the only selected on-device Master Brain. */
    val localModel = LocalLlamaRuntime.getInstance(context.applicationContext)

    private val localModelProvider = KnowledgeAugmentingProvider(
        LocalLlamaProvider(localModel), localKnowledge
    )
    private val geminiInteractionsProvider = GeminiInteractionsProvider(
        apiKey = configuration::readApiKey,
        allowPersonalData = configuration::allowPersonalData
    )
    private val geminiProvider = KnowledgeAugmentingProvider(
        geminiInteractionsProvider,
        localKnowledge
    )

    val brain = DeadshotBrain(
        skillRegistry = skillRegistry,
        modelRouter = ModelRouter(initialProviders()),
        professionalSkillProfiles = professionalSkillProfiles
    )
    /** Shared board/task coordinator used by Chatbox and the always-ready wake-word path. */
    val masterAgentCoordinator = MasterAgentCoordinator(context.applicationContext, brain)

    init {
        // Dark Board receives local-only defensive evidence adapters. These inspect
        // owner-supplied text and never perform network scans or execute binaries.
        skillRegistry.register(DefensiveThreatIntelligenceSkill())
        skillRegistry.register(StaticSecurityReviewSkill())
        skillRegistry.register(IncidentEvidenceTriageSkill())
        skillRegistry.register(CreatorTesseractOcrSkill(tesseractDataStore))
        skillRegistry.register(CreatorTesseractOcrSkill(tesseractDataStore))

        AudioIntelligenceServiceBridge.factory = DeadshotAudioSessionFactory(
            installer = audioModelInstaller,
            asr = offlineAsr,
            brain = brain,
            boardroom = masterAgentCoordinator,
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

    /** Backend-only dependency-aware workflow execution over the shared live SkillRegistry. */
    val workflowOrchestrator = WorkflowOrchestrator(
        taskOrchestrator = taskOrchestrator,
        skillRegistry = skillRegistry,
        profiles = professionalSkillProfiles
    )

    /** Executes exactly three independent vertical Shorts projects; no Studio UI is created. */
    val shortsBatchRunner = CreatorShortsBatchRunner(workflowOrchestrator)
    private val shortsBatchJournal = CreatorShortsBatchJournal(
        File(context.filesDir, "creator-shorts-batches"),
        AndroidKeystoreCreatorProjectDataProtector(CreatorShortsBatchJournal.KEYSTORE_ALIAS)
    )

    /** Persist the encrypted three-Short plan before handing its opaque ID to WorkManager. */
    fun queueThreeShortsBatch(
        batchId: String,
        documentaryTopic: String,
        shortAngles: List<String>
    ): UUID {
        val batch = CreatorWorkflowPlanFactory.createThreeShortsBatch(batchId, documentaryTopic, shortAngles)
        shortsBatchJournal.create(batch)
        return CreatorShortsBatchWorker.enqueue(appContext, batch.id)
    }

    /** Resume an already journaled batch after explicit review/repair using its original project IDs. */
    fun resumeShortsBatch(batchId: String): UUID {
        require(shortsBatchJournal.load(batchId, workflowOrchestrator.knownSkillIds()) != null) {
            "The encrypted Shorts batch journal was not found."
        }
        return CreatorShortsBatchWorker.enqueue(appContext, batchId)
    }

    /** Import a v4 Tesseract traineddata pack from an owner-selected Android document URI. */
    fun importTesseractLanguage(uri: Uri, language: String): File {
        val stream = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Android could not open the selected Tesseract language pack.")
        return tesseractDataStore.importLanguage(stream, language)
    }

    /** Copy an owner-selected image into app-private cache, then queue the real local OCR worker. */
    fun queueTesseractOcr(uri: Uri, language: String = "eng"): UUID {
        com.deadshot.ai.core.media.CreatorTesseractDataStore.validateLanguage(language)
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Android could not open the selected OCR image.")
        val image = File(appContext.cacheDir, "tesseract-input-" + UUID.randomUUID() + ".image")
        try {
            var total = 0L
            input.use { source ->
                FileOutputStream(image).buffered().use { target ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 48L * 1024L * 1024L) { "OCR image exceeds the 48 MiB input limit." }
                        target.write(buffer, 0, count)
                    }
                    target.flush()
                }
            }
            require(total > 0L) { "Selected OCR image is empty." }
            return CreatorTesseractOcrWorker.enqueue(appContext, image.absolutePath, language)
        } catch (error: Throwable) {
            image.delete()
            throw error
        }
    }

    fun configure(apiKeyInput: String, allowPersonalData: Boolean) {
        if (apiKeyInput.isNotBlank()) configuration.saveApiKey(apiKeyInput)
        check(configuration.hasApiKey()) { "Enter a Gemini API key before connecting the optional cloud provider." }
        configuration.setAllowPersonalData(allowPersonalData)
        refreshProviders()
    }

    /** Verifies API-key access to the model catalogue; this does not bill a generation request. */
    suspend fun discoverGeminiModels(forceRefresh: Boolean = true): List<String> =
        geminiInteractionsProvider.discoverModels(forceRefresh)

    /** Performs a minimal public-prompt inference to verify actual generation access. */
    suspend fun verifyGeminiGeneration(): String {
        val reply = geminiInteractionsProvider.verifyGenerationAccess()
        val model = geminiInteractionsProvider.lastSuccessfulModelId ?: "unknown model"
        return "Live Gemini generation verified on $model. Probe response: ${reply.take(80)}"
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
        // Qwen 3 1.7B via the app's pinned llama.cpp build is the primary local provider.
        add(localModelProvider)
        if (configuration.hasApiKey()) add(geminiProvider)
    }
}
