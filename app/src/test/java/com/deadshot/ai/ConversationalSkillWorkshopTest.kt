package com.deadshot.ai

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.brain.TaskOrchestrator
import com.deadshot.ai.core.brain.TaskStatus
import com.deadshot.ai.core.skills.DeadshotSkill
import com.deadshot.ai.core.skills.SkillRegistry
import com.deadshot.ai.core.workflow.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import javax.crypto.spec.SecretKeySpec

class ConversationalSkillWorkshopTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private class TestProtector : CreatorProjectDataProtector {
        private val delegate = AesGcmCreatorProjectDataProtector {
            SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        }
        override fun encrypt(plaintext: ByteArray): ByteArray = delegate.encrypt(plaintext)
        override fun decrypt(ciphertext: ByteArray): ByteArray = delegate.decrypt(ciphertext)
    }

    private fun registry(): SkillRegistry = SkillRegistry().apply {
        register(object : DeadshotSkill {
            override val id = "noop"
            override val displayName = "Registered test engine"
            override suspend fun execute(task: BrainTask): Result<String> =
                Result.success("real registered adapter ran")
        })
    }

    private fun proposal(extraStepField: String = ""): String =
        ReusableSkillDefinitionParser.START +
            """
            {
              "id": "weekly_report",
              "name": "Weekly Channel Report",
              "description": "Collect channel metrics and prepare a report.",
              "steps": [
                {
                  "id": "collect",
                  "skill_id": "noop",
                  "instruction": "Collect the channel report data.",
                  "depends_on": [],
                  "action_kind": "CREATE_LOCAL_DRAFT"$extraStepField
                }
              ]
            }
            """.trimIndent() +
            ReusableSkillDefinitionParser.END

    private fun workshop(registry: SkillRegistry, store: ReusableSkillDefinitionStore) =
        ConversationalSkillWorkshop(
            registry = registry,
            workflow = WorkflowOrchestrator(TaskOrchestrator(registry), registry, emptyList()),
            store = store,
            availableSkillIds = { registry.all().map { it.id }.filterNot { it.startsWith("custom_") }.toSet() }
        )

    @Test
    fun conversationProposalCreatesDraftAndRunsPreflightWithoutExecuting() {
        val registry = registry()
        val workshop = workshop(
            registry,
            EncryptedFileReusableSkillDefinitionStore(temporaryFolder.newFolder(), TestProtector())
        )
        val draft = workshop.acceptConversationProposal(proposal())
        assertEquals("weekly_report", draft.id)
        assertEquals(1, draft.steps.size)
        assertTrue(registry.find("custom_weekly_report") == null)

        val preview = workshop.preview("weekly_report")
        assertTrue(preview.simulation.validPlan)
        assertTrue(preview.simulation.canStart)
        assertEquals("Weekly Channel Report", preview.simulation.title)
        assertTrue(registry.find("custom_weekly_report") == null)
    }

    @Test
    fun multipleConversationTurnsUpdateTheSameUnapprovedSkillDraft() {
        val registry = registry()
        val workshop = workshop(
            registry,
            EncryptedFileReusableSkillDefinitionStore(temporaryFolder.newFolder(), TestProtector())
        )
        val first = workshop.acceptConversationProposal(proposal())
        val updated = workshop.acceptConversationProposal(
            proposal().replace("Weekly Channel Report", "Weekly Cosmic Report")
        )
        assertEquals(first.id, updated.id)
        assertEquals("Weekly Cosmic Report", workshop.draft(first.id)?.name)
        assertTrue(registry.find("custom_weekly_report") == null)
    }

    @Test
    fun sensitiveWorkflowStepsCannotBeHiddenInsideAnActivatedCustomSkill() {
        val registry = registry()
        val store = EncryptedFileReusableSkillDefinitionStore(temporaryFolder.newFolder(), TestProtector())
        val workshop = workshop(registry, store)
        val sensitive = proposal().replace("CREATE_LOCAL_DRAFT", "SEND_MESSAGE")
        workshop.acceptConversationProposal(sensitive)
        val preview = workshop.preview("weekly_report")
        assertTrue(preview.simulation.requiresApproval)
        assertTrue(preview.simulation.canStart)

        try {
            workshop.saveAndActivate("weekly_report", ownerConfirmed = true)
            fail("A custom skill must not hide an unapproved external action.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("non-sensitive actions"))
        }
        assertTrue(store.list().isEmpty())
        assertTrue(registry.find("custom_weekly_report") == null)
    }

    @Test
    fun ownerConfirmationIsRequiredBeforeSavingOrActivation() {
        val registry = registry()
        val store = EncryptedFileReusableSkillDefinitionStore(temporaryFolder.newFolder(), TestProtector())
        val workshop = workshop(registry, store)
        workshop.acceptConversationProposal(proposal())

        try {
            workshop.saveAndActivate("weekly_report", ownerConfirmed = false)
            fail("Skill activation must require explicit owner confirmation.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("confirmation"))
        }
        assertTrue(store.list().isEmpty())
        assertTrue(registry.find("custom_weekly_report") == null)
    }

    @Test
    fun confirmedSkillIsEncryptedStoredRegisteredAndActuallyExecutable() = runBlocking {
        val registry = registry()
        val directory = temporaryFolder.newFolder()
        val store = EncryptedFileReusableSkillDefinitionStore(directory, TestProtector())
        val workshop = workshop(registry, store)
        workshop.acceptConversationProposal(proposal())
        workshop.saveAndActivate("weekly_report", ownerConfirmed = true)

        assertEquals(1, store.list().size)
        assertNotNull(registry.find("custom_weekly_report"))
        val result = TaskOrchestrator(registry).execute(
            BrainTask("custom-run01", "Run the saved skill.", "custom_weekly_report"),
            ownerApproved = true
        )
        assertEquals(TaskStatus.SUCCEEDED, result.status)
        assertTrue(result.message.contains("COMPLETED"))
        assertTrue(result.message.contains("real registered adapter ran"))
    }

    @Test
    fun savedSkillCanBeRestoredIntoANewRuntimeRegistry() {
        val directory = temporaryFolder.newFolder()
        val store = EncryptedFileReusableSkillDefinitionStore(directory, TestProtector())
        val firstRegistry = registry()
        val firstWorkshop = workshop(firstRegistry, store)
        firstWorkshop.acceptConversationProposal(proposal())
        firstWorkshop.saveAndActivate("weekly_report", ownerConfirmed = true)

        val nextRegistry = registry()
        val nextWorkshop = workshop(nextRegistry, store)
        assertEquals(1, nextWorkshop.loadSavedSkills())
        assertNotNull(nextRegistry.find("custom_weekly_report"))
    }

    @Test
    fun unknownEnginesAndArbitraryCodeFieldsAreRejected() {
        val unknownEngine = proposal().replace("\"skill_id\": \"noop\"", "\"skill_id\": \"shell_exec\"")
        try {
            ReusableSkillDefinitionParser.parse(unknownEngine, setOf("noop"))
            fail("Unknown engines must not be executable.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("unavailable"))
        }

        val arbitraryField = proposal(extraStepField = ", \"shell\": \"rm -rf\"")
        try {
            ReusableSkillDefinitionParser.parse(arbitraryField, setOf("noop"))
            fail("Custom skill definitions must reject arbitrary code and extra keys.")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("unsupported"))
        }
    }
}
