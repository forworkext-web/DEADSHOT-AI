package com.deadshot.ai.core.character

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class DebateSessionState { IDLE, RUNNING, PAUSED, STOPPED }

data class DebateSessionSnapshot(
    val state: DebateSessionState = DebateSessionState.IDLE,
    val topic: String = "",
    val updatedAtEpochMs: Long = 0L
)

/** Voice-controlled, cooperative session gate. Pause takes effect at the next safe round boundary. */
object DualCharacterDebateSessionController {
    private val mutableState = MutableStateFlow(DebateSessionSnapshot())
    val state: StateFlow<DebateSessionSnapshot> = mutableState.asStateFlow()

    @Volatile private var activeJob: Job? = null
    @Volatile private var resumeGate: CompletableDeferred<Unit>? = null

    @Synchronized
    fun begin(job: Job, topic: String) {
        check(activeJob == null || activeJob?.isCompleted != false) {
            "A dual-character debate is already active."
        }
        activeJob = job
        resumeGate = null
        publish(DebateSessionState.RUNNING, topic)
        job.invokeOnCompletion {
            synchronized(this) {
                if (activeJob === job) {
                    activeJob = null
                    resumeGate?.complete(Unit)
                    resumeGate = null
                    if (mutableState.value.state != DebateSessionState.STOPPED) {
                        publish(DebateSessionState.IDLE, topic)
                    }
                }
            }
        }
    }

    suspend fun awaitRoundPermission() {
        while (true) {
            val gate = synchronized(this) {
                if (mutableState.value.state != DebateSessionState.PAUSED) null
                else resumeGate ?: CompletableDeferred<Unit>().also { resumeGate = it }
            } ?: return
            gate.await()
        }
    }

    @Synchronized
    fun pauseByVoice(): String {
        if (activeJob?.isActive != true || mutableState.value.state != DebateSessionState.RUNNING) {
            return "এখন কোনো Debate চলছে না, তাই Pause করা যায়নি।"
        }
        resumeGate = CompletableDeferred()
        publish(DebateSessionState.PAUSED, mutableState.value.topic)
        return "Debate Pause করা হয়েছে। Resume বললে আবার চলবে; Stop বললে বন্ধ হবে।"
    }

    @Synchronized
    fun resumeByVoice(): String {
        if (activeJob?.isActive != true || mutableState.value.state != DebateSessionState.PAUSED) {
            return "কোনো Pause করা Debate পাওয়া যায়নি।"
        }
        publish(DebateSessionState.RUNNING, mutableState.value.topic)
        resumeGate?.complete(Unit)
        resumeGate = null
        return "Debate আবার চালু হয়েছে।"
    }

    @Synchronized
    fun stopByVoice(): String {
        val job = activeJob
        if (job?.isActive != true) return "এখন কোনো Debate চলছে না।"
        publish(DebateSessionState.STOPPED, mutableState.value.topic)
        resumeGate?.complete(Unit)
        resumeGate = null
        job.cancel(kotlinx.coroutines.CancellationException("Owner voice command stopped the debate."))
        activeJob = null
        return "Debate বন্ধ করা হয়েছে। ইতিমধ্যে তৈরি হওয়া Transcript History-তে সংরক্ষিত আছে।"
    }

    /** Returns a response only for explicit control verbs; unrelated debate discussion is ignored. */
    fun handleVoiceCommand(transcript: String): String? {
        val text = transcript.lowercase(Locale.ROOT)
        val refersToDebate = listOf("debate", "ডিবেট", "বিতর্ক", "আলোচনা").any(text::contains)
        if (!refersToDebate) return null
        return when {
            listOf("pause", "পজ", "থামিয়ে রাখ", "বিরতি").any(text::contains) -> pauseByVoice()
            listOf("resume", "রিজিউম", "চালিয়ে যাও", "আবার শুরু", "আবার চালু", "continue").any(text::contains) -> resumeByVoice()
            listOf("stop", "বন্ধ কর", "থামাও", "cancel").any(text::contains) -> stopByVoice()
            else -> null
        }
    }

    @Synchronized
    fun finish(job: Job) {
        // A cancelled older session must never clear a newer debate started immediately after Stop.
        if (activeJob !== job) return
        val topic = mutableState.value.topic
        if (mutableState.value.state != DebateSessionState.STOPPED) publish(DebateSessionState.IDLE, topic)
        activeJob = null
        resumeGate?.complete(Unit)
        resumeGate = null
    }

    private fun publish(state: DebateSessionState, topic: String) {
        mutableState.value = DebateSessionSnapshot(state, topic, System.currentTimeMillis())
    }
}
