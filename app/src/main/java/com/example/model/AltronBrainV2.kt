package com.example.model

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class AltronGraphicsQuality(
    val coreCount: Int,
    val mainCount: Int,
    val fogCount: Int,
    val microCount: Int,
    val budgetPerFrame: Int,
    val defaultFogScale: Float,
    val spinSpeed: Float,
    val fogAlpha: Float
) {
    ULTRA_SMOOTH(1800, 3200, 2600, 2800, 4800, 0.78f, 0.28f, 0.56f),
    SMOOTH_60(2800, 4800, 4200, 4600, 6800, 0.92f, 0.32f, 0.64f),
    GALAXY_RICH(3800, 6600, 6200, 7200, 8800, 1.05f, 0.34f, 0.72f)
}

data class AltronFogOrbitState(
    val yawDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val spinSpeed: Float = 0.32f,
    val fogScale: Float = 0.92f,
    val lockToParticles: Boolean = true,
    val driftPhase: Float = 0f,
    val sourceBrainId: String = "ALTRON_BRAIN_V2",
    val primaryColor: Color = Color(0xFF9D4EDD),
    val secondaryColor: Color = Color(0xFF00E5FF),
    val accentColor: Color = Color(0xFFFF7A18),
    val fogAlpha: Float = 0.64f
)

data class AltronBrainV2NetConfig(
    val endpointUrl: String = "https://api.openai.com/v1/chat/completions",
    val apiKey: String = "",
    val model: String = "gpt-4o-mini",
    val timeoutMs: Int = 10_000,
    val systemPrompt: String = """
        You are Altron V2, a calm, thoughtful, intelligent, and decisive AI inside an Android app.
        Listen closely to every detail the user shares, understand their intent, and reply clearly so the user feels genuinely understood and guided.
        Match the user's language naturally (Hindi, Hinglish, English, or Urdu) without locking TTS language.
        Keep answers practical, warm, concise, and free of robotic apologies.
    """.trimIndent()
)

interface AltronConnectedBrainNode {
    val brainId: String
    fun onBrainSwitched(activeBrainId: String) {}
    fun onSharedMessage(text: String, role: String, sourceBrainId: String) {}
    fun onFogSynced(scale: Float, sourceBrainId: String) {}
    fun onFogOrbitUpdated(orbit: AltronFogOrbitState) {}
    fun onExternalCommand(command: String, payload: String, sourceBrainId: String) {}
}

interface AltronVoiceSink {
    val sinkId: String
    fun onAiTextReady(text: String, sourceBrainId: String, languageHint: String)
    fun onVoiceAmplitude(level: Float) {}
    fun stopVoice() {}
}

interface AltronDeviceActionBridge {
    fun onToggleFeature(featureKey: String, enable: Boolean, context: Context): Boolean
    fun onPlaceCall(phoneNumber: String, directCall: Boolean, context: Context): Boolean
}

object AltronBrainV2 {
    private const val PREFS_NAME = "altron_brain_v2_prefs"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_ENDPOINT = "endpoint_url"
    private const val KEY_MODEL = "model_name"
    private const val KEY_GFX_MODE = "gfx_quality_mode"
    private const val MAX_HISTORY_ENTRIES = 18
    private const val CONNECT_TIMEOUT_MS = 4_500

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile private var netConfig = AltronBrainV2NetConfig()
    @Volatile private var graphicsQuality: AltronGraphicsQuality = AltronGraphicsQuality.SMOOTH_60
    @Volatile private var currentFogScale: Float = AltronGraphicsQuality.SMOOTH_60.defaultFogScale
    @Volatile private var voiceSink: AltronVoiceSink? = null
    @Volatile private var deviceActionBridge: AltronDeviceActionBridge? = null

    private val conversationHistory = ArrayList<Pair<String, String>>()
    private val connectedNodes = ConcurrentHashMap<String, AltronConnectedBrainNode>()
    private val knownBrainFactories = ConcurrentHashMap<String, (Context?) -> Unit>()

