package com.deadshot.ai.core.memory

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConversationSessionStoreTest {
    private lateinit var context: Context
    private lateinit var file: File

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        file = File(context.filesDir, "deadshot-conversations.enc")
        file.delete()
        File(file.path + ".bak").delete()
    }

    @After fun tearDown() {
        file.delete()
        File(file.path + ".bak").delete()
    }

    @Test fun messagesSurviveStoreRecreationAndDuplicateRetries() {
        val store = ConversationSessionStore(context)
        val session = store.createSession()
        val first = store.appendMessage(session.id, "user", "Hello", now = 100L, messageId = "turn-1")
        val duplicate = store.appendMessage(session.id, "user", "Hello", now = 101L, messageId = "turn-1")
        assertEquals(first.id, duplicate.id)
        assertFalse("Plaintext transcript leaked into the journal file.", file.readText().contains("Hello"))

        val reopened = ConversationSessionStore(context)
        val messages = reopened.loadMessages(session.id)
        assertEquals(1, messages.size)
        assertEquals("Hello", messages.single().text)
        assertEquals("Hello", reopened.listSessions().single().title)
    }

    @Test fun sessionCanBeRenamedArchivedRestoredAndDeleted() {
        val store = ConversationSessionStore(context)
        val session = store.createSession("First chat")
        store.appendMessage(session.id, "user", "Question")
        assertTrue(store.renameSession(session.id, "Research notes"))
        assertEquals("Research notes", store.listSessions().single().title)
        assertTrue(store.archiveSession(session.id))
        assertTrue(store.listSessions().isEmpty())
        assertEquals(1, store.listSessions(includeArchived = true).size)
        assertTrue(store.archiveSession(session.id, archived = false))
        assertFalse(store.listSessions().isEmpty())
        assertTrue(store.deleteSession(session.id))
        assertTrue(store.listSessions(includeArchived = true).isEmpty())
    }

    @Test fun newSessionDoesNotLeakPreviousSessionMessages() {
        val store = ConversationSessionStore(context)
        val first = store.createSession("One")
        store.appendMessage(first.id, "user", "Private turn")
        val second = store.createSession("Two")
        assertTrue(store.loadMessages(second.id).isEmpty())
        assertEquals("Private turn", store.loadMessages(first.id).single().text)
        assertNotNull(second.id)
    }
}
