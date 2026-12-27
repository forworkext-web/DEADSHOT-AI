package com.deadshot.ai.core.meeting

import android.content.Context
import com.deadshot.ai.core.device.BoardMeetingCommand

/**
 * Narrow voice-to-boardroom boundary. The audio service remains the single
 * microphone owner; meeting code receives only the parsed owner command.
 */
fun interface BoardMeetingCommandHandler {
    suspend fun handle(context: Context, command: BoardMeetingCommand): String
}

object BoardMeetingCommandBridge {
    @Volatile
    var handler: BoardMeetingCommandHandler? = null

    suspend fun dispatch(context: Context, command: BoardMeetingCommand): String {
        val activeHandler = handler
            ?: return "Board Meeting is not available yet: its meeting runtime has not been initialized."
        return activeHandler.handle(context, command)
    }
}
