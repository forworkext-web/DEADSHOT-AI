package com.deadshot.ai.core.audio

import android.content.Context
import com.deadshot.ai.core.memory.ConversationSessionStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID

enum class AudioUiMode { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

data class AudioUiState(
    val mode: AudioUiMode = AudioUiMode.IDLE,
    val status: String = "Audio is idle.",
    val interactionId: Long = 0L,
    val transcript: String = "",
    val response: String? = null,
    val source: String = "voice",
)

sealed class AudioUiEvent {
    abstract val sequenceId: Long
    abstract val interactionId: Long
    abstract val source: String

    data class Transcript(
        override val sequenceId: Long,
        override val interactionId: Long,
        override val source: String,
        val text: String,
    ) : AudioUiEvent()

    data class Response(
        override val sequenceId: Long,
        override val interactionId: Long,
        override val source: String,
        val text: String,
    ) : AudioUiEvent()

    data class Error(
        override val sequenceId: Long,
        override val interactionId: Long,
        override val source: String,
        val message: String,
    ) : AudioUiEvent()
}

/**
 * Process-local audio UI state.
 *
 * The latest-state flow drives the Orb. A bounded, lock-ordered event log
 * preserves each transcript and response independently so concurrent voice
 * and environmental requests cannot overwrite one another before Chat sees them.
 */
object AudioUiStateStore {
    private const val MAX_RETAINED_EVENTS = 64
    private const val MAX_JOURNAL_MESSAGE_CHARS = 7_900
    private const val MAX_PENDING_INTERACTIONS = 128
    private val processJournalId = UUID.randomUUID().toString()
    private val interactionIds = AtomicLong(0L)
    private val eventSequenceIds = AtomicLong(0L)
    private val eventLock = Any()
    private val sourceByInteraction = LinkedHashMap<Long, String>()
    private val sessionByInteraction = LinkedHashMap<Long, String>()
    @Volatile private var conversationJournal: ConversationSessionStore? = null
    @Volatile private var activeSessionId: String? = null

    /** Initialize durable encrypted transcript journaling before the mic service starts. */
    fun configure(context: Context) = synchronized(eventLock) {
        if (conversationJournal == null) {
            val store = ConversationSessionStore(context.applicationContext)
            conversationJournal = store
            activeSessionId = runCatching { store.getOrCreateActiveSession().id }.getOrNull()
        }
    }

    /** Return the process-wide journal instance so all writers share one file lock. */
    fun conversationStore(context: Context): ConversationSessionStore {
        configure(context)
        return synchronized(eventLock) {
            conversationJournal ?: ConversationSessionStore(context.applicationContext).also { conversationJournal = it }
        }
    }

    /** Begin a distinct chat while keeping older sessions available in History. */
    fun beginNewSession(context: Context): String = synchronized(eventLock) {
        val store = conversationJournal ?: ConversationSessionStore(context.applicationContext).also { conversationJournal = it }
        store.createSession().id.also { activeSessionId = it }
    }

    fun selectSession(sessionId: String): Boolean = synchronized(eventLock) {
        val store = conversationJournal ?: return@synchronized false
        if (store.listSessions(includeArchived = true).none { it.id == sessionId }) return@synchronized false
        activeSessionId = sessionId
        true
    }

    fun currentSessionId(): String? = activeSessionId

    private fun journal(role: String, text: String, messageId: String, targetSessionId: String? = null) {
        val store = conversationJournal ?: return
        val safeText = if (text.length <= MAX_JOURNAL_MESSAGE_CHARS) text
            else text.take(MAX_JOURNAL_MESSAGE_CHARS - 32) + "\\n[Transcript truncated for encrypted storage]"
        val preferred = targetSessionId ?: activeSessionId
        val firstAttempt = preferred?.let {
            runCatching { store.appendMessage(it, role, safeText, messageId = messageId) }
        }
        if (firstAttempt?.isSuccess == true) return
        val fallback = runCatching { store.getOrCreateActiveSession().id }.getOrNull() ?: return
        activeSessionId = fallback
        runCatching { store.appendMessage(fallback, role, safeText, messageId = messageId) }
    }

    private fun rememberSessionLocked(interactionId: Long) {
        activeSessionId?.let { sessionByInteraction[interactionId] = it }
        while (sessionByInteraction.size > MAX_PENDING_INTERACTIONS) {
            val oldest = sessionByInteraction.entries.firstOrNull()?.key ?: break
            sessionByInteraction.remove(oldest)
        }
    }

    private val mutable = MutableStateFlow(AudioUiState())
    val state: StateFlow<AudioUiState> = mutable.asStateFlow()

    private val mutableNavigationRequests = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val navigationRequests: SharedFlow<String> = mutableNavigationRequests.asSharedFlow()

    /** Only known app destinations can be requested by deterministic voice commands. */
    fun requestNavigation(route: String) {
        if (route in setOf("chat", "browser", "history", "connectors", "repository", "security")) {
            mutableNavigationRequests.tryEmit(route)
        }
    }

    private val mutableEvents = MutableStateFlow<List<AudioUiEvent>>(emptyList())
    val events: StateFlow<List<AudioUiEvent>> = mutableEvents.asStateFlow()

    private fun appendEventLocked(event: AudioUiEvent) {
        mutableEvents.value = (mutableEvents.value + event).takeLast(MAX_RETAINED_EVENTS)
    }

