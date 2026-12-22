package com.example.model

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

data class AltronHelpRequest(val message: String, val topic: String = "general")
data class AltronHelpResponse(val brandName: String, val message: String)

sealed interface AltronHubRoute {
    data class Code(val request: String) : AltronHubRoute
    data class FailureFix(val logText: String) : AltronHubRoute
    data class Console(val command: String) : AltronHubRoute
    data class Guide(val message: String) : AltronHubRoute
}

data class AltronHubResult(val ok: Boolean, val sourceModule: String, val summary: String, val payload: String)

interface AltronBrainHub { suspend fun dispatch(route: AltronHubRoute): AltronHubResult }
interface AltronBrandLink { suspend fun askForHelp(request: AltronHelpRequest): AltronHelpResponse }

data class AltronSmoothResult(
    val ok: Boolean, val source: String, val message: String,
    val speakText: String, val fromCacheOrFallback: Boolean = false
)

interface AltronSmoothLink {
    fun askSmoothAsync(userText: String, topic: String = "general", speak: Boolean = false, onResult: (AltronSmoothResult) -> Unit)
}

data class AltronResponse(val action: String, val replyText: String)

data class AltronVoicePack(
    val packId: String, val displayName: String = packId, val languageTag: String = "hi-IN",
    val pitch: Float = 0.95f, val speechRate: Float = 0.90f, val engineTag: String = "ai_voice"
)

sealed interface AltronVoiceBusEvent {
    data class BrainEmit(val action: String, val text: String) : AltronVoiceBusEvent
    data class VoiceAmplitude(val amplitude: Float, val speaking: Boolean) : AltronVoiceBusEvent
    data class VoicePackBound(val packId: String, val languageTag: String) : AltronVoiceBusEvent
}

interface AltronVoiceBusListener { fun onVoiceBusEvent(event: AltronVoiceBusEvent) }

fun interface AltronAiVoiceEngine {
    suspend fun speakRealVoice(text: String, actionKey: String, languageTag: String): Boolean
}

object AltronVoicePackRegistry {
    @Volatile private var activePack: AltronVoicePack = AltronVoicePack(packId = "default")
    @Volatile private var activeEngine: AltronAiVoiceEngine? = null
    fun currentPack(): AltronVoicePack = activePack
    fun currentEngine(): AltronAiVoiceEngine? = activeEngine
    fun bind(pack: AltronVoicePack, engine: AltronAiVoiceEngine?) { activePack = pack; activeEngine = engine }
}

data class AltronSideOutput(val isCodeRequest: Boolean, val spokenSummary: String, val sideCode: String = "")

