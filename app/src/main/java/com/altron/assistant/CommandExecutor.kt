package com.altron.assistant

class CommandExecutor {

    fun execute(command: AssistantCommand): AssistantResponse {
        val text = command.rawText.trim().lowercase()

        return when {
            text.isEmpty() -> AssistantResponse(
                replyText = "কোনো কমান্ড পাওয়া যায়নি।",
                action = "NONE",
                isSuccess = false
            )
            text.contains("status") || text.contains("স্ট্যাটাস") -> AssistantResponse(
                replyText = "Altron সিস্টেম সক্রিয় আছে (${command.mode.name} মোড)।",
                action = "STATUS",
                isSuccess = true
            )
            text.contains("time") || text.contains("সময়") -> AssistantResponse(
                replyText = "বর্তমান টাইমস্ট্যাম্প: ${command.timestamp}",
                action = "TIME",
                isSuccess = true
            )
            else -> AssistantResponse(
                replyText = "কমান্ড গ্রহণ করা হয়েছে: ${command.rawText}",
                action = "ECHO",
                isSuccess = true
            )
        }
    }
}
