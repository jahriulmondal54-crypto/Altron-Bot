package com.example.model

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class AltronBrainV2NetConfig(
    val endpointUrl: String = "https://api.openai.com/v1/chat/completions",
    val apiKey: String = "",
    val model: String = "gpt-4o-mini",
    val timeoutMs: Int = 20_000,
    val systemPrompt: String = """
        You are Altron, a polite, thoughtful, calm, and intelligent AI brain inside an Android app.
        Respond naturally in the same language as the user (Hindi, English, or Hinglish).
        Do not lock the output language; let MainActivity handle speech and TTS language settings.
        Think carefully before answering, stay respectful and clear, and give practical help.
    """.trimIndent()
)

interface AltronConnectedBrainNode {
    val brainId: String
    fun onBrainSwitched(activeBrainId: String) {}
    fun onSharedMessage(text: String, role: String, sourceBrainId: String) {}
    fun onFogSynced(scale: Float, sourceBrainId: String) {}
    fun onExternalCommand(command: String, payload: String, sourceBrainId: String) {}
}

interface AltronVoiceSink {
    val sinkId: String
    fun onAiTextReady(text: String, sourceBrainId: String, languageHint: String)
    fun onVoiceAmplitude(level: Float) {}
    fun stopVoice() {}
}

object AltronBrainV2 {
    private const val PREFS_NAME = "altron_brain_v2_prefs"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_ENDPOINT = "endpoint_url"
    private const val KEY_MODEL = "model_name"
    private const val MAX_HISTORY_ENTRIES = 16

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var netConfig = AltronBrainV2NetConfig()

    @Volatile
    private var voiceSink: AltronVoiceSink? = null

    private val conversationHistory = ArrayList<Pair<String, String>>()
    private val connectedNodes = ConcurrentHashMap<String, AltronConnectedBrainNode>()
    private val knownBrainFactories = ConcurrentHashMap<String, (Context?) -> Unit>()

    private val _activeBrainId = MutableStateFlow("ALTRON_BRAIN_V2")
    val activeBrainId: StateFlow<String> = _activeBrainId.asStateFlow()

    fun registerBrain(node: AltronConnectedBrainNode) {
        connectedNodes[node.brainId] = node
        node.onBrainSwitched(_activeBrainId.value)
        node.onFogSynced(AltronBrandBridge.uiState.value.config.fogDensityScale, "MESH")
    }

    fun unregisterBrain(brainId: String) {
        connectedNodes.remove(brainId)
    }

    fun registerBrainFactory(brainId: String, activator: (Context?) -> Unit) {
        knownBrainFactories[brainId] = activator
    }

    fun connectedBrainIds(): List<String> =
        (connectedNodes.keys + knownBrainFactories.keys).distinct().sorted()

    fun attachVoiceSink(sink: AltronVoiceSink?) {
        voiceSink = sink
    }

    fun currentVoiceSinkId(): String? = voiceSink?.sinkId

    fun switchToBrain(
        brainId: String,
        context: Context? = null,
        statusBanner: String? = null
    ) {
        val cleanId = brainId.trim().ifEmpty { "ALTRON_BRAIN_V2" }
        _activeBrainId.value = cleanId
        AltronBrandBridge.updateBrandConfig { it.copy(brandId = cleanId) }
        AltronBrandBridge.setStatusBanner(statusBanner ?: "$cleanId: ACTIVE")
        knownBrainFactories[cleanId]?.invoke(context?.applicationContext)
        connectedNodes.values.forEach { it.onBrainSwitched(cleanId) }
        context?.applicationContext?.let { AltronBrandBridge.persistMemory(it) }
    }

    fun routeToBrain(
        targetBrainId: String,
        command: String,
        payload: String = "",
        sourceBrainId: String = _activeBrainId.value
    ): Boolean {
        val target = connectedNodes[targetBrainId] ?: return false
        target.onExternalCommand(command, payload, sourceBrainId)
        return true
    }