object AltronTaskRouter {
    private val codeKeys = listOf("code", "kotlin", "gradle", "bug", "error", "fix", "xml", "कोड", "बग", "एरर", "फिक्स")
    fun isCodingPrompt(text: String): Boolean = codeKeys.any { text.lowercase(Locale.getDefault()).contains(it) }
    fun splitForVoiceAndSide(fullReply: String, isCode: Boolean): AltronSideOutput {
        if (!isCode) return AltronSideOutput(false, fullReply, "")
        val rx = Regex("```[a-zA-Z0-9_-]*\\n([\\s\\S]*?)```")
        val codes = rx.findAll(fullReply).map { it.groupValues[1].trim() }.joinToString("\n\n")
        val summary = fullReply.replace(rx, "").trim().ifBlank { "कोड तैयार है, बाजू में देखें।" }
        return AltronSideOutput(true, summary, codes.ifBlank { fullReply })
    }
}
class AltronBrain(
    context: Context,
    private val apiKey: String = "",
    private val onStatusUpdate: (String) -> Unit = {},
    private val onReplyReady: (AltronResponse) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val historyLock = Any()
    private val history = ArrayDeque<Pair<String, String>>()

    private val _statusFlow = MutableStateFlow("अल्ट्रॉन तैयार है।")
    val statusFlow: StateFlow<String> = _statusFlow.asStateFlow()
    private val _replyFlow = MutableStateFlow(AltronResponse("ready", ""))
    val replyFlow: StateFlow<AltronResponse> = _replyFlow.asStateFlow()
    private val _busyFlow = MutableStateFlow(false)
    val busyFlow: StateFlow<Boolean> = _busyFlow.asStateFlow()
    private val _amplitudeFlow = MutableStateFlow(0f)
    val amplitudeFlow: StateFlow<Float> = _amplitudeFlow.asStateFlow()
    private val _sideOutputFlow = MutableStateFlow(AltronSideOutput(false, ""))
    val sideOutputFlow: StateFlow<AltronSideOutput> = _sideOutputFlow.asStateFlow()

    @Volatile private var attachedHub: AltronBrainHub? = null
    @Volatile private var attachedBrandLink: AltronBrandLink? = null
    @Volatile private var attachedSmoothLink: AltronSmoothLink? = null
    @Volatile private var attachedAiVoiceEngine: AltronAiVoiceEngine? = null
    @Volatile private var voiceBusListener: AltronVoiceBusListener? = null
    @Volatile private var aiVoiceLanguageTag: String = "hi-IN"
    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var isTtsReady = false
    @Volatile private var recognizer: SpeechRecognizer? = null
    @Volatile private var isResting = false

    private var activeJob: Job? = null
    private var activeVoiceJob: Job? = null
    private var lastDispatchSignature: String = ""
    private var lastDispatchAtMs: Long = 0L

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.forLanguageTag(aiVoiceLanguageTag))
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) tts?.language = Locale.getDefault()
                tts?.setSpeechRate(0.90f); tts?.setPitch(0.95f); isTtsReady = true
            }
        }
    }

    fun attachHub(hub: AltronBrainHub) { attachedHub = hub; emitStatus("AltronBrainHub जुड़ा।") }
    fun attachBrandLink(link: AltronBrandLink) { attachedBrandLink = link; emitStatus("AltronBrandLink जुड़ा।") }
    fun attachSmoothLink(smooth: AltronSmoothLink) { attachedSmoothLink = smooth; emitStatus("AltronSmoothLink जुड़ा।") }
    fun attachVoiceBusListener(listener: AltronVoiceBusListener?) { voiceBusListener = listener }

    fun bindVoicePack(pack: AltronVoicePack, engine: AltronAiVoiceEngine? = attachedAiVoiceEngine) {
        val lang = pack.languageTag.ifBlank { "hi-IN" }
        val cleanPack = pack.copy(languageTag = lang)
        AltronVoicePackRegistry.bind(cleanPack, engine)
        attachedAiVoiceEngine = engine; aiVoiceLanguageTag = lang
        if (isTtsReady) runCatching {
            val res = tts?.setLanguage(Locale.forLanguageTag(lang))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) tts?.language = Locale.getDefault()
            tts?.setPitch(cleanPack.pitch.coerceIn(0.5f, 2.0f))
            tts?.setSpeechRate(cleanPack.speechRate.coerceIn(0.5f, 2.0f))
        }
        voiceBusListener?.onVoiceBusEvent(AltronVoiceBusEvent.VoicePackBound(cleanPack.packId, lang))
        emitStatus("Voice Pack: ${cleanPack.displayName} ($lang)")
    }

    fun attachAiVoiceEngine(engine: AltronAiVoiceEngine?, languageTag: String = "hi-IN", packId: String = "default") {
        bindVoicePack(AltronVoicePack(packId = packId, languageTag = languageTag), engine)
    }

    fun syncVoiceAmplitude(amplitude: Float, speaking: Boolean = amplitude > 0.02f) {
        val c = amplitude.coerceIn(0f, 1f)
        _amplitudeFlow.value = c
        voiceBusListener?.onVoiceBusEvent(AltronVoiceBusEvent.VoiceAmplitude(c, speaking))
    }

    fun emitFromBrain(action: String, text: String) {
        val r = AltronResponse(action, text)
        _replyFlow.value = r; onReplyReady(r)
        voiceBusListener?.onVoiceBusEvent(AltronVoiceBusEvent.BrainEmit(action, text))
    }

    fun snapshotSummary(): String = "AltronBrain:${if (isResting) "resting" else "active"} | history=${synchronized(historyLock) { history.size }}"
    fun recordExternalTurn(userText: String, assistantReply: String) {
        if (userText.isNotBlank()) pushHistory("user", userText.trim())
        if (assistantReply.isNotBlank()) pushHistory("model", assistantReply.trim())
    }
    fun setResting(rest: Boolean) {
        isResting = rest
        if (rest) { activeJob?.cancel(); _busyFlow.value = false; syncVoiceAmplitude(0f, false); runCatching { recognizer?.stopListening() }; emitStatus("अल्ट्रॉन रेस्ट मोड में है।") }
        else emitStatus("अल्ट्रॉन तैयार है।")
    }
    fun isRestingMode(): Boolean = isResting
    fun stopSpeaking() { activeVoiceJob?.cancel(); syncVoiceAmplitude(0f, false); runCatching { recognizer?.stopListening(); tts?.stop() }; emitStatus("आवाज़ रोकी गई।") }
    fun reply(command: String): String {
        val clean = command.trim(); if (clean.isEmpty()) return "कुछ सुनाई नहीं दिया।"
        val lower = clean.lowercase(Locale.getDefault())
        if (isSleepCommand(lower)) { setResting(true); return "ठीक है, मैं अभी रेस्ट ले रहा हूँ।" }
        if (isWakeCommand(lower)) { setResting(false); return "हाँ, मैं कमांड सुन रहा हूँ।" }
        if (isResting) return "मैं अभी रेस्ट मोड में हूँ। पहले कमांड सुनो बोलें।"
        return localCommand(lower)?.replyText ?: "AI जवाब के लिए processInput() या askLinked() कॉल करें।"
    }

    suspend fun replyAsync(command: String): AltronResponse {
        val clean = command.trim(); if (clean.isEmpty()) return AltronResponse("reply", "कुछ सुनाई नहीं दिया।")
        val lower = clean.lowercase(Locale.getDefault())
        if (isSleepCommand(lower)) { setResting(true); return AltronResponse("rest", "ठीक है, मैं अभी रेस्ट ले रहा हूँ।") }
        if (isWakeCommand(lower)) { setResting(false); return AltronResponse("wake", "हाँ, मैं कमांड सुन रहा हूँ।") }
        if (isResting) return AltronResponse("rest", "मैं अभी रेस्ट मोड में हूँ।")
        return withContext(Dispatchers.IO) { think(clean) }
    }

    fun startListening(languageTag: String = aiVoiceLanguageTag) {
        if (isResting) { deliver(AltronResponse("rest", "मैं अभी रेस्ट मोड में हूँ।"), true, "rest"); return }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) { deliver(AltronResponse("error", "स्पीच रिकॉग्निशन उपलब्ध नहीं है।"), true, "error"); return }
        stopSpeaking(); runCatching { recognizer?.destroy() }
        recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = emitStatus("Altron सुन रहा है...")
                override fun onBeginningOfSpeech() = emitStatus("बोलते रहिए...")
                override fun onRmsChanged(rmsdB: Float) { val n = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f); syncVoiceAmplitude(n, n > 0.05f) }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { syncVoiceAmplitude(0f, false); emitStatus("सोच रहा हूँ...") }
                override fun onError(error: Int) { _busyFlow.value = false; syncVoiceAmplitude(0f, false); deliver(AltronResponse("error", "आवाज़ साफ़ नहीं आई।"), false, "error") }
                override fun onResults(results: Bundle?) {
                    syncVoiceAmplitude(0f, false)
                    processInput(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        }
        runCatching { recognizer?.startListening(intent) }
    }

    fun processInput(userText: String) {
        val clean = userText.trim(); if (clean.isEmpty()) { deliver(AltronResponse("reply", "कुछ सुनाई नहीं दिया।"), true, "error"); return }
        val lower = clean.lowercase(Locale.getDefault())
        if (isSleepCommand(lower)) { setResting(true); deliver(AltronResponse("rest", "ठीक है, रेस्ट ले रहा हूँ।"), true, "rest"); return }
        if (isWakeCommand(lower)) { setResting(false); deliver(AltronResponse("wake", "हाँ, सुन रहा हूँ।"), true, "wake"); return }
        if (isResting) { emitStatus("रेस्ट मोड सक्रिय।"); return }
        activeJob?.cancel(); _busyFlow.value = true; emitStatus("सोच रहा हूँ...")
        activeJob = scope.launch {
            val response = withContext(Dispatchers.IO) { think(clean) }
            _busyFlow.value = false; deliver(response, speak = true, actionKey = response.action)
        }
    }

    fun askLinked(userText: String, topic: String = "general", speak: Boolean = true, onDone: (String) -> Unit = {}) {
        val clean = userText.trim(); if (clean.isEmpty()) { onDone("कुछ सुना नहीं गया।"); return }
        if (isResting && !isWakeCommand(clean.lowercase(Locale.getDefault()))) { onDone("रेस्ट मोड सक्रिय है।"); return }
        val now = SystemClock.elapsedRealtime(); val sig = "$topic|$clean"
        if (sig == lastDispatchSignature && (now - lastDispatchAtMs) < 350L) return
        lastDispatchSignature = sig; lastDispatchAtMs = now
        activeJob?.cancel(); _busyFlow.value = true

        attachedSmoothLink?.let { smooth ->
            smooth.askSmoothAsync(clean, topic, false) { res ->
                recordExternalTurn(clean, res.speakText); _busyFlow.value = false
                deliver(AltronResponse("smooth_${res.source}", res.message), speak); onDone(res.message)
            }; return
        }
        attachedBrandLink?.let { link ->
            activeJob = scope.launch {
                val res = withContext(Dispatchers.IO) { runCatching { link.askForHelp(AltronHelpRequest(clean, topic)) }.getOrNull() }
                val text = res?.message?.takeIf { it.isNotBlank() } ?: replyAsync(clean).replyText
                recordExternalTurn(clean, text); _busyFlow.value = false
                deliver(AltronResponse("link_${res?.brandName ?: "core"}", text), speak); onDone(text)
            }; return
        }
        attachedHub?.let { hub ->
            activeJob = scope.launch {
                val route = when (topic.lowercase(Locale.getDefault())) {
                    "code" -> AltronHubRoute.Code(clean); "fix", "repair" -> AltronHubRoute.FailureFix(clean)
                    "diag", "console" -> AltronHubRoute.Console(clean); else -> AltronHubRoute.Guide(clean)
                }
                val hubRes = withContext(Dispatchers.IO) { runCatching { hub.dispatch(route) }.getOrElse { AltronHubResult(false, "hub", "हब त्रुटि", "") } }
                val text = hubRes.payload.ifBlank { hubRes.summary }
                recordExternalTurn(clean, hubRes.summary.ifBlank { text.take(180) }); _busyFlow.value = false
                deliver(AltronResponse("hub_${hubRes.sourceModule}", text), speak); onDone(text)
            }; return
        }
        processInput(clean); onDone("core_processing")
    }

    fun speak(text: String, actionKey: String = "reply") {
        val clean = normalizeForSpeech(text); if (clean.isBlank()) return
        val engine = attachedAiVoiceEngine ?: AltronVoicePackRegistry.currentEngine()
        if (engine != null) {
            activeVoiceJob?.cancel()
            activeVoiceJob = scope.launch {
                syncVoiceAmplitude(0.55f, true)
                val ok = withContext(Dispatchers.IO) { runCatching { engine.speakRealVoice(clean, actionKey, aiVoiceLanguageTag) }.getOrDefault(false) }
                syncVoiceAmplitude(0f, false)
                if (!ok) speakLocalTts(clean)
            }; return
        }
        speakLocalTts(clean)
    }

    fun destroy() {
        activeJob?.cancel(); activeVoiceJob?.cancel(); _busyFlow.value = false; syncVoiceAmplitude(0f, false)
        attachedHub = null; attachedBrandLink = null; attachedSmoothLink = null; attachedAiVoiceEngine = null; voiceBusListener = null
        runCatching { recognizer?.destroy(); tts?.stop(); tts?.shutdown() }; recognizer = null; tts = null; scope.cancel()
    }

    private fun speakLocalTts(cleanText: String) {
        if (isTtsReady && cleanText.isNotBlank()) runCatching { syncVoiceAmplitude(0.45f, true); tts?.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "altron_tts") }
    }
    private fun normalizeForSpeech(raw: String): String = raw.replace(Regex("```[\\s\\S]*?```"), " कोड तैयार है, स्क्रीन पर देखें। ").replace(Regex("[*_`#>]"), " ").replace(Regex("\\s+"), " ").trim().take(420)
    private fun emitStatus(msg: String) { _statusFlow.value = msg; scope.launch { onStatusUpdate(msg) } }
    private fun isSleepCommand(lower: String): Boolean = lower.contains("रेस्ट लो") || lower.contains("rest")
    private fun isWakeCommand(lower: String): Boolean = lower.contains("कमांड सुनो") || lower.contains("wake") || lower.contains("start")
    private fun localCommand(lower: String): AltronResponse? = when {
        lower.contains("time") || lower.contains("टाइम") -> AltronResponse("time", "अभी ${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())} बज रहे हैं।")
        lower.contains("camera") || lower.contains("कैमरा") -> AltronResponse("open_camera", "कैमरा खोल रहा हूँ।")
        lower.contains("call") || lower.contains("फोन") -> AltronResponse("open_dialer", "डायलर खोल रहा हूँ।")
        lower.contains("status") || lower.contains("स्टेटस") -> AltronResponse("status", snapshotSummary())
        else -> null
    }
    private fun deliver(response: AltronResponse, speak: Boolean, actionKey: String = response.action) {
        val side = AltronTaskRouter.splitForVoiceAndSide(response.replyText, AltronTaskRouter.isCodingPrompt(response.replyText))
        _sideOutputFlow.value = side; _replyFlow.value = response; onReplyReady(response)
        voiceBusListener?.onVoiceBusEvent(AltronVoiceBusEvent.BrainEmit(actionKey, side.spokenSummary))
        if (speak) speak(side.spokenSummary, actionKey)
        executeLocalAction(response.action)
    }
    private fun executeLocalAction(action: String) {
        val intent = when (action) { "open_camera" -> Intent(MediaStore.ACTION_IMAGE_CAPTURE); "open_dialer" -> Intent(Intent.ACTION_DIAL); else -> null } ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); runCatching { appContext.startActivity(intent) }
    }
    private fun think(userText: String): AltronResponse {
        localCommand(userText.lowercase(Locale.getDefault()))?.let { return it }
        if (apiKey.isNotBlank()) callGemini(userText)?.takeIf { it.isNotBlank() }?.let {
            pushHistory("user", userText); pushHistory("model", it); return AltronResponse("reply", it)
        }
        return AltronResponse("reply", "मैंने सुना: $userText")
    }
    private fun pushHistory(role: String, text: String) = synchronized(historyLock) { if (history.size >= 8) history.removeFirst(); history.addLast(role to text) }
    private fun callGemini(userText: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            val contents = JSONArray()
            synchronized(historyLock) { history.toList() }.forEach { (r, t) -> contents.put(JSONObject().put("role", r).put("parts", JSONArray().put(JSONObject().put("text", t)))) }
            contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", userText))))
            val payload = JSONObject().put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "You are Altron. Reply briefly for voice and put code in fenced blocks.")))).put("contents", contents)
            conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 12000; readTimeout = 20000; doOutput = true; setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()); it.flush() }
            if (conn.responseCode !in 200..299) return null
            val raw = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text")?.trim()
        } catch (_: Exception) { null } finally { conn?.disconnect() }
    }
}
