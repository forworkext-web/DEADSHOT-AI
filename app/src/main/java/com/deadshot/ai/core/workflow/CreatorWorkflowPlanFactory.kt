package com.deadshot.ai.core.workflow

import com.deadshot.ai.core.domain.ActionKind

/**
 * Safe deterministic fallback used only when Creator Studio's model response
 * omits a valid workflow plan. The Master Brain remains the normal skill selector.
 */
object CreatorWorkflowPlanFactory {
    fun create(
        workflowId: String,
        format: String,
        topic: String
    ): WorkflowPlan {
        require(workflowId.matches(Regex("[A-Za-z0-9._-]{4,64}"))) { "Workflow ID is invalid." }
        require(topic.isNotBlank() && topic.length <= 300) { "A valid owner-selected topic is required." }
        val normalizedFormat = format.trim().ifBlank { "YouTube Documentary" }
        val documentary = normalizedFormat.equals("YouTube Documentary", ignoreCase = true)
        val shorts = normalizedFormat.equals("YouTube Shorts", ignoreCase = true)
        val threeShorts = normalizedFormat.equals("Three YouTube Shorts", ignoreCase = true)
        val title = "$normalizedFormat · $topic".take(160)
        val steps = when {
            documentary -> documentarySteps(topic)
            shorts -> shortsSteps(topic)
            threeShorts -> threeShortsBatchSteps(topic)
            else -> researchScriptSteps(topic)
        }
        return WorkflowPlan(workflowId, title, steps)
    }


    /**
     * Returns specialist roles required for the selected Creator Studio format
     * that are absent from a model-proposed plan. The host uses this to replace
     * incomplete plans with a deterministic pipeline before execution.
     */

    /**
     * Binds the research step to the exact topic selected by the owner in Creator
     * Studio. Model-authored topic labels are removed before the authoritative
     * owner topic is appended, preventing a plan from silently changing the query.
     */
    fun attachOwnerSelectedTopic(plan: WorkflowPlan, topic: String): WorkflowPlan {
        val normalizedTopic = topic.trim().take(180)
        require(normalizedTopic.isNotBlank()) { "Owner-selected topic is required." }
        val topicLine = "OWNER-SELECTED TOPIC: $normalizedTopic"
        return plan.copy(
            steps = plan.steps.map { step ->
                if (step.skillId != "research_verification") {
                    step
                } else {
                    val cleaned = step.instruction.lineSequence()
                        .filterNot { it.trimStart().startsWith("OWNER-SELECTED TOPIC:", ignoreCase = true) }
                        .joinToString("\n")
                        .trimEnd()
                    val prefixLimit = (3_000 - topicLine.length - 1).coerceAtLeast(1)
                    step.copy(instruction = cleaned.take(prefixLimit) + "\n" + topicLine)
                }
            }
        )
    }
    /**
     * Copies the selected channel profile into every specialist task, preserving
     * channel isolation and giving Voiceover a stable channel identity.
     */
    fun attachChannelProfile(
        plan: WorkflowPlan,
        channelId: String,
        channelName: String,
        profileMemory: String
    ): WorkflowPlan {
        val normalizedId = channelId.trim().lowercase()
        require(normalizedId.matches(Regex("[a-z0-9._-]{3,48}"))) { "Channel ID is invalid." }
        val normalizedName = channelName.replace(Regex("\\s+"), " ").trim().take(100)
        require(normalizedName.isNotBlank()) { "Channel name is required." }
        val normalizedMemory = profileMemory.replace(Regex("\\s+"), " ").trim().take(2_000)
        val channelContext = buildString {
            appendLine("CHANNEL_ID: $normalizedId")
            appendLine("CHANNEL_NAME: $normalizedName")
            append("CHANNEL_PROFILE_MEMORY: $normalizedMemory")
        }
        return plan.copy(
            steps = plan.steps.map { step ->
                val cleanInstruction = step.instruction.lineSequence()
                    .filterNot {
                        it.trimStart().startsWith("CHANNEL_ID:", ignoreCase = true) ||
                            it.trimStart().startsWith("CHANNEL_NAME:", ignoreCase = true) ||
                            it.trimStart().startsWith("CHANNEL_PROFILE_MEMORY:", ignoreCase = true)
                    }
                    .joinToString("\n")
                    .trimEnd()
                val safeBase = cleanInstruction.take((12_000 - channelContext.length - 1).coerceAtLeast(0))
                step.copy(instruction = safeBase + "\n" + channelContext)
            }
        )
    }