    private val _activeBrainId = MutableStateFlow("ALTRON_BRAIN_V2")
    val activeBrainId: StateFlow<String> = _activeBrainId.asStateFlow()

    private val _fogOrbitState = MutableStateFlow(
        AltronFogOrbitState(
            spinSpeed = graphicsQuality.spinSpeed,
            fogScale = currentFogScale,
            fogAlpha = graphicsQuality.fogAlpha
        )
    )
    val fogOrbitState: StateFlow<AltronFogOrbitState> = _fogOrbitState.asStateFlow()

    fun attachDeviceActionBridge(bridge: AltronDeviceActionBridge?) { deviceActionBridge = bridge }

    fun registerBrain(node: AltronConnectedBrainNode) {
        connectedNodes[node.brainId] = node
        node.onBrainSwitched(_activeBrainId.value)
        node.onFogSynced(currentFogScale, "MESH")
        node.onFogOrbitUpdated(_fogOrbitState.value)
    }

    fun unregisterBrain(brainId: String) { connectedNodes.remove(brainId) }

    fun registerBrainFactory(brainId: String, activator: (Context?) -> Unit) {
        knownBrainFactories[brainId] = activator
    }

    fun connectedBrainIds(): List<String> =
        (connectedNodes.keys + knownBrainFactories.keys).distinct().sorted()

    fun attachVoiceSink(sink: AltronVoiceSink?) { voiceSink = sink }
    fun currentVoiceSinkId(): String? = voiceSink?.sinkId
    fun currentGraphicsQuality(): AltronGraphicsQuality = graphicsQuality

    fun syncGalaxyRotation(
        yawDeg: Float,
        pitchDeg: Float,
        deltaTimeSec: Float = 0.016f,
        lockToParticles: Boolean = true,
        sourceBrainId: String = _activeBrainId.value
    ) {
        val dt = deltaTimeSec.coerceIn(0f, 0.05f)
        val prev = _fogOrbitState.value
        val lockedOrbit = prev.copy(
            yawDeg = if (lockToParticles) yawDeg else prev.yawDeg,
            pitchDeg = if (lockToParticles) pitchDeg else prev.pitchDeg,
            spinSpeed = graphicsQuality.spinSpeed,
            fogScale = currentFogScale,
            lockToParticles = lockToParticles,
            driftPhase = (prev.driftPhase + dt * graphicsQuality.spinSpeed * 60f) % 360f,
            sourceBrainId = sourceBrainId
        )
        _fogOrbitState.value = lockedOrbit
        connectedNodes.values.forEach {
            if (it.brainId != sourceBrainId) it.onFogOrbitUpdated(lockedOrbit)
        }
    }

    fun syncFogColors(
        primary: Color = Color(0xFF9D4EDD),
        secondary: Color = Color(0xFF00E5FF),
        accent: Color = Color(0xFFFF7A18),
        alpha: Float = graphicsQuality.fogAlpha,
        sourceBrainId: String = _activeBrainId.value
    ) {
        val next = _fogOrbitState.value.copy(
            primaryColor = primary,
            secondaryColor = secondary,
            accentColor = accent,
            fogAlpha = alpha.coerceIn(0.25f, 0.90f),
            sourceBrainId = sourceBrainId
        )
        _fogOrbitState.value = next
        connectedNodes.values.forEach {
            if (it.brainId != sourceBrainId) it.onFogOrbitUpdated(next)
        }
    }

