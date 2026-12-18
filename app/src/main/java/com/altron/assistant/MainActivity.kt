package com.altron.assistant

class MainActivity {
    private val executor = CommandExecutor()

    fun handleInput(rawText: String, mode: AssistantMode = AssistantMode.JARVIS): AssistantResponse {
        val command = AssistantCommand(
            id = System.currentTimeMillis().toString(),
            rawText = rawText,
            mode = mode
        )
        return executor.execute(command)
    }
}