    fun missingRequiredSkillIds(format: String, plan: WorkflowPlan): List<String> {
        val required = when {
            format.equals("YouTube Documentary", ignoreCase = true) -> listOf(
                "research_verification",
                "creator_shorts_batch",
                "documentary_story_architect",
                "documentary_scriptwriter",
                "cinematic_storyboard_director",
                "motion_graphics_typography",
                "voice_director",
                "sound_designer",
                "creator_timeline_materializer",
                "professional_video_editor",
                "copyright_licensing_auditor",
                "thumbnail_metadata_strategist",
                "youtube_channel_analyst",
                "documentary_quality_controller",
                "creator_delivery_packager",
                "project_memory_archivist"
            )
            format.equals("Three YouTube Shorts", ignoreCase = true) -> listOf(
                "creator_shorts_batch"
            )
            format.equals("YouTube Shorts", ignoreCase = true) -> listOf(
                "research_verification",
                "documentary_scriptwriter",
                "cinematic_storyboard_director",
                "voice_director",
                "motion_graphics_typography",
                "sound_designer",
                "creator_timeline_materializer",
                "professional_video_editor",
                "copyright_licensing_auditor",
                "thumbnail_metadata_strategist",
                "documentary_quality_controller",
                "project_memory_archivist"
            )
            else -> listOf(
                "research_verification",
                "documentary_story_architect",
                "documentary_scriptwriter",
                "documentary_quality_controller",
                "project_memory_archivist"
            )
        }
        val present = plan.steps.map { it.skillId }.toSet()
        return required.filterNot(present::contains)
    }

    private fun step(
        id: String,
        skill: String,
        topic: String,
        task: String,
        dependencies: List<String> = emptyList()
    ) = WorkflowStepSpec(
        id = id,
        skillId = skill,
        instruction = "$task\nOWNER-SELECTED TOPIC: $topic",
        dependsOn = dependencies,
        actionKind = ActionKind.CREATE_LOCAL_DRAFT
    )

