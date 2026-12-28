package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.ActionKindAwareDeadshotSkill
import com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill
import com.deadshot.ai.core.skills.DeferredExecutionAwareSkill
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.workflow.WorkflowOrchestrator
import com.deadshot.ai.core.workflow.WorkflowPlan
import com.deadshot.ai.core.workflow.WorkflowStatus
import com.deadshot.ai.core.workflow.WorkflowStepSpec
import com.deadshot.ai.core.workflow.WorkflowStepStatus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowOrchestratorTest {
    @Test
    fun stepsRunInDependencyOrderAndPassResultsAsInput() = runBlocking {
        val seen = mutableListOf<String>()
        val registry = SkillRegistry().apply {
            register(testSkill("first") { task ->
                seen += "first"
                Result.success("research output")
            })
            register(testSkill("second") { task ->
                seen += "second"
                Result.success(if (task.instruction.contains("research output")) "script output" else "missing input")
            })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val result = runner.execute(
            WorkflowPlan(
                "test-workflow",
                "Test workflow",
                listOf(
                    WorkflowStepSpec("second-step", "second", "Write a script", listOf("first-step")),
                    WorkflowStepSpec("first-step", "first", "Research topic")
                )
            )
        )
        assertEquals(listOf("first", "second"), seen)
        assertEquals(WorkflowStatus.COMPLETED, result.status)
        assertEquals(WorkflowStepStatus.SUCCEEDED, result.steps.first { it.stepId == "second-step" }.status)
    }

    @Test
    fun queuedExternalJobKeepsWorkflowInProgressAndIsNotCheckpointedAsComplete() = runBlocking {
        val upload = object : DeadshotSkill, ActionKindAwareDeadshotSkill,
            ApprovalAwareDeadshotSkill, DeferredExecutionAwareSkill {
            override val id = "upload"
            override val displayName = "Private upload"
            override fun actionKindFor(task: BrainTask) = ActionKind.PUBLISH_CONTENT
            override fun requiresOwnerApproval(task: BrainTask) = true
            override suspend fun execute(task: BrainTask): Result<String> =
                Result.success("[UPLOAD QUEUED] Work ID: 12345678")
            override suspend fun executeWithOwnerApproval(
                task: BrainTask, ownerApproved: Boolean
            ): Result<String> = if (ownerApproved) execute(task)
                else Result.failure(IllegalStateException("approval required"))
            override fun isDeferredExecution(task: BrainTask, output: String): Boolean =
                output.startsWith("[UPLOAD QUEUED]") && output.contains("Work ID:")
        }
        val registry = SkillRegistry().apply { register(upload) }
        val result = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList()).execute(
            WorkflowPlan("queued-flow01", "Queued upload", listOf(
                WorkflowStepSpec("upload-step", "upload", "Upload approved video"),
                WorkflowStepSpec("after-upload", "upload", "Check after upload", dependsOn = listOf("upload-step"))
            )),
            ownerApprovedStepIds = setOf("upload-step")
        )
        assertEquals(WorkflowStatus.IN_PROGRESS, result.status)
        assertEquals(WorkflowStepStatus.QUEUED, result.steps[0].status)
        assertEquals(WorkflowStepStatus.PENDING, result.steps[1].status)
        assertTrue(result.steps[0].taskResult?.status == com.deadshot.ai.core.brain.TaskStatus.QUEUED)
    }

    @Test
    fun missingAdapterBlocksAndDoesNotPretendToComplete() = runBlocking {
        val registry = SkillRegistry()
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val result = runner.execute(
            WorkflowPlan("test-workflow", "Missing adapter", listOf(
                WorkflowStepSpec("research", "research_verification", "Research", actionKind = ActionKind.CREATE_LOCAL_DRAFT)
            ))
        )
        assertEquals(WorkflowStatus.BLOCKED, result.status)
        assertEquals(WorkflowStepStatus.BLOCKED, result.steps.single().status)
        assertTrue(result.steps.single().message.contains("unknown specialist"))
    }

    @Test
    fun failedDependencySkipsDownstreamStep() = runBlocking {
        val registry = SkillRegistry().apply {
            register(testSkill("first") { Result.failure(IllegalStateException("failed")) })
            register(testSkill("second") { Result.success("should not run") })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val result = runner.execute(
            WorkflowPlan("test-workflow", "Failing workflow", listOf(
                WorkflowStepSpec("one", "first", "Fail"),
                WorkflowStepSpec("two", "second", "Continue", listOf("one"))
            ))
        )
        assertEquals(WorkflowStatus.FAILED, result.status)
        assertEquals(WorkflowStepStatus.SKIPPED, result.steps.first { it.stepId == "two" }.status)
    }

    @Test
    fun sensitiveStepPausesAndDoesNotRunNextStep() = runBlocking {
        var secondRan = false
        val registry = SkillRegistry().apply {
            register(testSkill("publish") { Result.success("published") })
            register(testSkill("after") { secondRan = true; Result.success("after") })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val result = runner.execute(
            WorkflowPlan("test-workflow", "Sensitive workflow", listOf(
                WorkflowStepSpec("publish", "publish", "Publish output", actionKind = ActionKind.PUBLISH_CONTENT),
                WorkflowStepSpec("after", "after", "Continue", listOf("publish"))
            ))
        )
        assertEquals(WorkflowStatus.PAUSED_FOR_APPROVAL, result.status)
        assertEquals(WorkflowStepStatus.NEEDS_APPROVAL, result.steps.first().status)
        assertEquals(WorkflowStepStatus.PENDING, result.steps.last().status)
        assertTrue(!secondRan)
    }

    @Test
    fun registeredModelAssistedTextProfileCanRunWithoutClaimingMediaRender() = runBlocking {
        val profile = com.deadshot.ai.core.skills.ProfessionalSkillCatalog
            .find("documentary_scriptwriter")!!
            .copy(readiness = com.deadshot.ai.core.skills.SkillReadiness.MODEL_ASSISTED_TEXT_ONLY)
        val registry = SkillRegistry().apply {
            register(testSkill(profile.id) {
                Result.success("[MODEL-ASSISTED TEXT ARTEFACT] Provisional script")
            })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, listOf(profile))
        val result = runner.execute(
            WorkflowPlan("test-workflow", "Text-only script", listOf(
                WorkflowStepSpec("script", profile.id, "Create a provisional script")
            )),
            sensitivity = com.deadshot.ai.core.brain.DataSensitivity.PUBLIC
        )
        assertEquals(WorkflowStatus.COMPLETED_WITH_TEXT_ONLY_STEPS, result.status)
        assertTrue(result.summary().contains("NOT FINAL MEDIA PRODUCTION"))
        assertTrue(result.steps.single().message.contains("MODEL-ASSISTED TEXT OUTPUT ONLY"))
        assertTrue(result.steps.single().message.contains("No media was rendered"))
    }

 
    @Test
    fun registeredPartialEngineCanRunItsSupportedSubsetAndReportsLimitations() = runBlocking {
        val profile = com.deadshot.ai.core.skills.ProfessionalSkillCatalog
            .find("sound_designer")!!
            .copy(readiness = com.deadshot.ai.core.skills.SkillReadiness.ENGINE_INTEGRATION_IN_PROGRESS)
        val registry = SkillRegistry().apply {
            register(testSkill(profile.id) {
                Result.success("Narration-only PCM WAV artifact · licensed music and SFX not included")
            })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, listOf(profile))
        val result = runner.execute(
            WorkflowPlan("partial-engine01", "Partial sound engine", listOf(
                WorkflowStepSpec("sound", profile.id, "Create the supported narration master")
            )),
            sensitivity = com.deadshot.ai.core.brain.DataSensitivity.PUBLIC
        )
        assertEquals(WorkflowStatus.COMPLETED, result.status)
        assertEquals(WorkflowStepStatus.SUCCEEDED, result.steps.single().status)
        assertTrue(result.steps.single().message.contains("PARTIAL ENGINE OUTPUT"))
        assertTrue(result.steps.single().message.contains("Narration-only PCM WAV artifact"))
    }

    @Test
    fun cyclicPlanIsBlockedBeforeAnySkillRuns() = runBlocking {
        var invoked = false
        val registry = SkillRegistry().apply {
            register(testSkill("first") { invoked = true; Result.success("first") })
            register(testSkill("second") { invoked = true; Result.success("second") })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val result = runner.execute(
            WorkflowPlan("test-workflow", "Cyclic workflow", listOf(
                WorkflowStepSpec("one", "first", "First", listOf("two")),
                WorkflowStepSpec("two", "second", "Second", listOf("one"))
            ))
        )
        assertEquals(WorkflowStatus.BLOCKED, result.status)
        assertTrue(!invoked)
    }

    @Test
    fun resumeSkipsSuccessfulStepsAndReusesTheirOutputs() = runBlocking {
        var firstCalls = 0
        var secondCalls = 0
        val registry = SkillRegistry().apply {
            register(testSkill("first") { firstCalls++; Result.success("unexpected repeat") })
            register(testSkill("second") { task ->
                secondCalls++
                Result.success(if (task.instruction.contains("saved first output")) "resumed with saved output" else "missing checkpoint")
            })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val plan = WorkflowPlan("resume-test01", "Resume test", listOf(
            WorkflowStepSpec("first-step", "first", "First"),
            WorkflowStepSpec("second-step", "second", "Second", listOf("first-step"))
        ))
        val result = runner.execute(
            plan,
            sensitivity = com.deadshot.ai.core.brain.DataSensitivity.PUBLIC,
            resumeResults = listOf(
                com.deadshot.ai.core.workflow.WorkflowStepResult(
                    "first-step", "first", WorkflowStepStatus.SUCCEEDED, "saved first output"
                )
            )
        )
        assertEquals(0, firstCalls)
        assertEquals(1, secondCalls)
        assertEquals(WorkflowStatus.COMPLETED, result.status)
        assertTrue(result.steps.first { it.stepId == "first-step" }.message.contains("saved first output"))
    }

    @Test
    fun resumeRejectsSensitiveCompletedStepWithoutVerifiedReceipt() = runBlocking {
        var invoked = false
        val registry = SkillRegistry().apply {
            register(testSkill("publisher") { invoked = true; Result.success("must not rerun") })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val plan = WorkflowPlan("resume-proof01", "Proof-bound resume", listOf(
            WorkflowStepSpec("publish", "publisher", "Publish", actionKind = ActionKind.PUBLISH_CONTENT)
        ))
        val result = runner.execute(
            plan,
            ownerApprovedStepIds = setOf("publish"),
            resumeResults = listOf(
                com.deadshot.ai.core.workflow.WorkflowStepResult(
                    "publish", "publisher", WorkflowStepStatus.SUCCEEDED, "legacy unverified success"
                )
            )
        )
        assertEquals(WorkflowStatus.BLOCKED, result.status)
        assertTrue(!invoked)
        assertTrue(result.steps.single().message.contains("verified host proof receipt"))
    }

    @Test
    fun invalidResumeCheckpointBlocksBeforeAnySkillRuns() = runBlocking {
        var invoked = false
        val registry = SkillRegistry().apply {
            register(testSkill("first") { invoked = true; Result.success("first") })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val result = runner.execute(
            WorkflowPlan("resume-test02", "Resume test", listOf(
                WorkflowStepSpec("first-step", "first", "First")
            )),
            resumeResults = listOf(
                com.deadshot.ai.core.workflow.WorkflowStepResult(
                    "unknown-step", "first", WorkflowStepStatus.SUCCEEDED, "tampered"
                )
            )
        )
        assertEquals(WorkflowStatus.BLOCKED, result.status)
        assertTrue(!invoked)
    }

    @Test
    fun suspendingProgressCheckpointIsAwaitedBeforeTheNextStepStarts() = runBlocking {
        var firstStepCheckpointSaved = false
        val registry = SkillRegistry().apply {
            register(testSkill("first") { Result.success("first output") })
            register(testSkill("second") {
                assertTrue("The first step checkpoint must be saved before step two runs.", firstStepCheckpointSaved)
                Result.success("second output")
            })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())

        val result = runner.execute(
            WorkflowPlan("test-workflow", "Checkpoint order", listOf(
                WorkflowStepSpec("first-step", "first", "First step"),
                WorkflowStepSpec("second-step", "second", "Second step", listOf("first-step"))
            )),
            onStep = { step ->
                if (step.stepId == "first-step" && step.status == WorkflowStepStatus.SUCCEEDED) {
                    delay(5)
                    firstStepCheckpointSaved = true
                }
            }
        )

        assertTrue(firstStepCheckpointSaved)
        assertEquals(WorkflowStatus.COMPLETED, result.status)
    }

    private fun testSkill(
        id: String,
        action: suspend (BrainTask) -> Result<String>
    ): DeadshotSkill = object : DeadshotSkill {
        override val id: String = id
        override val displayName: String = id
        override suspend fun execute(task: BrainTask): Result<String> = action(task)
    }

    @Test
    fun publicResearchStepInPersonalCreatorWorkflowIsClassifiedFromItsExactPublicInstruction() = runBlocking {
        val observed = mutableMapOf<String, com.deadshot.ai.core.brain.DataSensitivity>()
        val registry = SkillRegistry().apply {
            register(testSkill("research_verification") { task ->
                observed[task.skillId] = task.sensitivity
                Result.success("public source metadata only")
            })
            register(testSkill("documentary_scriptwriter") { task ->
                observed[task.skillId] = task.sensitivity
                Result.success("local personal project draft")
            })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val result = runner.execute(
            WorkflowPlan("personal-workflow-01", "Private project with public research", listOf(
                WorkflowStepSpec(
                    "research", "research_verification",
                    "Research the public topic: history of the Sundarbans."
                ),
                WorkflowStepSpec(
                    "script", "documentary_scriptwriter",
                    "Write the next local project draft.", listOf("research")
                )
            )),
            sensitivity = com.deadshot.ai.core.brain.DataSensitivity.PERSONAL
        )

        assertEquals(WorkflowStatus.COMPLETED, result.status)
        assertEquals(com.deadshot.ai.core.brain.DataSensitivity.PUBLIC, observed["research_verification"])
        assertEquals(com.deadshot.ai.core.brain.DataSensitivity.PERSONAL, observed["documentary_scriptwriter"])
    }

    @Test
    fun publicResearchStepContainingPersonalIdentifiersRemainsBlocked() = runBlocking {
        var invoked = false
        val registry = SkillRegistry().apply {
            register(testSkill("research_verification") { invoked = true; Result.success("must not run") })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val result = runner.execute(
            WorkflowPlan("personal-workflow-02", "Private research", listOf(
                WorkflowStepSpec(
                    "research", "research_verification",
                    "Research the public topic using my personal phone number 01712345678."
                )
            )),
            sensitivity = com.deadshot.ai.core.brain.DataSensitivity.PERSONAL
        )

        assertEquals(WorkflowStatus.BLOCKED, result.status)
        assertTrue(!invoked)
    }
    @Test
    fun preflightIdentifiesExactApprovalWithoutExecutingAnySkill() {
        var invoked = false
        val registry = SkillRegistry().apply {
            register(testSkill("publish") { invoked = true; Result.success("should not run during preflight") })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val plan = WorkflowPlan("preflight-approval-01", "Approval preflight", listOf(
            WorkflowStepSpec("draft", "publish", "Publish this draft", actionKind = ActionKind.PUBLISH_CONTENT)
        ))

        val report = runner.preflight(plan)

        assertEquals(com.deadshot.ai.core.workflow.WorkflowPreflightStatus.NEEDS_APPROVAL, report.status)
        assertEquals(listOf("draft"), report.approvalStepIds)
        assertEquals(listOf("draft"), report.orderedStepIds)
        assertTrue(!invoked)
    }

    @Test
    fun preflightBlocksDynamicProviderGapsBeforeAnyExecution() {
        var invoked = false
        val unavailable = object : DeadshotSkill,
            com.deadshot.ai.core.skills.ReadinessAwareDeadshotSkill {
            override val id = "dynamic-specialist"
            override val displayName = "Dynamic Specialist"
            override val executionReadiness = "NEEDS_PROVIDER"
            override suspend fun execute(task: BrainTask): Result<String> {
                invoked = true
                return Result.success("should not run")
            }
        }
        val registry = SkillRegistry().apply { register(unavailable) }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val report = runner.preflight(
            WorkflowPlan("preflight-provider-01", "Provider preflight", listOf(
                WorkflowStepSpec("specialist", "dynamic-specialist", "Run specialist")
            ))
        )

        assertEquals(com.deadshot.ai.core.workflow.WorkflowPreflightStatus.BLOCKED, report.status)
        assertTrue(report.blockers.any { it.contains("NEEDS_PROVIDER") })
        assertTrue(!invoked)
    }

    @Test
    fun preflightAllowsPublicTopicResearchInsidePersonalWorkflow() {
        val registry = SkillRegistry().apply {
            register(testSkill("research_verification") { Result.success("public metadata") })
        }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val report = runner.preflight(
            WorkflowPlan("preflight-public-01", "Public topic", listOf(
                WorkflowStepSpec("research", "research_verification", "Research the public topic: Sundarbans mangroves.")
            )),
            sensitivity = com.deadshot.ai.core.brain.DataSensitivity.PERSONAL
        )

        assertEquals(com.deadshot.ai.core.workflow.WorkflowPreflightStatus.READY, report.status)
    }

    @Test
    fun workflowRetriesTransientFailureOnlyWhenAdapterDeclaresIdempotency() = runBlocking {
        var calls = 0
        val retrySafe = object : DeadshotSkill,
            com.deadshot.ai.core.skills.SafeRetryDeadshotSkill {
            override val id = "retry-safe"
            override val displayName = "Retry Safe"
            override val maxAutomaticAttempts = 2
            override fun isRetryableFailure(error: Throwable): Boolean =
                error.message == "temporary network failure"
            override suspend fun execute(task: BrainTask): Result<String> {
                calls++
                return if (calls == 1) {
                    Result.failure(IllegalStateException("temporary network failure"))
                } else {
                    Result.success("recovered on second attempt")
                }
            }
        }
        val registry = SkillRegistry().apply { register(retrySafe) }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())

        val result = runner.execute(
            WorkflowPlan("safe-retry-01", "Retry a declared idempotent step", listOf(
                WorkflowStepSpec("fetch", "retry-safe", "Fetch a read-only public resource")
            ))
        )

        assertEquals(2, calls)
        assertEquals(WorkflowStatus.COMPLETED, result.status)
        assertTrue(result.steps.single().message.contains("SAFE RECOVERY"))
        assertTrue(result.steps.single().message.contains("2 bounded attempts"))
    }

    @Test
    fun workflowNeverRetriesOrdinarySkillFailures() = runBlocking {
        var calls = 0
        val ordinary = testSkill("ordinary-failure") {
            calls++
            Result.failure(IllegalStateException("temporary network failure"))
        }
        val registry = SkillRegistry().apply { register(ordinary) }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())

        val result = runner.execute(
            WorkflowPlan("no-retry-01", "Do not retry unclassified failures", listOf(
                WorkflowStepSpec("step", "ordinary-failure", "Run once")
            ))
        )

        assertEquals(1, calls)
        assertEquals(WorkflowStatus.FAILED, result.status)
        assertFalse(result.steps.single().message.contains("SAFE RECOVERY"))
    }

    @Test
    fun safeRetryContractRejectsBudgetsAboveThreeAttempts() = runBlocking {
        var calls = 0
        val invalidBudget = object : DeadshotSkill,
            com.deadshot.ai.core.skills.SafeRetryDeadshotSkill {
            override val id = "retry-invalid"
            override val displayName = "Invalid Retry"
            override val maxAutomaticAttempts = 8
            override fun isRetryableFailure(error: Throwable): Boolean = true
            override suspend fun execute(task: BrainTask): Result<String> {
                calls++
                return Result.failure(IllegalStateException("temporary network failure"))
            }
        }
        val registry = SkillRegistry().apply { register(invalidBudget) }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())

        val result = runner.execute(
            WorkflowPlan("retry-budget-01", "Enforce retry limit", listOf(
                WorkflowStepSpec("step", "retry-invalid", "Run with invalid retry budget")
            ))
        )

        assertEquals(1, calls)
        assertEquals(WorkflowStatus.FAILED, result.status)
    }

    @Test
    fun preflightBindsAdapterSpecificApprovalToExactMissionStep() {
        val approvalSkill = object : DeadshotSkill,
            com.deadshot.ai.core.skills.ApprovalAwareDeadshotSkill {
            override val id = "approval-required"
            override val displayName = "Approval Required"
            override fun requiresOwnerApproval(task: BrainTask): Boolean = true
            override suspend fun execute(task: BrainTask): Result<String> =
                Result.failure(IllegalStateException("owner approval missing"))
            override suspend fun executeWithOwnerApproval(
                task: BrainTask,
                ownerApproved: Boolean
            ): Result<String> = if (ownerApproved) {
                Result.success("exact step approved")
            } else {
                Result.failure(IllegalStateException("owner approval missing"))
            }
        }
        val registry = SkillRegistry().apply { register(approvalSkill) }
        val runner = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList())
        val plan = WorkflowPlan("adapter-approval-01", "Adapter approval", listOf(
            WorkflowStepSpec("sensitive-step", "approval-required", "Perform a gated adapter action")
        ))

        val pending = runner.preflight(plan)
        val approved = runner.preflight(plan, ownerApprovedStepIds = setOf("sensitive-step"))

        assertEquals(com.deadshot.ai.core.workflow.WorkflowPreflightStatus.NEEDS_APPROVAL, pending.status)
        assertEquals(listOf("sensitive-step"), pending.adapterApprovalStepIds)
        assertTrue(pending.approvalStepIds.isEmpty())
        assertEquals(com.deadshot.ai.core.workflow.WorkflowPreflightStatus.READY, approved.status)
        assertTrue(approved.requiredApprovalStepIds.isEmpty())
    }

}
