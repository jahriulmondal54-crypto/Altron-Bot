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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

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
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val history = ArrayDeque<Pair<String, String>>()
    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var recognizer: SpeechRecognizer? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.forLanguageTag("hi-IN")
                isTtsReady = true
            }
        }
    }

    fun startListening(languageTag: String = "en-US") {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            deliver(AltronResponse("error", "इस डिवाइस पर स्पीच रिकॉग्निशन उपलब्ध नहीं है।"), speak = true)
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
            this.speak(response.replyText)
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
            lower.contains("call") || lower.contains("फ़ोन") || lower.contains("डायल") -> {
                return AltronResponse("open_dialer", "डायलर खोल रहा हूँ।")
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
            lower.contains("hello") || lower.contains("hi") || lower.contains("namaste") ->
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

            val url =
                "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder().url(url).post(body).build()

            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string() ?: return null
                val json = JSONObject(raw)
                val candidates = json.optJSONArray("candidates") ?: return null
                val parts = candidates.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts") ?: return null
                parts.optJSONObject(0)?.optString("text")?.trim()
            }
        } catch (_: Exception) {
            null
        }
    }
}