    private fun documentarySteps(topic: String) = listOf(
        step("research", "research_verification", topic,
            "Research public sources for the owner-selected topic. Persist each factual claim and its exact HTTP(S) source URL, source title, supporting excerpt and publication date in the project evidence ledger. Keep claims PENDING until an explicit reviewer records a decision; only VERIFIED ledger entries may enter timeline trust. Never mark a claim verified merely because a model generated it."),
        step("story", "documentary_story_architect", topic,
            "Design a compelling evidence-faithful long-form documentary story arc, hook, chapter map and retention payoffs.", listOf("research")),
        step("script", "documentary_scriptwriter", topic,
            "Write an original narration-ready documentary script with pacing, chapter timing, pronunciation and voice direction. Put the exact spoken narration between <<<DEADSHOT_NARRATION_START>>> and <<<DEADSHOT_NARRATION_END>>> markers.", listOf("research", "story")),
        step("storyboard", "cinematic_storyboard_director", topic,
            "Map every meaningful narration unit to a specific cinematic visual, shot, diagram or animation. For moving documentary footage, call creator_external_visual_sourcing with MEDIA_TYPE: VIDEO and a precise QUERY; use MEDIA_TYPE: IMAGE only when a still is intentionally appropriate. Imported Commons footage/stills remain UNREVIEWED until exact owner rights approval and must resolve through trusted asset IDs. Do not use static-image slideshow coverage.", listOf("script")),
        step("motion", "motion_graphics_typography", topic,
            "Create a scene-linked motion graphics and advanced kinetic typography plan with voice-synchronised cues.", listOf("storyboard")),
        step("voice", "voice_director", topic,
            "Generate real WAV narration files from the exact marked spoken-narration block in the completed script step. Use one consistent offline primary Android TTS voice across every chunk. Report the actual selected voice, chunk paths and SHA-256 manifest. Never claim synthesis succeeded unless valid WAV files exist.\nNARRATION_LANGUAGE: en-US", listOf("script")),
        step("timeline", "creator_timeline_materializer", topic,
            "Compile the exact script, storyboard and motion direction into a saved editable frame-based timeline. Match every offline narration WAV chunk to its continuous moving visual beat. Resolve imported footage/images only by trusted asset ID through the app-private asset library; verify SHA-256 and provenance. Use the Android frame provider for real decoded image/video frames. Do not open model-provided paths or invent assets, measurements, sources or rights.\nCANVAS_PROFILE: LANDSCAPE_1920X1080",
            listOf("research", "script", "storyboard", "motion", "voice")),
        step("sound", "sound_designer", topic,
            "Build the actual PCM audio mix from verified narration. If an owner-reviewed soundtrack manifest exists, validate and use its WAV stems; otherwise generate original deterministic music, ambience and scene-transition SFX locally with the procedural soundscape engine. Persist per-stem SHA-256, duration and provenance, mark generated stems owner-created but pending owner review, and keep them blocked from final export until the owner reviews rights. Apply timeline offsets, fades and narration-aware music ducking, then peak-master and stream-analyse the PCM before AAC encoding. Report measured peak/RMS/clipping/silence metrics and never describe a preview mix as final mastered audio.", listOf("voice", "storyboard")),
        step("sound_rights", "sound_designer", topic,
            "ACTION: VERIFY_SOUND_RIGHTS\nWORKFLOW: $topic", listOf("sound")),
        step("rights", "copyright_licensing_auditor", topic,
            "Create a deterministic asset provenance/licensing audit. Report every imported asset SHA-256, source URL, rights state and licence evidence. Leave every UNREVIEWED asset blocked; never infer or self-approve rights. Owner approval must be a separate exact asset-ID action with supplied licence evidence.", listOf("storyboard", "sound")),
        step("edit", "professional_video_editor", topic,
            "Use the real timeline renderer, PCM/AAC/H.264/MP4 pipeline. Render and persist the owner-review preview first. Stop and request the owner to issue ACTION: APPROVE_PREVIEW for this exact project preview; only after that host approval, issue ACTION: FINAL_EXPORT to run the separate H.264/AAC 2K final renderer, evidence/rights validation, independent MP4 QA and encrypted final-export receipt. A changed timeline or preview invalidates the approval. Enforce the 2K ceiling, timeline hash, codec, dimensions, duration, frame rate and 48 kHz stereo QC. Do not call a plan a rendered video.", listOf("timeline", "storyboard", "motion", "voice", "sound", "sound_rights", "rights")),
        step("packaging", "thumbnail_metadata_strategist", topic,
            "Create three or five distinct thumbnail concepts plus accurate title, description and hashtags for the long documentary and three Shorts.", listOf("script", "edit")),
        step("channel", "youtube_channel_analyst", topic,
            "Call the read-only YouTube channel analyst for the connected owner's analytics and a bounded public topic_market_scan using the exact owner-selected topic. Compare sampled public video titles, channels, publish dates and available view/like/comment counts; label sample limits and do not claim private competitor analytics. Produce measurable packaging hypotheses without inventing metrics.", listOf("research", "packaging")),
        step("shorts", "creator_shorts_batch", topic,
            "ACTION: CREATE_THREE_SHORTS\\nUsing the verified documentary research ledger and approved documentary script, execute the exact-three Shorts production engine. Produce three distinct 45–60 second English vertical videos for this channel. Each Short must have its own script, storyboard, motion plan, same channel-locked narrator, verified WAV narration, mastered audio, editable 1080x1920 timeline, H.264/AAC review preview, metadata and persisted project ID plus exact preview SHA-256. Return the three project IDs and preview hashes. Do not publish. Keep claims pending until reviewed and fail if any Short is missing. After all three previews exist and the documentary has its own owner-approved final export, wait for the owner to issue ACTION: FINALIZE_THREE_SHORTS with SHORT_1_PROJECT_ID, SHORT_1_PREVIEW_SHA256, SHORT_2_PROJECT_ID, SHORT_2_PREVIEW_SHA256, SHORT_3_PROJECT_ID, SHORT_3_PREVIEW_SHA256, DOCUMENTARY_PROJECT_ID, DOCUMENTARY_SHA256, METADATA_PATH: AUTO and THUMBNAILS: AUTO. The batch specialist performs one host-approved sequential final-export pass over those exact three previews, then immediately calls the strict delivery packager with the documentary and all three final SHA-256 receipts. The packager automatically composes the main documentary + three Short metadata and references from their local evidence ledgers, and selects the documentary's three generated thumbnails. It fails closed if any video, metadata or thumbnail is missing, changed or outside app-private storage; it returns the ZIP SHA-256 receipt.", listOf("research", "script", "storyboard", "voice", "sound", "edit")),
        step("qa", "documentary_quality_controller", topic,
            "Run CreatorIndependentMediaQa against the actual documentary and all three Short MP4 files to re-open and re-probe tracks, compare checksums and export receipts, and check evidence ledger review status, asset hashes/license evidence, narration continuity, timeline beat/visual coverage, codec/dimensions/duration/frame rate, audio metrics and file integrity. Issue a QA receipt only on pass; delivery packaging must reject any video without a matching unchanged receipt. Separate passed, failed and not-run checks; never issue a final pass when required artifacts or evidence are absent.", listOf("research", "script", "storyboard", "sound", "edit", "rights", "packaging", "shorts")),
        step("delivery", "creator_delivery_packager", topic,
            "ACTION: PACKAGE\\nUse only exact final-export IDs and SHA-256 receipts from the completed dependency outputs. The owner must already have approved the exact documentary and all three Shorts final exports; review previews are never acceptable. Construct the packager request with DOCUMENTARY_PROJECT_ID, DOCUMENTARY_SHA256, SHORT_1_PROJECT_ID, SHORT_1_SHA256, SHORT_2_PROJECT_ID, SHORT_2_SHA256, SHORT_3_PROJECT_ID, SHORT_3_SHA256, METADATA_PATH: AUTO and THUMBNAILS: AUTO. The packager composes metadata/references from the documentary and three Short metadata/evidence ledgers and selects the documentary project’s generated three-thumbnail set; preserve every exact final project ID and SHA-256 receipt, and do not infer or fabricate missing values. If any final-export receipt, owner approval, metadata file, thumbnail or QA receipt is absent, stop and report the exact missing prerequisite. The registered Creator Final Delivery Packager performs the real ZIP build and SHA-256 receipt; do not claim packaging succeeded from a plan.", listOf("qa", "shorts", "packaging")),
        step("archive", "project_memory_archivist", topic,
            "ACTION: MANIFEST\nPersist a real project-memory manifest containing encrypted text-history metadata, the current content hash, checkpoint presence and prior version IDs. Do not archive or permanently delete the project or claim that media files were archived.", listOf("delivery", "channel"))
    )

