package com.example.model

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private var isListening by mutableStateOf(false)
    private var voiceLevel by mutableFloatStateOf(0f)
    private var statusText by mutableStateOf("ALTRON: READY")

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isSpeaking = false
    private var pendingReply: Pair<String, Locale>? = null
    private var manualCancel = false
    private var recognizerRetryCount = 0

    private var lockedLocale: Locale? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startListening()
            } else {
                updateStatus("ALTRON: MIC PERMISSION REQUIRED", level = 0f, mode = "ALERT")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        AltronBrandBridge.attachContextAndRestore(this)
        AltronBrainConnector.bindBrand(brandId = "ALTRON_CORE")
        syncParticleBridge(mode = "IDLE", pushStatusLine = true)
        initTtsEngine()

        setContent {
            AltronParticleScreen(
                modifier = Modifier.fillMaxSize(),
                onScanImageUri = { uri, source ->
                    val label = uri.lastPathSegment ?: "FILE"
                    updateStatus(
                        nextStatus = "ALTRON: SCAN $source -> $label",
                        level = 0.35f,
                        mode = "THINK",
                        pushStatusLine = false
                    )
                    AltronBrandBridge.pushMessage(
                        text = "SCAN [$source]: $label",
                        extension = "log",
                        role = "SYS",
                        context = this
                    )
                },
                onMicClick = { handleMicClick() },
                onRestClick = { handleRest() },
                onSendPrompt = { prompt ->
                    val targetLocale = lockedLocale ?: detectTextLocale(prompt)
                    val reply = buildUniversalReply(prompt, targetLocale, isLanguageSwitch = false)
                    AltronBrainConnector.parseBrainTagsAndEmit(
                        rawReply = reply,
                        extension = "txt",
                        voiceAmplitude = 0.45f,
                        context = this
                    )
                    speakReply(reply, targetLocale)
                }
            )
        }
    }

    private fun updateStatus(
        nextStatus: String,
        level: Float = voiceLevel,
        mode: String? = null,
        pushStatusLine: Boolean = true
    ) {
        statusText = nextStatus
        voiceLevel = level.coerceIn(0f, 1f)
        val resolvedMode = mode ?: when {
            isSpeaking -> "SPEAK"
            isListening -> "LISTEN"
            nextStatus.contains("ERROR") || nextStatus.contains("REQUIRED") -> "ALERT"
            nextStatus.contains("PROCESSING") || nextStatus.contains("HEALING") -> "THINK"
            else -> "IDLE"
        }
        syncParticleBridge(mode = resolvedMode, pushStatusLine = pushStatusLine)
    }

    private fun syncParticleBridge(mode: String, pushStatusLine: Boolean) {
        val currentBrandId = AltronBrandBridge.uiState.value.config.brandId.ifBlank { "ALTRON_CORE" }
        when (mode) {
            "LISTEN" -> AltronBrainConnector.bindBrand(
                brandId = currentBrandId,
                particleColor = Color(0xFFFF9F1C),
                sparkColor = Color(0xFFFFBF69),
                hackTextColor = Color(0xFFFF5A5F)
            )
            "THINK" -> AltronBrainConnector.bindBrand(
                brandId = currentBrandId,
                particleColor = Color(0xFFFF7A18),
                sparkColor = Color(0xFFFFA94D),
                hackTextColor = Color(0xFFFF4D4D)
            )
            "SPEAK" -> AltronBrainConnector.bindBrand(
                brandId = currentBrandId,
                particleColor = Color(0xFFFF6B00),
                sparkColor = Color(0xFFFFD166),
                hackTextColor = Color(0xFFFF4D4D)
            )
            "ALERT" -> AltronBrainConnector.bindBrand(
                brandId = currentBrandId,
                particleColor = Color(0xFFFF2A2A),
                sparkColor = Color(0xFFFF8585),
                hackTextColor = Color(0xFFFF3B3B)
            )
            else -> AltronBrainConnector.bindBrand(brandId = currentBrandId)
        }

        AltronBrandBridge.updateVoiceLevel(voiceLevel)
        AltronBrandBridge.setStatusBanner(statusText)
        AltronBrandBridge.setScanningState(scanning = mode == "THINK")

        if (pushStatusLine) {
            AltronBrandBridge.pushMessage(
                text = "> $statusText",
                extension = "log",
                role = "SYS",
                context = this
            )
        }
    }

    private fun initTtsEngine() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        ttsReady = false
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            updateStatus("ALTRON: TTS UNAVAILABLE", level = 0f, mode = "ALERT")
            return
        }

        val engine = tts ?: return
        val startLocale = resolveBestAvailableLocale(engine, Locale.getDefault())
        engine.language = startLocale
        engine.setPitch(0.66f)
        engine.setSpeechRate(0.82f)
        engine.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                runOnUiThread {
                    requestAssistantFocus()
                    isSpeaking = true
                    isListening = false
                    updateStatus("ALTRON: SPEAKING", level = 0.78f, mode = "SPEAK", pushStatusLine = false)
                }
            }

            override fun onDone(utteranceId: String?) {
                runOnUiThread {
                    releaseAssistantFocus()
                    isSpeaking = false
                    updateStatus("ALTRON: STANDBY", level = 0f, mode = "IDLE", pushStatusLine = false)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                runOnUiThread {
                    selfHealAudioPipeline(restartTts = true)
                    updateStatus("ALTRON: VOICE RECOVERED", level = 0f, mode = "ALERT")
                }
            }
        })

        ttsReady = true
        pendingReply?.let { (text, locale) ->
            pendingReply = null
            speakReply(text, locale)
        }
    }

    private fun handleMicClick() {
        if (isSpeaking) {
            runCatching { tts?.stop() }
            releaseAssistantFocus()
            isSpeaking = false
        }

        if (isListening) {
            stopListening("ALTRON: STANDBY")
            return
        }

        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            startListening()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            val loc = lockedLocale ?: Locale.getDefault()
            val msg = if (loc.language == "hi") {
                "वॉइस रिकग्निशन उपलब्ध नहीं है।"
            } else {
                "Speech recognition is not available."
            }
            updateStatus("ALTRON: NO RECOGNIZER", level = 0f, mode = "ALERT")
            speakReply(msg, loc)
            return
        }

        manualCancel = false
        runCatching { speechRecognizer?.destroy() }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                recognizerRetryCount = 0
                isListening = true
                updateStatus("MIC ON: LISTENING", level = 0.25f, mode = "LISTEN", pushStatusLine = false)
            }

            override fun onBeginningOfSpeech() {
                voiceLevel = 0.45f
                AltronBrandBridge.updateVoiceLevel(voiceLevel)
            }

            override fun onRmsChanged(rmsdB: Float) {
                if (isListening && !isSpeaking) {
                    voiceLevel = ((rmsdB + 2f) / 10f).coerceIn(0.12f, 1f)
                    AltronBrandBridge.updateVoiceLevel(voiceLevel)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                if (!partial.isNullOrBlank()) {
                    statusText = "MIC: $partial"
                    AltronBrandBridge.setStatusBanner(statusText)
                    AltronBrandBridge.setScanningState(scanning = true)
                }
            }

            override fun onEndOfSpeech() {
                isListening = false
                updateStatus("ALTRON: PROCESSING", level = 0.25f, mode = "THINK", pushStatusLine = false)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val spoken = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()

                if (isResetCommand(spoken)) {
                    lockedLocale = null
                    val resetLocale = Locale.getDefault()
                    val msg = if (resetLocale.language == "hi") {
                        "भाषा ऑटो पर रीसेट हो गई है।"
                    } else {
                        "Language reset to automatic."
                    }
                    AltronBrainConnector.parseBrainTagsAndEmit(msg, extension = "txt", context = this@MainActivity)
                    speakReply(msg, resetLocale)
                    return
                }

                val requestedLocale = detectRequestedLanguage(spoken)
                if (requestedLocale != null) {
                    lockedLocale = requestedLocale
                }

                val targetLocale = requestedLocale
                    ?: lockedLocale
                    ?: detectTextLocale(spoken)

                val reply = buildUniversalReply(spoken, targetLocale, requestedLocale != null)
                AltronBrainConnector.parseBrainTagsAndEmit(reply, extension = "txt", context = this@MainActivity)
                speakReply(reply, targetLocale)
            }

            override fun onError(error: Int) {
                isListening = false
                if (manualCancel || isSpeaking) return
                voiceLevel = 0f

                if ((error == SpeechRecognizer.ERROR_SERVER || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) &&
                    recognizerRetryCount < 1
                ) {
                    recognizerRetryCount++
                    runCatching { speechRecognizer?.destroy() }
                    speechRecognizer = null
                    updateStatus("ALTRON: AUTO-HEALING MIC", level = 0.15f, mode = "THINK")
                    startListening()
                    return
                }

                val errStatus = when (error) {
                    SpeechRecognizer.ERROR_CLIENT -> "ALTRON: STANDBY"
                    SpeechRecognizer.ERROR_NO_MATCH -> "MIC: NO SPEECH MATCH"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "MIC: TIMEOUT"
                    SpeechRecognizer.ERROR_AUDIO -> "MIC: AUDIO ERROR"
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "MIC: NETWORK ERROR"
                    else -> "ALTRON: STANDBY"
                }
                val errMode = if (errStatus == "ALTRON: STANDBY") "IDLE" else "ALERT"
                updateStatus(errStatus, level = 0f, mode = errMode)
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val listenTag = (lockedLocale ?: Locale.getDefault()).toLanguageTag()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, listenTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, listenTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        runCatching {
            recognizer.startListening(intent)
        }.onFailure {
            selfHealAudioPipeline(restartTts = false)
            updateStatus("ALTRON: MIC RESET", level = 0f, mode = "ALERT")
        }
    }
    private fun selfHealAudioPipeline(restartTts: Boolean) {
        isListening = false
        isSpeaking = false
        voiceLevel = 0f
        releaseAssistantFocus()
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        if (restartTts) {
            initTtsEngine()
        }
    }

    private fun isResetCommand(text: String): Boolean {
        val t = text.lowercase(Locale.ROOT)
        return listOf("auto", "ऑटो", "reset language", "भाषा रीसेट", "ری سیٹ").any { it in t }
    }

    private fun detectRequestedLanguage(text: String): Locale? {
        val t = text.lowercase(Locale.ROOT)
        return when {
            listOf("hindi", "हिंदी", "हिन्दी", "हिंग्लिश").any { it in t } -> Locale("hi", "IN")
            listOf("english", "अंग्रेजी", "इंग्लिश", "ইংরেজি", "انگلش").any { it in t } -> Locale.US
            listOf("bengali", "bangla", "বাংলা", "बंगाली").any { it in t } -> Locale("bn", "IN")
            listOf("urdu", "اردو", "उर्दू").any { it in t } -> Locale("ur", "PK")
            listOf("marathi", "मराठी").any { it in t } -> Locale("mr", "IN")
            listOf("tamil", "தமிழ்", "तमिल").any { it in t } -> Locale("ta", "IN")
            listOf("telugu", "తెలుగు", "तेलुगु").any { it in t } -> Locale("te", "IN")
            listOf("arabic", "العربية", "अरबी").any { it in t } -> Locale("ar", "SA")
            listOf("spanish", "español", "स्पैनिश").any { it in t } -> Locale("es", "ES")
            listOf("french", "français", "फ्रेंच").any { it in t } -> Locale("fr", "FR")
            listOf("german", "deutsch", "जर्मन").any { it in t } -> Locale("de", "DE")
            listOf("japanese", "日本語", "जापानी").any { it in t } -> Locale.JAPANESE
            listOf("korean", "한국어", "कोरियाई").any { it in t } -> Locale.KOREAN
            else -> null
        }
    }

    private fun detectTextLocale(text: String): Locale {
        if (text.isBlank()) return Locale.getDefault()
        for (ch in text) {
            val code = ch.code
            val detected: Locale? = when {
                code in 0x0980..0x09FF -> Locale("bn", "IN")
                code in 0x0900..0x097F -> Locale("hi", "IN")
                code in 0x0B80..0x0BFF -> Locale("ta", "IN")
                code in 0x0C00..0x0C7F -> Locale("te", "IN")
                code in 0x0600..0x06FF -> Locale("ur", "PK")
                code in 0x3040..0x30FF -> Locale.JAPANESE
                code in 0xAC00..0xD7AF -> Locale.KOREAN
                code in 0x4E00..0x9FFF -> Locale.CHINESE
                else -> null
            }
            if (detected != null) return detected
        }
        return Locale.US
    }

    private fun buildUniversalReply(
        spoken: String,
        locale: Locale,
        isLanguageSwitch: Boolean
    ): String {
        val lang = locale.language.lowercase(Locale.ROOT)
        val lower = spoken.lowercase(Locale.ROOT)

        if (spoken.isBlank()) {
            return when (lang) {
                "hi", "mr" -> "मैंने कुछ सुना नहीं, कृपया फिर से बोलिए।"
                "bn" -> "আমি কিছু শুনতে পাইনি, দয়া করে আবার বলুন।"
                "ur" -> "مجھے کچھ سنائی نہیں دیا، براہ کرم دوبارہ بولیں۔"
                else -> "I did not hear anything. Please speak again."
            }
        }

        if (isLanguageSwitch) {
            return when (lang) {
                "hi" -> "ठीक है, अब मैं हिंदी में जवाब दूँगा।"
                "bn" -> "ঠিক আছে, এখন আমি বাংলায় উত্তর দেব।"
                "ur" -> "ٹھیک ہے، اب میں اردو میں جواب دوں گا۔"
                "mr" -> "ठीक आहे, आता मी मराठीत उत्तर देईन."
                "es" -> "Entendido, ahora responderé en español."
                "fr" -> "Compris, je répondrai en français."
                "de" -> "Verstanden, ich antworte jetzt auf Deutsch."
                "ja" -> "了解しました。これからは日本語で答えます。"
                "ko" -> "알겠습니다. 이제 한국어로 답하겠습니다."
                "ar" -> "حسنًا، سأجيب الآن باللغة العربية."
                else -> "Understood. I will reply in ${locale.displayLanguage}."
            }
        }

        val asksTime = listOf(
            "time", "কত বাজে", "সময়", "টাইম", "कितने बजे", "समय", "टाइम", "वेळ", "وقت", "ٹائم"
        ).any { it in lower || it in spoken }

        if (asksTime) {
            val now = SimpleDateFormat("hh:mm a", Locale.ENGLISH).format(Date())
            return when (lang) {
                "hi" -> "अभी $now बजे हैं।"
                "bn" -> "এখন বাজে $now।"
                "ur" -> "ابھی $now بجے ہیں۔"
                "mr" -> "आता $now वाजले आहेत."
                "es" -> "Son las $now."
                "fr" -> "Il est $now."
                "de" -> "Es ist $now."
                "ja" -> "現在の時刻は${now}です。"
                "ko" -> "현재 시간은 ${now}입니다."
                "ar" -> "الساعة الآن $now."
                else -> "The current time is $now."
            }
        }

        val asksIdentity = listOf(
            "who are you", "your name", "নাম", "कौन हो", "नाम क्या", "तुम कौन", "کون ہو"
        ).any { it in lower || it in spoken }

        if (asksIdentity) {
            return when (lang) {
                "hi" -> "मैं अल्ट्रॉन हूँ, आपकी सेवा में तैयार।"
                "bn" -> "আমি অটল, আপনার সেবায় হাজির।"
                "ur" -> "میں الٹرون ہوں، آپ کی خدمت میں حاضر۔"
                "mr" -> "मी अल्ट्रॉन आहे, तुमच्या सेवेत सज्ज."
                else -> "I am Altron, steady and ready to assist."
            }
        }

        return when (lang) {
            "hi" -> "मैंने सुना: $spoken।"
            "bn" -> "আপনি বলেছেন: $spoken।"
            "ur" -> "آپ نے کہا: $spoken"
            "mr" -> "तुम्ही म्हणालात: $spoken."
            else -> "You said: $spoken."
        }
    }

    private fun resolveBestAvailableLocale(engine: TextToSpeech, target: Locale): Locale {
        val candidates = listOf(
            target,
            Locale(target.language, "IN"),
            Locale(target.language),
            Locale("hi", "IN"),
            Locale.US,
            Locale.ENGLISH
        )
        for (loc in candidates) {
            val res = engine.isLanguageAvailable(loc)
            if (res == TextToSpeech.LANG_AVAILABLE ||
                res == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                res == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
            ) {
                return loc
            }
        }
        return Locale.getDefault()
    }

    private fun speakReply(text: String, targetLocale: Locale) {
        if (text.isBlank()) return
        if (!ttsReady) {
            pendingReply = text to targetLocale
            return
        }
        val engine = tts ?: return
        engine.language = resolveBestAvailableLocale(engine, targetLocale)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        updateStatus("ALTRON: SPEAKING", level = 0.65f, mode = "SPEAK", pushStatusLine = false)
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, "altron_reply")
    }

    private fun requestAssistantFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .build()
            focusRequest = req
            manager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }
    }

    private fun releaseAssistantFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(null)
        }
    }

    private fun stopListening(nextStatus: String) {
        manualCancel = true
        isListening = false
        val nextLevel = if (!isSpeaking) 0f else voiceLevel
        runCatching { speechRecognizer?.cancel() }
        updateStatus(nextStatus, level = nextLevel, mode = if (isSpeaking) "SPEAK" else "IDLE")
    }

    private fun handleRest() {
        pendingReply = null
        stopListening("ALTRON: RESTING")
        runCatching { tts?.stop() }
        releaseAssistantFocus()
        isSpeaking = false
        updateStatus("ALTRON: RESTING", level = 0f, mode = "IDLE")
    }

    override fun onStop() {
        super.onStop()
        if (isListening) {
            stopListening("ALTRON: STANDBY")
        }
    }

    override fun onDestroy() {
        manualCancel = true
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        releaseAssistantFocus()
        super.onDestroy()
    }
}
