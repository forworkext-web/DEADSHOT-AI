package com.deadshot.ai.core.agent

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EncryptedBoardRuntimeStateStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun valuesRoundTripWithoutPlaintextInSharedPreferences() {
        context.getSharedPreferences("deadshot_board_runtime_encrypted", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val store = EncryptedBoardRuntimeStateStore(context)
        val secret = "owner task text: sensitive project details"
        assertEquals(true, store.edit().putString("agent_task_history", secret).commit())

        assertEquals(secret, store.getString("agent_task_history", null))
        val stored = context.getSharedPreferences("deadshot_board_runtime_encrypted", Context.MODE_PRIVATE)
            .getString("sealed:agent_task_history", null)
        assertNotNull(stored)
        assertFalse(stored!!.contains(secret))
    }

    @Test
    fun migratesLegacyPlaintextAndClearsTheOldCopy() {
        val legacy = context.getSharedPreferences("deadshot_master_agent_runtime", Context.MODE_PRIVATE)
        legacy.edit().clear().putString("agent_task_history", "old private task report").commit()
        context.getSharedPreferences("deadshot_board_runtime_encrypted", Context.MODE_PRIVATE)
            .edit().clear().commit()

        val store = EncryptedBoardRuntimeStateStore(context)

        assertEquals("old private task report", store.getString("agent_task_history", null))
        assertFalse(legacy.contains("agent_task_history"))
    }
}