    private fun shortsSteps(topic: String) = listOf(
        step("research", "research_verification", topic, "Persist each Short claim with exact HTTP(S) source URL, source title, supporting excerpt and publication date. Keep pending until explicit review; only verified ledger claims may enter the timeline trust context."),
        step("script", "documentary_scriptwriter", topic, "Write a concise, high-retention, fact-conscious Shorts script. Put the exact spoken narration between <<<DEADSHOT_NARRATION_START>>> and <<<DEADSHOT_NARRATION_END>>> markers.", listOf("research")),
        step("visuals", "cinematic_storyboard_director", topic, "Map every spoken beat to a matching vertical visual or animation.", listOf("script")),
        step("voice", "voice_director", topic, "Generate real WAV narration files from the exact marked script block, using one consistent offline primary voice. Report actual files and hashes.\nNARRATION_LANGUAGE: en-US", listOf("script")),
        step("motion", "motion_graphics_typography", topic, "Plan vertical kinetic typography and voice-synchronised motion.", listOf("visuals")),
        step("timeline", "creator_timeline_materializer", topic, "Compile the exact Shorts narration and storyboard into an editable 1080x1920 vertical timeline. Match narration WAV chunks to continuous moving visuals. Resolve imported images/video by trusted asset ID, verify SHA-256 and rights evidence, and decode via the Android asset frame provider. Never open model-provided paths.\nCANVAS_PROFILE: VERTICAL_1080X1920", listOf("research", "script", "visuals", "motion", "voice")),
        step("sound", "sound_designer", topic, "Build the available WAV mix with timeline offsets, fades and narration ducking; apply peak mastering and PCM clipping/peak/RMS analysis before AAC. Report missing music/SFX files instead of pretending they were sourced.", listOf("voice", "visuals")),
        step("sound_rights", "sound_designer", topic, "ACTION: VERIFY_SOUND_RIGHTS. Require either owner-reviewed imported soundtrack stems or owner-reviewed original procedural sound stems, and a hash-verified 48 kHz stereo master. If procedural rights are pending, stop and request the separate exact-hash owner approval action.", listOf("sound")),
        step("rights", "copyright_licensing_auditor", topic, "Deterministically audit every imported visual/audio asset and provide exact hash-bound owner review commands for unreviewed assets. Never infer or self-approve licences.", listOf("visuals", "sound")),
        step("edit", "professional_video_editor", topic, "Render an actual 1080x1920 H.264/AAC owner-review preview from the saved timeline; require explicit approval before final render and run duration, frame-rate, codec and 48 kHz stereo audio QC. Final export must use the exact owner-approved preview and approved soundtrack master.", listOf("timeline", "visuals", "motion", "sound", "sound_rights", "rights")),
        step("metadata", "thumbnail_metadata_strategist", topic, "Prepare accurate Short title, description, hashtags and thumbnail concepts.", listOf("script", "edit")),
        step("qa", "documentary_quality_controller", topic, "Run CreatorIndependentMediaQa against each actual documentary/Short MP4 to re-open and re-probe its tracks, compare checksum and export receipt, and check source evidence, asset hashes/rights, narration continuity, timeline coverage and audio metrics. Issue a QA receipt only on pass; delivery packaging must reject any video without a matching unchanged QA receipt. Report pass/fail/not-run separately.", listOf("research", "script", "edit", "rights", "metadata")),
        step("archive", "project_memory_archivist", topic, "Prepare a version and delivery manifest; do not claim files were written.", listOf("qa"))
    )

    private fun threeShortsBatchSteps(topic: String) = listOf(
        step(
            "three_shorts_batch",
            "creator_shorts_batch",
            topic,
            "TOPIC: $topic\nExecute the exact-three Shorts batch engine sequentially. Create three distinct 45–60 second English vertical videos for the selected channel. Each must have its own script, storyboard, motion plan, fixed channel narrator, verified local narration WAV, narration master, editable 1080x1920 timeline, owner-review H.264/AAC preview and metadata draft. Keep factual claims pending, do not invent asset rights, and do not upload or publish."
        )
    )

    private fun researchScriptSteps(topic: String) = listOf(
        step("research", "research_verification", topic, "Create a traceable claim ledger and identify live source checks still required."),
        step("story", "documentary_story_architect", topic, "Create an evidence-faithful story outline.", listOf("research")),
        step("script", "documentary_scriptwriter", topic, "Write an original narration-ready script with pacing and voice direction.", listOf("research", "story")),
        step("qa", "documentary_quality_controller", topic, "Review the text artefacts and list all unresolved source/production checks.", listOf("research", "script")),
        step("archive", "project_memory_archivist", topic, "Prepare a project version manifest; do not claim files were saved.", listOf("qa"))
    )
}
