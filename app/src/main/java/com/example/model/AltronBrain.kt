package com.example.model

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

data class AltronResponse(
    val action: String,
    val replyText: String
)

class AltronBrain(
    context: Context,
    private val apiKey: String = "",
    private val onStatusUpdate: (String) -> Unit = {},
    private val onReplyReady: (AltronResponse) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val historyLock = Any()
    private val history = ArrayDeque<Pair<String, String>>()

    @Volatile
    private var attachedHub: AltronBrainHub? = null

    @Volatile
    private var attachedBrandLink: AltronBrandLink? = null

    @Volatile
    private var attachedSmoothLink: AltronSmoothLink? = null

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var isTtsReady = false

    @Volatile
    private var recognizer: SpeechRecognizer? = null

    @Volatile
    private var isResting = false

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.forLanguageTag("hi-IN"))
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.language = Locale.getDefault()
                }
                isTtsReady = true
            }
        }
    }

    fun attachHub(hub: AltronBrainHub) {
        attachedHub = hub
        emitStatus("AltronBrainHub जुड़ा।")
    }

    fun attachBrandLink(link: AltronBrandLink) {
        attachedBrandLink = link
        emitStatus("AltronBrandLink जुड़ा।")
    }

    fun attachSmoothLink(smooth: AltronSmoothLink) {
        attachedSmoothLink = smooth
        emitStatus("AltronSmoothLink जुड़ा।")
    }

    fun snapshotSummary(): String {
        val state = if (isResting) "resting" else "active"
        val links = buildList {
            if (attachedHub != null) add("hub")
            if (attachedBrandLink != null) add("brandLink")
            if (attachedSmoothLink != null) add("smoothLink")
        }.ifEmpty { listOf("core") }.joinToString("+")
        val count = synchronized(historyLock) { history.size }
        return "AltronBrain:$state | links=$links | history=$count"
    }

    fun recordExternalTurn(userText: String, assistantReply: String) {
        if (userText.isNotBlank()) pushHistory("user", userText.trim())
        if (assistantReply.isNotBlank()) pushHistory("model", assistantReply.trim())
    }

    fun setResting(rest: Boolean) {
        isResting = rest
        if (rest) {
            recognizer?.stopListening()
            emitStatus("अल्ट्रॉन रेस्ट मोड में है।")
        } else {
            emitStatus("अल्ट्रॉन तैयार है।")
        }
    }

    fun isRestingMode(): Boolean = isResting

    /**
     * सुरक्षित सिंक कॉल: Main Thread पर नेटवर्क नहीं चलाता।
     */
    fun reply(command: String): String {
        val clean = command.trim()
        if (clean.isEmpty()) return "कुछ सुनाई नहीं दिया।"
        val lower = clean.lowercase(Locale.getDefault())

        if (isSleepCommand(lower)) {
            setResting(true)
            return "ठीक है, मैं अभी रेस्ट ले रहा हूँ।"
        }
        if (isWakeCommand(lower)) {
            setResting(false)
            return "हाँ, मैं कमांड सुन रहा हूँ।"
        }
        if (isResting) {
            return "मैं अभी रेस्ट मोड में हूँ। पहले कमांड सुनो बोलें।"
        }

        return localCommand(lower)?.replyText
            ?: "AI जवाब के लिए processInput() या askLinked() कॉल करें।"
    }

    suspend fun replyAsync(command: String): AltronResponse {
        val clean = command.trim()
        if (clean.isEmpty()) return AltronResponse("reply", "कुछ सुनाई नहीं दिया।")
        val lower = clean.lowercase(Locale.getDefault())

        if (isSleepCommand(lower)) {
            setResting(true)
            return AltronResponse("rest", "ठीक है, मैं अभी रेस्ट ले रहा हूँ।")
        }
        if (isWakeCommand(lower)) {
            setResting(false)
            return AltronResponse("wake", "हाँ, मैं कमांड सुन रहा हूँ।")
        }
        if (isResting) {
            return AltronResponse("rest", "मैं अभी रेस्ट मोड में हूँ।")
        }

        return withContext(Dispatchers.IO) { think(clean) }
    }

    fun startListening(languageTag: String = "hi-IN") {
        if (isResting) {
            deliver(AltronResponse("rest", "मैं अभी रेस्ट मोड में हूँ। पहले कमांड सुनो बोलें।"), speak = true)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            deliver(AltronResponse("error", "इस डिवाइस पर स्पीच रिकॉग्निशन उपलब्ध नहीं है।"), speak = true)
            return
        }

        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = emitStatus("Altron सुन रहा है...")
                override fun onBeginningOfSpeech() = emitStatus("बोलते रहिए...")
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() = emitStatus("सोच रहा हूँ...")
                override fun onError(error: Int) {
                    deliver(AltronResponse("error", "आवाज़ साफ़ नहीं आई, फिर से बोलें।"), speak = false)
                }

                override fun onResults(results: Bundle?) {
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    processInput(spoken)
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        }
        recognizer?.startListening(intent)
    }

    fun processInput(userText: String) {
        val clean = userText.trim()
        if (clean.isEmpty()) {
            deliver(AltronResponse("reply", "कुछ सुनाई नहीं दिया।"), speak = true)
            return
        }
        val lower = clean.lowercase(Locale.getDefault())

        if (isSleepCommand(lower)) {
            setResting(true)
            deliver(AltronResponse("rest", "ठीक है, मैं अभी रेस्ट ले रहा हूँ।"), speak = true)
            return
        }
        if (isWakeCommand(lower)) {
            setResting(false)
            deliver(AltronResponse("wake", "हाँ, मैं कमांड सुन रहा हूँ।"), speak = true)
            return
        }
        if (isResting) {
            emitStatus("रेस्ट मोड सक्रिय — इग्नोर किया गया।")
            return
        }

        emitStatus("सोच रहा हूँ...")
        scope.launch {
            val response = withContext(Dispatchers.IO) { think(clean) }
            deliver(response, speak = true)
        }
    }

    /**
     * जुड़े हुए SmoothLink / BrandLink / Hub के ज़रिए लैग-फ़्री कॉल।
     */
    fun askLinked(
        userText: String,
        topic: String = "general",
        speak: Boolean = true,
        onDone: (String) -> Unit = {}
    ) {
        val clean = userText.trim()
        if (clean.isEmpty()) {
            onDone("कुछ लिखा या सुना नहीं गया।")
            return
        }
        if (isResting && !isWakeCommand(clean.lowercase(Locale.getDefault()))) {
            emitStatus("रेस्ट मोड सक्रिय है।")
            onDone("मैं अभी रेस्ट मोड में हूँ।")
            return
        }

        val smooth = attachedSmoothLink
        if (smooth != null) {
            emitStatus("स्मूथ लिंक चल रहा है...")
            smooth.askSmoothAsync(userText = clean, topic = topic, speak = speak) { res ->
                recordExternalTurn(clean, res.speakText)
                deliver(AltronResponse("smooth_${res.source}", res.message), speak = false)
                emitStatus("अल्ट्रॉन तैयार है।")
                onDone(res.message)
            }
            return
        }

        val link = attachedBrandLink
        if (link != null) {
            emitStatus("ब्रांड लिंक चल रहा है...")
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching { link.askForHelp(AltronHelpRequest(clean, topic)) }.getOrNull()
                }
                val text = res?.message?.takeIf { it.isNotBlank() } ?: replyAsync(clean).replyText
                recordExternalTurn(clean, text)
                deliver(AltronResponse("link_${res?.brandName ?: "core"}", text), speak = speak)
                emitStatus("अल्ट्रॉन तैयार है।")
                onDone(text)
            }
            return
        }

        processInput(clean)
        onDone("core_processing")
    }

    fun speak(text: String) {
        if (isTtsReady && text.isNotBlank()) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "altron_tts")
        }
    }

    fun destroy() {
        attachedHub = null
        attachedBrandLink = null
        attachedSmoothLink = null
        recognizer?.destroy()
        recognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        scope.cancel()
    }

    private fun emitStatus(msg: String) {
        scope.launch { onStatusUpdate(msg) }
    }

    private fun isSleepCommand(lower: String): Boolean =
        lower.contains("रेस्ट लो") || lower.contains("rest")

    private fun isWakeCommand(lower: String): Boolean =
        lower.contains("कमांड सुनो") || lower.contains("wake") || lower.contains("start")

    private fun localCommand(lower: String): AltronResponse? = when {
        lower.contains("time") || lower.contains("टाइम") || lower.contains("समय") -> {
            val now = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
            AltronResponse("time", "अभी $now बज रहे हैं।")
        }
        lower.contains("camera") || lower.contains("कैमरा") ->
            AltronResponse("open_camera", "कैमरा खोल रहा हूँ।")
        lower.contains("call") || lower.contains("फ़ोन") || lower.contains("फोन") || lower.contains("डायल") ->
            AltronResponse("open_dialer", "डायलर खोल रहा हूँ।")
        lower.contains("status") || lower.contains("स्टेटस") ->
            AltronResponse("status", snapshotSummary())
        else -> null
    }

    private fun deliver(response: AltronResponse, speak: Boolean) {
        onReplyReady(response)
        if (speak) speak(response.replyText)
        executeLocalAction(response.action)
    }

    private fun executeLocalAction(action: String) {
        val intent = when (action) {
            "open_camera" -> Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            "open_dialer" -> Intent(Intent.ACTION_DIAL)
            else -> null
        } ?: return

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
    }

    private fun think(userText: String): AltronResponse {
        val lower = userText.lowercase(Locale.getDefault())
        localCommand(lower)?.let { return it }

        if (apiKey.isNotBlank()) {
            val aiReply = callGemini(userText)
            if (!aiReply.isNullOrBlank()) {
                pushHistory("user", userText)
                pushHistory("model", aiReply)
                return AltronResponse("reply", aiReply)
            }
        }

        val fallback = when {
            lower.contains("hello") || lower.contains("hi") || lower.contains("namaste") || lower.contains("नमस्ते") ->
                "नमस्ते! Altron तैयार है।"
            lower.contains("who are you") || lower.contains("कौन हो") ->
                "मैं Altron हूँ।"
            else ->
                "मैंने सुना: $userText"
        }
        return AltronResponse("reply", fallback)
    }

    private fun pushHistory(role: String, text: String) {
        synchronized(historyLock) {
            if (history.size >= 8) history.removeFirst()
            history.addLast(role to text)
        }
    }

    private fun callGemini(userText: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            val contents = JSONArray()
            val snapshot = synchronized(historyLock) { history.toList() }
            for ((role, text) in snapshot) {
                contents.put(
                    JSONObject()
                        .put("role", role)
                        .put("parts", JSONArray().put(JSONObject().put("text", text)))
                )
            }
            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", userText)))
            )

            val payload = JSONObject()
                .put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "text",
                                "You are Altron, a concise voice assistant. Reply in 1-2 short sentences suitable for TTS."
                            )
                        )
                    )
                )
                .put("contents", contents)

            val url = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
            )
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            if (connection.responseCode !in 200..299) return null

            val raw = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8))
                .use { it.readText() }

            val json = JSONObject(raw)
            val candidates = json.optJSONArray("candidates") ?: return null
            val parts = candidates.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return null
            parts.optJSONObject(0)?.optString("text")?.trim()
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
