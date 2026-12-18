package com.altron.assistant

enum class AssistantMode {
    JARVIS,
    ULTRON
}

data class AssistantCommand(
    val id: String,
    val rawText: String,
    val mode: AssistantMode = AssistantMode.JARVIS,
    val timestamp: Long = System.currentTimeMillis()
)

data class AssistantResponse(
    val replyText: String,
    val action: String? = null,
    val isSuccess: Boolean = true
)