    fun broadcastMessage(
        text: String,
        role: String = "SYS",
        sourceBrainId: String = "ALTRON_BRAIN_V2",
        context: Context? = null,
        speakWithVoiceSink: Boolean = false
    ) {
        if (text.isBlank()) return
        AltronBrandBridge.pushMessage(
            text = text,
            isCodeBlock = text.contains("```") || text.contains("fun ") || text.contains("class "),
            extension = "txt",
            role = role,
            context = context?.applicationContext
        )
        connectedNodes.values.forEach { node ->
            if (node.brainId != sourceBrainId) {
                node.onSharedMessage(text, role, sourceBrainId)
            }
        }
        if (speakWithVoiceSink && role == "AI") {
            val langHint = AltronBrandBridge.uiState.value.voicePack.languageTag
            voiceSink?.onAiTextReady(text, sourceBrainId, langHint)
        }
    }

    fun attachContext(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            netConfig = netConfig.copy(
                endpointUrl = prefs.getString(KEY_ENDPOINT, netConfig.endpointUrl) ?: netConfig.endpointUrl,
                apiKey = prefs.getString(KEY_API_KEY, netConfig.apiKey) ?: netConfig.apiKey,
                model = prefs.getString(KEY_MODEL, netConfig.model) ?: netConfig.model
            )
        }
    }

    fun configureNetwork(
        context: Context? = null,
        endpointUrl: String? = null,
        apiKey: String? = null,
        model: String? = null
    ) {
        netConfig = netConfig.copy(
            endpointUrl = endpointUrl?.trim()?.ifBlank { netConfig.endpointUrl } ?: netConfig.endpointUrl,
            apiKey = apiKey?.trim() ?: netConfig.apiKey,
            model = model?.trim()?.ifBlank { netConfig.model } ?: netConfig.model
        )
        context?.applicationContext?.let { ctx ->
            runCatching {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                    .putString(KEY_ENDPOINT, netConfig.endpointUrl)
                    .putString(KEY_API_KEY, netConfig.apiKey)
                    .putString(KEY_MODEL, netConfig.model)
                    .apply()
            }
        }
    }

    fun activateBrain(
        context: Context? = null,
        fogDensityScale: Float = 1.45f,
        statusBanner: String = "ALTRON_BRAIN_V2: ONLINE"
    ) {
        context?.let { attachContext(it) }
        _activeBrainId.value = "ALTRON_BRAIN_V2"
        val current = AltronBrandBridge.uiState.value.config
        val updated = current.copy(
            brandId = "ALTRON_BRAIN_V2",
            fogVioletColor = Color(0xFF9C27B0),
            fogBlueColor = Color(0xFF2979FF),
            fogCyanColor = Color(0xFF00E5FF),
            fogMagentaColor = Color(0xFFE040FB),
            fogAmberColor = Color(0xFFFFB300),
            fogDensityScale = fogDensityScale.coerceIn(0.35f, 2.5f)
        )
        AltronBrandBridge.applyFullBrandConfig(updated)
        AltronBrandBridge.setStatusBanner(statusBanner)
        connectedNodes.values.forEach {
            it.onBrainSwitched("ALTRON_BRAIN_V2")
            it.onFogSynced(updated.fogDensityScale, "ALTRON_BRAIN_V2")
        }
        context?.applicationContext?.let { AltronBrandBridge.persistMemory(it) }
    }

    fun setFogScaleSynced(scale: Float, sourceBrainId: String = "ALTRON_BRAIN_V2") {
        val clamped = scale.coerceIn(0.35f, 2.5f)
        AltronBrandBridge.setFogDensityScale(clamped)
        AltronBrandBridge.setStatusBanner("$sourceBrainId FOG: ${"%.2f".format(clamped)}x")
        connectedNodes.values.forEach { node ->
            if (node.brainId != sourceBrainId) {
                node.onFogSynced(clamped, sourceBrainId)
            }
        }
    }

    fun ask(
        prompt: String,
        context: Context? = null,
        speakWithVoiceSink: Boolean = true,
        onResult: ((String) -> Unit)? = null
    ) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) return

        context?.let { attachContext(it) }
        val appContext = context?.applicationContext
        _activeBrainId.value = "ALTRON_BRAIN_V2"
        AltronBrandBridge.setStatusBanner("BRAIN_V2: THINKING...")
        AltronBrandBridge.updateVoiceLevel(0.45f)

        scope.launch {
            val reply = withContext(Dispatchers.IO) {
                fetchInternetReply(cleanPrompt)
            }
            recordTurn(cleanPrompt, reply)
            AltronBrandBridge.updateVoiceLevel(0f)
            AltronBrandBridge.setStatusBanner("ALTRON_BRAIN_V2: READY")
            broadcastMessage(
                text = reply,
                role = "AI",
                sourceBrainId = "ALTRON_BRAIN_V2",
                context = appContext,
                speakWithVoiceSink = speakWithVoiceSink
            )
            onResult?.invoke(reply)
        }
    }

    fun clearMemory() {
        synchronized(conversationHistory) {
            conversationHistory.clear()
        }
        voiceSink?.stopVoice()
        AltronBrandBridge.setStatusBanner("BRAIN_V2: MEMORY CLEARED")
    }

    private fun recordTurn(userMsg: String, aiMsg: String) {
        synchronized(conversationHistory) {
            conversationHistory.add("user" to userMsg)
            conversationHistory.add("assistant" to aiMsg)
            while (conversationHistory.size > MAX_HISTORY_ENTRIES) {
                conversationHistory.removeAt(0)
            }
        }
    }

    private fun fetchInternetReply(userPrompt: String): String {
        val cfg = netConfig
        if (cfg.apiKey.isBlank()) {
            return buildPoliteFallback(
                userPrompt,
                "API key सेट नहीं है। AltronBrainV2.configureNetwork(context, apiKey = \"...\") से key जोड़ो।"
            )
        }

        var conn: HttpURLConnection? = null
        return runCatching {
            val url = URL(cfg.endpointUrl)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = cfg.timeoutMs
                readTimeout = cfg.timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
            }

            val voiceHint = AltronBrandBridge.uiState.value.voicePack.languageTag
            val linkedBrains = connectedBrainIds().joinToString(", ").ifBlank { "AltronBrandBridge" }
            val historySnapshot = synchronized(conversationHistory) { conversationHistory.toList() }

            val messagesArray = JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put(
                        "content",
                        "${cfg.systemPrompt}\nActive MainActivity voice hint: $voiceHint (do not force-lock text language).\nConnected brains: $linkedBrains."
                    )
                })
                for ((role, content) in historySnapshot) {
                    put(JSONObject().apply {
                        put("role", role)
                        put("content", content)
                    })
                }
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userPrompt)
                })
            }

            val payload = JSONObject().apply {
                put("model", cfg.model)
                put("messages", messagesArray)
                put("temperature", 0.65)
            }.toString()

            OutputStreamWriter(conn!!.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload)
                writer.flush()
            }

            val code = conn!!.responseCode
            val stream = if (code in 200..299) conn!!.inputStream else conn!!.errorStream
            val body = stream?.let { s ->
                BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()

            if (code !in 200..299) {
                return@runCatching buildPoliteFallback(
                    userPrompt,
                    "सर्वर से HTTP $code आया। थोड़ी देर बाद फिर कोशिश करो।"
                )
            }

            extractAssistantText(body).ifBlank {
                buildPoliteFallback(userPrompt, "सर्वर से खाली जवाब आया।")
            }
        }.getOrElse { ex ->
            buildPoliteFallback(
                userPrompt,
                "इंटरनेट कनेक्शन में दिक्कत आई: ${ex.message ?: "network unreachable"}"
            )
        }.also {
            conn?.disconnect()
        }
    }

    private fun extractAssistantText(rawJson: String): String {
        if (rawJson.isBlank()) return ""
        return runCatching {
            val root = JSONObject(rawJson)
            val choices = root.optJSONArray("choices")
            if (choices != null && choices.length() > 0) {
                val first = choices.optJSONObject(0)
                val msg = first?.optJSONObject("message")
                val content = msg?.optString("content", "").orEmpty()
                if (content.isNotBlank()) return@runCatching content.trim()
            }
            root.optString("output_text", "").trim()
        }.getOrDefault("")
    }

    private fun buildPoliteFallback(prompt: String, reason: String): String {
        return "माफ़ करना, अभी सीधा ऑनलाइन जवाब नहीं मिल पाया ($reason)। तुम्हारा सवाल नोट हो गया है: \"$prompt\""
    }
}
