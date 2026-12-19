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
    private val context: Context,
    private val apiKey: String = "",
    private val onStatusUpdate: (String) -> Unit = {},
    private val onReplyReady: (AltronResponse) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val history = ArrayDeque<Pair<String, String>>()
    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var recognizer: SpeechRecognizer? = null

    @Volatile
    private var isResting = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.forLanguageTag("hi-IN"))
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.language = Locale.getDefault()
                }
                isTtsReady = true
            }
        }
    }

    fun setResting(rest: Boolean) {
        isResting = rest
        if (rest) {
            recognizer?.stopListening()
            onStatusUpdate("अल्ट्रॉन रेस्ट मोड में है।")
        } else {
            onStatusUpdate("अल्ट्रॉन तैयार है।")
        }
    }

    fun isRestingMode(): Boolean = isResting

    fun reply(command: String): String {
        val clean = command.trim()
        if (clean.isEmpty()) return "कुछ सुनाई नहीं दिया।"
        val lower = clean.lowercase(Locale.getDefault())

        if (lower.contains("रेस्ट लो") || lower.contains("rest")) {
            setResting(true)
            return "ठीक है, मैं अभी रेस्ट ले रहा हूँ।"
        }
        if (lower.contains("कमांड सुनो") || lower.contains("wake") || lower.contains("start")) {
            setResting(false)
            return "हाँ, मैं कमांड सुन रहा हूँ।"
        }

        return think(clean).replyText
    }

    fun startListening(languageTag: String = "hi-IN") {
        if (isResting) {
            deliver(
                AltronResponse("rest", "मैं अभी रेस्ट मोड में हूँ। पहले कमांड सुनो बोलें।"),
                speak = true
            )
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            deliver(
                AltronResponse("error", "इस डिवाइस पर स्पीच रिकॉग्निशन उपलब्ध नहीं है।"),
                speak = true
            )
            return
        }

        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = onStatusUpdate("Altron सुन रहा है...")
                override fun onBeginningOfSpeech() = onStatusUpdate("बोलते रहिए...")
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() = onStatusUpdate("सोच रहा हूँ...")
                override fun onError(error: Int) {
                    deliver(
                        AltronResponse("error", "आवाज़ साफ़ नहीं आई, फिर से बोलें।"),
                        speak = false
                    )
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
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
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
        if (lower.contains("रेस्ट लो")) {
            setResting(true)
            deliver(AltronResponse("rest", "ठीक है, मैं अभी रेस्ट ले रहा हूँ।"), speak = true)
            return
        }
        if (lower.contains("कमांड सुनो")) {
            setResting(false)
            deliver(AltronResponse("wake", "हाँ, मैं कमांड सुन रहा हूँ।"), speak = true)
            return
        }
        if (isResting) {
            onStatusUpdate("रेस्ट मोड सक्रिय — इग्नोर किया गया।")
            return
        }

        onStatusUpdate("सोच रहा हूँ...")
        scope.launch {
            val response = withContext(Dispatchers.IO) { think(clean) }
            deliver(response, speak = true)
        }
    }

    fun speak(text: String) {
        if (isTtsReady && text.isNotBlank()) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "altron_tts")
        }
    }

    fun destroy() {
        recognizer?.destroy()
        recognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private fun deliver(response: AltronResponse, speak: Boolean) {
        onReplyReady(response)
        if (speak) {
            speak(response.replyText)
        }
        executeLocalAction(response.action)
    }

    private fun executeLocalAction(action: String) {
        val intent = when (action) {
            "open_camera" -> Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            "open_dialer" -> Intent(Intent.ACTION_DIAL)
            else -> null
        } ?: return

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    private fun think(userText: String): AltronResponse {
        val lower = userText.lowercase(Locale.getDefault())

        when {
            lower.contains("time") || lower.contains("टाइम") || lower.contains("समय") -> {
                val now = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
                return AltronResponse("time", "अभी $now बज रहे हैं।")
            }

            lower.contains("camera") || lower.contains("कैमरा") -> {
                return AltronResponse("open_camera", "कैमरा खोल रहा हूँ।")
            }

            lower.contains("call") || lower.contains("फ़ोन") || lower.contains("फोन") || lower.contains("डायल") -> {
                return AltronResponse("open_dialer", "डायलर खोल रहा हूँ।")
            }

            lower.contains("status") || lower.contains("स्टेटस") -> {
                return AltronResponse("status", "अल्ट्रॉन ब्रेन सक्रिय है।")
            }
        }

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
        if (history.size >= 8) history.removeFirst()
        history.addLast(role to text)
    }

    private fun callGemini(userText: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            val contents = JSONArray()
            for ((role, text) in history) {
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

            val raw = BufferedReader(
                InputStreamReader(connection.inputStream, Charsets.UTF_8)
            ).use { reader -> reader.readText() }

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
