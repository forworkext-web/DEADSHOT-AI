package com.deadshot.ai.core.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgentTaskWorkerInputDataTest {
    @Test
    fun workManagerInputContainsOnlyOpaqueTaskAndAgentIdentifiers() {
        val data = buildAgentTaskInputData(
            taskId = "task-0123456789abcd",
            mode = BoardMode.NORMAL,
            agentIds = listOf("N1", "N2", "N3")
        )

        assertEquals("task-0123456789abcd", data.getString(AgentTaskWorker.KEY_TASK_ID))
        assertEquals("NORMAL", data.getString(AgentTaskWorker.KEY_BOARD_MODE))
        assertEquals("N1,N2,N3", data.getString(AgentTaskWorker.KEY_AGENT_IDS))
        assertNull(data.getString(AgentTaskWorker.KEY_OBJECTIVE))
    }
}