    // The cursor lives in the process-wide store, not in a Composable. Chat can
    // leave/re-enter without replaying old events, while events emitted off-screen
    // remain pending for the next Chat visit.
    private var lastConsumedEventSequence = 0L

    fun consumePendingEvents(): List<AudioUiEvent> = synchronized(eventLock) {
        val pending = mutableEvents.value.filter { it.sequenceId > lastConsumedEventSequence }
        if (pending.isNotEmpty()) {
            lastConsumedEventSequence = pending.last().sequenceId
        }
        pending
    }

    private fun rememberSourceLocked(id: Long, source: String) {
        sourceByInteraction[id] = source
        while (sourceByInteraction.size > MAX_PENDING_INTERACTIONS) {
            val oldest = sourceByInteraction.entries.firstOrNull()?.key ?: break
            sourceByInteraction.remove(oldest)
        }
    }

    fun initializing(message: String = "Preparing verified Wake Word and offline speech models…") = synchronized(eventLock) {
        mutable.value = mutable.value.copy(
            mode = AudioUiMode.IDLE,
            status = message,
            response = null,
        )
    }

    fun armed() = synchronized(eventLock) {
        mutable.value = mutable.value.copy(
            mode = AudioUiMode.LISTENING,
            status = "Wake-word listener is active.",
        )
    }

    fun listening() = synchronized(eventLock) {
        mutable.value = mutable.value.copy(
            mode = AudioUiMode.LISTENING,
            status = "Wake phrase detected. Listening for your command.",
        )
    }

    fun transcript(text: String): Long = synchronized(eventLock) {
        val id = interactionIds.incrementAndGet()
        rememberSourceLocked(id, "voice")
        rememberSessionLocked(id)
        journal("user", text, "voice-$processJournalId-$id-user", sessionByInteraction[id])
        mutable.value = AudioUiState(
            mode = AudioUiMode.THINKING,
            status = "Processing your voice command on-device where available.",
            interactionId = id,
            transcript = text,
            response = null,
            source = "voice",
        )
        appendEventLocked(
            AudioUiEvent.Transcript(
                sequenceId = eventSequenceIds.incrementAndGet(),
                interactionId = id,
                source = "voice",
                text = text,
            )
        )
        id
    }

    fun environmentalEvent(text: String): Long = synchronized(eventLock) {
        val id = interactionIds.incrementAndGet()
        rememberSourceLocked(id, "environment")
        rememberSessionLocked(id)
        journal("system", "Environmental sound detected: $text", "environment-$processJournalId-$id", sessionByInteraction[id])
        mutable.value = AudioUiState(
            mode = AudioUiMode.THINKING,
            status = "Environmental sound detected. Sending event context to the Master Brain.",
            interactionId = id,
            transcript = text,
            response = null,
            source = "environment",
        )
        appendEventLocked(
            AudioUiEvent.Transcript(
                sequenceId = eventSequenceIds.incrementAndGet(),
                interactionId = id,
                source = "environment",
                text = text,
            )
        )
        id
    }

    fun response(id: Long, text: String) = synchronized(eventLock) {
        if (id <= 0L) return@synchronized
        val source = sourceByInteraction.remove(id)
            ?: if (mutable.value.interactionId == id) mutable.value.source else "voice"
        val targetSessionId = sessionByInteraction.remove(id)
        journal("assistant", text, "voice-$processJournalId-$id-assistant", targetSessionId)

        // Always append the result; a newer interaction must not erase an older response.
        appendEventLocked(
            AudioUiEvent.Response(
                sequenceId = eventSequenceIds.incrementAndGet(),
                interactionId = id,
                source = source,
                text = text,
            )
        )

        if (mutable.value.interactionId == id) {
            mutable.value = mutable.value.copy(
                mode = AudioUiMode.IDLE,
                status = if (source == "voice") {
                    "Voice command processed."
                } else {
                    "Environmental sound event processed."
                },
                response = text,
            )
        }
    }

    fun thinking(message: String = "DEADSHOT is thinking.") = synchronized(eventLock) {
        mutable.value = mutable.value.copy(mode = AudioUiMode.THINKING, status = message)
    }

    /** Finish only a thinking state; preserve Always-Ready listening when requested. */
    fun thinkingFinished(
        message: String = "DEADSHOT is ready.",
        listeningAgain: Boolean = false
    ) = synchronized(eventLock) {
        if (mutable.value.mode == AudioUiMode.THINKING) {
            mutable.value = mutable.value.copy(
                mode = if (listeningAgain) AudioUiMode.LISTENING else AudioUiMode.IDLE,
                status = if (listeningAgain) "Wake-word listener is active." else message
            )
        }
    }

    fun speaking() = synchronized(eventLock) {
        mutable.value = mutable.value.copy(
            mode = AudioUiMode.SPEAKING,
            status = "DEADSHOT is speaking.",
        )
    }

    fun idle(message: String = "Audio is idle.") = synchronized(eventLock) {
        mutable.value = mutable.value.copy(mode = AudioUiMode.IDLE, status = message)
    }

    fun error(message: String) = synchronized(eventLock) {
        journal("system", "Audio error: $message", "audio-error-$processJournalId-${eventSequenceIds.get() + 1}")
        mutable.value = mutable.value.copy(mode = AudioUiMode.ERROR, status = message)
        appendEventLocked(
            AudioUiEvent.Error(
                sequenceId = eventSequenceIds.incrementAndGet(),
                interactionId = mutable.value.interactionId,
                source = "system",
                message = message,
            )
        )
    }
}
