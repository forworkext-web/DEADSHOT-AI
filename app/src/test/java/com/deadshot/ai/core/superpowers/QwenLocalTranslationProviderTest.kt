package com.deadshot.ai.core.superpowers

import com.deadshot.ai.core.brain.DataSensitivity
import com.deadshot.ai.core.brain.ModelRequest
import com.deadshot.ai.core.brain.ModelResponse
import com.deadshot.ai.core.brain.ProviderMode
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QwenLocalTranslationProviderTest {
    @Test fun privateTranslationUsesOnlyTheLocalMasterBrain() = runBlocking {
        var captured: ModelRequest? = null
        val provider = QwenLocalTranslationProvider(Mutex()) { request ->
            captured = request
            Result.success(ModelResponse("বাংলা অনুবাদ", "local-qwen3-1.7b"))
        }
        val engine = UniversalLanguageEngine(provider)
        val result = engine.execute(
            SuperpowerContext(cloudDataTransferAllowed = false),
            SuperpowerRequest(
                requestId = "local-translate-01",
                text = "A private project sentence.",
                sourceLanguage = "English",
                targetLanguage = "Bengali",
                privateDataIncluded = true
            )
        )

        assertEquals(SuperpowerStatus.COMPLETED, result.status)
        assertEquals("বাংলা অনুবাদ", result.output["translation"])
        assertEquals(ProviderMode.LOCAL_ONLY, captured?.providerMode)
        assertEquals(DataSensitivity.CONFIDENTIAL, captured?.sensitivity)
        assertTrue(captured?.prompt?.contains("A private project sentence.") == true)
    }

    @Test fun invalidAndEmptyTranslationInputsAreRejected() = runBlocking {
        val provider = QwenLocalTranslationProvider(Mutex()) { _ ->
            Result.success(ModelResponse("translation", "local-qwen3-1.7b"))
        }
        assertTrue(runCatching { provider.translate("", "English", "Bengali") }.isFailure)
        assertTrue(runCatching { provider.translate("hello", "", "Bengali") }.isFailure)
        assertTrue(runCatching { provider.translate("hello", "English", "") }.isFailure)
    }
}