    fun setGraphicsQuality(quality: AltronGraphicsQuality, context: Context? = null, persist: Boolean = true) {
        graphicsQuality = quality
        currentFogScale = quality.defaultFogScale.coerceIn(0.35f, 1.5f)
        val updated = AltronBrandBridge.uiState.value.config.copy(
            coreParticleCount = quality.coreCount,
            mainParticleCount = quality.mainCount,
            fogParticleCount = quality.fogCount,
            microFogCount = quality.microCount,
            maxRenderBudgetPerFrame = quality.budgetPerFrame,
            baseSpinSpeed = quality.spinSpeed,
            fogVioletColor = Color(0xFF7B1FA2).copy(alpha = 0.56f),
            fogBlueColor = Color(0xFF1565C0).copy(alpha = 0.50f),
            fogCyanColor = Color(0xFF00838F).copy(alpha = 0.48f),
            fogAmberColor = Color(0xFFFF6D00).copy(alpha = 0.40f)
        )
        AltronBrandBridge.applyFullBrandConfig(updated)
        AltronBrandBridge.setStatusBanner("GFX: ${quality.name} | FOG LOCKED")
        val nextOrbit = _fogOrbitState.value.copy(
            spinSpeed = quality.spinSpeed,
            fogScale = currentFogScale,
            fogAlpha = quality.fogAlpha,
            lockToParticles = true,
            sourceBrainId = "GFX"
        )
        _fogOrbitState.value = nextOrbit
        connectedNodes.values.forEach {
            it.onFogSynced(currentFogScale, "GFX")
            it.onFogOrbitUpdated(nextOrbit)
        }
        context?.applicationContext?.let { ctx ->
            if (persist) {
                runCatching {
                    ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putString(KEY_GFX_MODE, quality.name)
                        .apply()
                }
            }
            AltronBrandBridge.persistMemory(ctx)
        }
    }

    fun switchToBrain(brainId: String, context: Context? = null, statusBanner: String? = null) {
        val cleanId = brainId.trim().ifEmpty { "ALTRON_BRAIN_V2" }
        _activeBrainId.value = cleanId
        AltronBrandBridge.updateBrandConfig { it.copy(brandId = cleanId) }
        AltronBrandBridge.setStatusBanner(statusBanner ?: "$cleanId: ACTIVE")
        knownBrainFactories[cleanId]?.invoke(context?.applicationContext)
        connectedNodes.values.forEach {
            it.onBrainSwitched(cleanId)
            it.onFogOrbitUpdated(_fogOrbitState.value)
        }
        context?.applicationContext?.let { AltronBrandBridge.persistMemory(it) }
    }

    fun routeToBrain(
        targetBrainId: String,
        command: String,
        payload: String = "",
        sourceBrainId: String = _activeBrainId.value
    ): Boolean = connectedNodes[targetBrainId]?.let {
        it.onExternalCommand(command, payload, sourceBrainId)
        true
    } ?: false

