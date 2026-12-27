package com.deadshot.ai.core.providers

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Qwen3DiagnosticSnapshotInstrumentedTest {
    @Test fun capturesUsefulEvidenceWithoutForcingNativeEngineInitialization() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val runtime = Qwen3Runtime.getInstance(context)
        val stateBefore = runtime.nativeEngineStateName

        val report = Qwen3DiagnosticSnapshot.create(
            context = context,
            runtime = runtime,
            lastOperation = "Qwen3 load diagnostic test"
        )

        assertTrue(report.contains("\"DEADSHOT_QWEN3_DIAGNOSTIC\""))
        assertTrue(report.contains("\"ram_available_bytes\""))
        assertTrue(report.contains("\"process_pss_kb\""))
        assertTrue(report.contains("\"model_sha256_status\""))
        assertTrue(report.contains("\"last_ui_operation\""))
        assertFalse(report.contains(context.filesDir.absolutePath))
        assertTrue(runtime.nativeEngineStateName == stateBefore)
    }
}