    fun broadcastMessage(
        text: String,
        role: String = "SYS",
        sourceBrainId: String = "ALTRON_BRAIN_V2",
        context: Context? = null,
        speakWithVoiceSink: Boolean = false
    ) {
        if (text.isBlank()) return
        AltronBrandBridge.pushMessage(
            text,
            text.contains("```") || text.contains("fun ") || text.contains("class "),
            "txt",
            role,
            context?.applicationContext
        )
        connectedNodes.values.forEach {
            if (it.brainId != sourceBrainId) it.onSharedMessage(text, role, sourceBrainId)
        }
        if (speakWithVoiceSink && role == "AI") {
            voiceSink?.onAiTextReady(text, sourceBrainId, AltronBrandBridge.uiState.value.voicePack.languageTag)
        }
    }
    fun attachContext(context: Context) {
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            netConfig = netConfig.copy(
                endpointUrl = prefs.getString(KEY_ENDPOINT, netConfig.endpointUrl) ?: netConfig.endpointUrl,
                apiKey = prefs.getString(KEY_API_KEY, netConfig.apiKey) ?: netConfig.apiKey,
                model = prefs.getString(KEY_MODEL, netConfig.model) ?: netConfig.model
            )
            graphicsQuality = runCatching {
                AltronGraphicsQuality.valueOf(
                    prefs.getString(KEY_GFX_MODE, AltronGraphicsQuality.SMOOTH_60.name)
                        ?: AltronGraphicsQuality.SMOOTH_60.name
                )
            }.getOrDefault(AltronGraphicsQuality.SMOOTH_60)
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
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_ENDPOINT, netConfig.endpointUrl)
                    .putString(KEY_API_KEY, netConfig.apiKey)
                    .putString(KEY_MODEL, netConfig.model)
                    .apply()
            }
        }
    }

    fun activateBrain(
        context: Context? = null,
        fogDensityScale: Float? = null,
        statusBanner: String = "ALTRON_BRAIN_V2: ONLINE"
    ) {
        context?.let { attachContext(it) }
        _activeBrainId.value = "ALTRON_BRAIN_V2"
        val q = graphicsQuality
        currentFogScale = (fogDensityScale ?: q.defaultFogScale).coerceIn(0.35f, 1.5f)
        val updated = AltronBrandBridge.uiState.value.config.copy(
            brandId = "ALTRON_BRAIN_V2",
            coreParticleCount = q.coreCount,
            mainParticleCount = q.mainCount,
            fogParticleCount = q.fogCount,
            microFogCount = q.microCount,
            maxRenderBudgetPerFrame = q.budgetPerFrame,
            baseSpinSpeed = q.spinSpeed,
            fogVioletColor = Color(0xFF7B1FA2).copy(alpha = 0.56f),
            fogBlueColor = Color(0xFF1565C0).copy(alpha = 0.50f),
            fogCyanColor = Color(0xFF00838F).copy(alpha = 0.48f),
            fogAmberColor = Color(0xFFFF6D00).copy(alpha = 0.40f)
        )
        AltronBrandBridge.applyFullBrandConfig(updated)
        AltronBrandBridge.setStatusBanner(statusBanner)
        val lockedOrbit = _fogOrbitState.value.copy(
            spinSpeed = q.spinSpeed,
            fogScale = currentFogScale,
            fogAlpha = q.fogAlpha,
            lockToParticles = true,
            sourceBrainId = "ALTRON_BRAIN_V2"
        )
        _fogOrbitState.value = lockedOrbit
        connectedNodes.values.forEach {
            it.onBrainSwitched("ALTRON_BRAIN_V2")
            it.onFogSynced(currentFogScale, "ALTRON_BRAIN_V2")
            it.onFogOrbitUpdated(lockedOrbit)
        }
        context?.applicationContext?.let { AltronBrandBridge.persistMemory(it) }
    }

    fun setFogScaleSynced(scale: Float, sourceBrainId: String = "ALTRON_BRAIN_V2") {
        currentFogScale = scale.coerceIn(0.35f, 1.5f)
        val lockedOrbit = _fogOrbitState.value.copy(
            fogScale = currentFogScale,
            lockToParticles = true,
            sourceBrainId = sourceBrainId
        )
        _fogOrbitState.value = lockedOrbit
        AltronBrandBridge.setStatusBanner("$sourceBrainId FOG: ${"%.2f".format(currentFogScale)}x")
        connectedNodes.values.forEach {
            if (it.brainId != sourceBrainId) {
                it.onFogSynced(currentFogScale, sourceBrainId)
                it.onFogOrbitUpdated(lockedOrbit)
            }
        }
    }

    fun callNumber(
        rawNumberOrCommand: String,
        context: Context,
        directCall: Boolean = true,
        speakWithVoiceSink: Boolean = true
    ): String {
        val digits = extractPhoneNumber(rawNumberOrCommand)
        if (digits.length < 3) {
            val msg = "कॉल करने के लिए सही नंबर बताओ (जैसे: 9876543210 या +91...)।"
            broadcastMessage(msg, "AI", context = context, speakWithVoiceSink = speakWithVoiceSink)
            return msg
        }
        val launched = deviceActionBridge?.onPlaceCall(digits, directCall, context) == true || runCatching {
            val action = if (directCall) Intent.ACTION_CALL else Intent.ACTION_DIAL
            context.applicationContext.startActivity(
                Intent(action, Uri.parse("tel:$digits")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
        val status = if (launched) {
            "कॉल लगाया जा रहा है: $digits"
        } else {
            "कॉल शुरू नहीं हो पाया ($digits)। CALL_PHONE परमिशन या डायलर जाँचो।"
        }
        AltronBrandBridge.setStatusBanner("CALL: $digits")
        broadcastMessage(status, "AI", context = context, speakWithVoiceSink = speakWithVoiceSink)
        return status
    }

    fun toggleFeatureByCommand(
        command: String,
        context: Context,
        speakWithVoiceSink: Boolean = true
    ): String? {
        val lower = command.lowercase(Locale.ROOT)
        val isOff = listOf("बंद", "off", "disable", "stop").any { it in lower }
        val isOn = listOf("ऑन", "चालू", "on", "enable", "open", "start").any { it in lower }
        if (!isOff && !isOn) return null
        val enable = !isOff
        val feature = when {
            "wifi" in lower || "वाईफाई" in command || "वाई-फाई" in command -> "wifi"
            "bluetooth" in lower || "ब्लूटूथ" in command -> "bluetooth"
            "torch" in lower || "flashlight" in lower || "फ्लैश" in command || "टॉर्च" in command -> "torch"
            "camera" in lower || "कैमरा" in command -> "camera"
            "hotspot" in lower || "हॉटस्पॉट" in command -> "hotspot"
            "setting" in lower || "सेटिंग" in command -> "settings"
            else -> return null
        }
        val ok = deviceActionBridge?.onToggleFeature(feature, enable, context) == true ||
            (feature == "settings" && runCatching {
                context.applicationContext.startActivity(
                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }.getOrDefault(false))
        val reply = if (ok) {
            "$feature के लिए अगला कदम खोल दिया है।"
        } else {
            "$feature के लिए MainActivity का AltronDeviceActionBridge एक्टिव रखो।"
        }
        AltronBrandBridge.setStatusBanner("CMD: ${feature.uppercase()} ${if (enable) "ON" else "OFF"}")
        broadcastMessage(reply, "AI", context = context, speakWithVoiceSink = speakWithVoiceSink)
        return reply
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

        if (appContext != null && looksLikeCallCommand(cleanPrompt)) {
            val reply = callNumber(cleanPrompt, appContext, true, speakWithVoiceSink)
            recordTurn(cleanPrompt, reply)
            onResult?.invoke(reply)
            return
        }
        if (appContext != null) {
            toggleFeatureByCommand(cleanPrompt, appContext, speakWithVoiceSink)?.let {
                recordTurn(cleanPrompt, it)
                onResult?.invoke(it)
                return
            }
        }
        handleInstantPrompt(cleanPrompt)?.let { instantReply ->
            recordTurn(cleanPrompt, instantReply)
            broadcastMessage(instantReply, "AI", "ALTRON_BRAIN_V2", appContext, speakWithVoiceSink)
            onResult?.invoke(instantReply)
            return
        }

        AltronBrandBridge.setStatusBanner("BRAIN_V2: THINKING...")
        AltronBrandBridge.updateVoiceLevel(0.45f)
        scope.launch {
            val reply = withContext(Dispatchers.IO) { fetchInternetReply(cleanPrompt) }
            recordTurn(cleanPrompt, reply)
            AltronBrandBridge.updateVoiceLevel(0f)
            AltronBrandBridge.setStatusBanner("ALTRON_BRAIN_V2: READY")
            broadcastMessage(reply, "AI", "ALTRON_BRAIN_V2", appContext, speakWithVoiceSink)
            onResult?.invoke(reply)
        }
    }

    fun clearMemory() {
        synchronized(conversationHistory) { conversationHistory.clear() }
        voiceSink?.stopVoice()
        AltronBrandBridge.setStatusBanner("BRAIN_V2: MEMORY CLEARED")
    }

    private fun handleInstantPrompt(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            listOf("time", "समय", "कितने बजे", "टाइम").any { it in lower || it in text } -> {
                val now = SimpleDateFormat("hh:mm a", Locale.ENGLISH).format(Date())
                "अभी $now बजे हैं। बताओ, अगला काम क्या करना है?"
            }
            listOf("who are you", "कौन हो", "तुम कौन", "नाम क्या").any { it in lower || it in text } ->
                "मैं अल्ट्रॉन V2 हूँ — शांत, समझदार और हर बात को ध्यान से संभालने वाला।"
            else -> null
        }
    }

    private fun looksLikeCallCommand(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return ("call" in lower || "कॉल" in text || "फोन" in text || "dial" in lower) &&
            extractPhoneNumber(text).length >= 6
    }

    private fun extractPhoneNumber(text: String): String = buildString {
        text.trim().forEachIndexed { i, c ->
            if (c == '+' && i == 0 && isEmpty()) append(c)
            else if (c.isDigit()) append(c)
        }
    }

    private fun recordTurn(userMsg: String, aiMsg: String) = synchronized(conversationHistory) {
        conversationHistory.add("user" to userMsg.take(500))
        conversationHistory.add("assistant" to aiMsg.take(500))
        while (conversationHistory.size > MAX_HISTORY_ENTRIES) conversationHistory.removeAt(0)
    }

    private fun fetchInternetReply(userPrompt: String): String {
        val cfg = netConfig
        if (cfg.apiKey.isBlank()) {
            return buildPoliteFallback(
                userPrompt,
                "लाइव इंटरनेट जवाब के लिए configureNetwork में API key जोड़ो; फिर हर सवाल का सीधा जवाब मिलेगा।"
            )
        }
        var conn: HttpURLConnection? = null
        return runCatching {
            conn = (URL(cfg.endpointUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = cfg.timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
            }
            val voiceHint = AltronBrandBridge.uiState.value.voicePack.languageTag
            val linkedBrains = connectedBrainIds().joinToString(", ").ifBlank { "AltronBrandBridge" }
            val messagesArray = JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put(
                        "content",
                        "${cfg.systemPrompt}\nActive MainActivity voice hint: $voiceHint (do not force-lock text language).\nConnected brains: $linkedBrains."
                    )
                })
                synchronized(conversationHistory) { conversationHistory.toList() }.forEach { (r, c) ->
                    put(JSONObject().apply { put("role", r); put("content", c) })
                }
                put(JSONObject().apply { put("role", "user"); put("content", userPrompt) })
            }
            val payload = JSONObject().apply {
                put("model", cfg.model)
                put("messages", messagesArray)
                put("temperature", 0.65)
            }.toString()
            OutputStreamWriter(conn!!.outputStream, Charsets.UTF_8).use {
                it.write(payload)
                it.flush()
            }
            val code = conn!!.responseCode
            val body = (if (code in 200..299) conn!!.inputStream else conn!!.errorStream)
                ?.let { s -> BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { it.readText() } }
                .orEmpty()
            if (code !in 200..299) {
                return@runCatching buildPoliteFallback(userPrompt, "सर्वर कोड $code आया; सिग्नल चेक करके फिर पूछो।")
            }
            extractAssistantText(body).ifBlank {
                buildPoliteFallback(userPrompt, "सर्वर से खाली जवाब आया; सवाल थोड़ा साफ़ रखो।")
            }
        }.getOrElse {
            buildPoliteFallback(userPrompt, "नेटवर्क में देरी हुई; कनेक्शन स्थिर होते ही फिर बोलो।")
        }.also {
            runCatching { conn?.disconnect() }
        }
    }

    private fun extractAssistantText(rawJson: String): String = runCatching {
        val root = JSONObject(rawJson)
        root.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            ?.trim()
            .orEmpty()
    }.getOrDefault("")

    private fun buildPoliteFallback(userPrompt: String, reason: String): String {
        val clean = userPrompt.trim().take(120)
        return if (clean.isEmpty()) reason else "$reason (\"$clean\")"
    }
}
