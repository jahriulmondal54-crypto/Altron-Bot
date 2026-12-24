package com.example.model

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class AltronBrandModuleBinding(
    val brandId: String,
    val particleColor: Color? = null,
    val sparkColor: Color? = null,
    val hackTextColor: Color? = null,
    val onActivate: ((Context) -> Unit)? = null
)

object AltronActivityBrainHub {
    private val brainAskHandlers = ConcurrentHashMap<String, (String, Context, Boolean, ((String) -> Unit)?) -> Unit>()
    private val brainActivators = ConcurrentHashMap<String, (Context) -> Unit>()
    private val brandModules = ConcurrentHashMap<String, AltronBrandModuleBinding>()
    private val voiceSinks = ConcurrentHashMap<String, AltronVoiceSink>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var activeId: String = "ALTRON_BRAIN_V2"

    @Volatile
    private var activeBrandId: String = "ALTRON_BRAIN_V2"

    fun bindContext(context: Context) {
        appContext = context.applicationContext
        brandModules.values.forEach { mod ->
            AltronBrainV2.registerBrainFactory(mod.brandId) { ctx ->
                val target = ctx ?: appContext
                if (target != null) applyBrandInternal(mod, target)
            }
        }
        voiceSinks.values.lastOrNull()?.let { AltronBrainV2.attachVoiceSink(it) }
    }

    fun registerBrain(
        brainId: String,
        activate: (Context) -> Unit,
        ask: (prompt: String, context: Context, speakWithSink: Boolean, onResult: ((String) -> Unit)?) -> Unit
    ) {
        val id = brainId.trim().uppercase().ifEmpty { "ALTRON_BRAIN_V2" }
        brainActivators[id] = activate
        brainAskHandlers[id] = ask

        AltronBrainV2.registerBrainFactory(id) { ctx ->
            val target = ctx ?: appContext
            if (target != null) activate(target)
        }
        AltronBrainV2.registerBrain(object : AltronConnectedBrainNode {
            override val brainId: String = id
            override fun onBrainSwitched(activeBrainId: String) {
                if (activeBrainId.equals(id, ignoreCase = true)) activeId = id
            }
        })
        appContext?.let { if (activeId == id) activate(it) }
    }

    fun registerBrandModule(binding: AltronBrandModuleBinding) {
        val id = binding.brandId.trim().uppercase().ifEmpty { "ALTRON_BRAIN_V2" }
        val cleanBinding = binding.copy(brandId = id)
        brandModules[id] = cleanBinding

        AltronBrainV2.registerBrainFactory(id) { ctx ->
            val target = ctx ?: appContext
            if (target != null) applyBrandInternal(cleanBinding, target)
        }
        AltronBrainV2.registerBrain(object : AltronConnectedBrainNode {
            override val brainId: String = id
            override fun onBrainSwitched(activeBrainId: String) {
                if (activeBrainId.equals(id, ignoreCase = true)) activeBrandId = id
            }
        })
        appContext?.let { if (activeBrandId == id) applyBrandInternal(cleanBinding, it) }
    }

    fun registerVoicePack(sink: AltronVoiceSink, setActive: Boolean = true) {
        val id = sink.sinkId.trim().uppercase().ifEmpty { "VOICE_PACK" }
        voiceSinks[id] = sink
        if (setActive) {
            AltronBrainV2.attachVoiceSink(sink)
        }
    }

    fun activate(brainId: String, context: Context) {
        val id = brainId.trim().uppercase().ifEmpty { "ALTRON_BRAIN_V2" }
        appContext = context.applicationContext
        activeId = id
        activeBrandId = id
        brainActivators[id]?.invoke(context)
        brandModules[id]?.let { applyBrandInternal(it, context) }
        AltronBrainV2.switchToBrain(id, context)
    }

    fun askActive(
        prompt: String,
        context: Context,
        speakWithSink: Boolean = false,
        onResult: ((String) -> Unit)? = null
    ) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        appContext = context.applicationContext
        val handler = brainAskHandlers[activeId] ?: brainAskHandlers["ALTRON_BRAIN_V2"]
        if (handler != null) {
            handler(clean, context, speakWithSink, onResult)
        } else {
            AltronBrainV2.ask(clean, context, speakWithVoiceSink = speakWithSink, onResult = onResult)
        }
    }

    private fun applyBrandInternal(binding: AltronBrandModuleBinding, context: Context) {
        if (binding.particleColor != null && binding.sparkColor != null && binding.hackTextColor != null) {
            AltronBrainConnector.bindBrand(
                brandId = binding.brandId,
                particleColor = binding.particleColor,
                sparkColor = binding.sparkColor,
                hackTextColor = binding.hackTextColor
            )
        } else {
            AltronBrainConnector.bindBrand(brandId = binding.brandId)
        }
        binding.onActivate?.invoke(context)
    }
}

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
            if (granted) startListening()
            else updateStatus("ALTRON: MIC PERMISSION REQUIRED", level = 0f, mode = "ALERT")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        AltronBrandBridge.attachContextAndRestore(this)
        AltronBrainConnector.bindBrand(brandId = "ALTRON_BRAIN_V2")

        bootMasterWiring()
        syncParticleBridge(mode = "IDLE", pushStatusLine = true)
        initTtsEngine()

        setContent {
            AltronParticleScreen(
                modifier = Modifier.fillMaxSize(),
                onScanImageUri = { uri, source ->
                    val label = uri.lastPathSegment ?: "FILE"
                    updateStatus("ALTRON: SCAN $source -> $label", level = 0.35f, mode = "THINK", pushStatusLine = false)
                    AltronBrandBridge.pushMessage("SCAN [$source]: $label", extension = "log", role = "SYS", context = this)
                },
                onMicClick = { handleMicClick() },
                onRestClick = { handleRest() },
                onSendPrompt = { prompt ->
                    val clean = prompt.trim()
                    if (clean.isEmpty()) return@AltronParticleScreen
                    val targetLocale = lockedLocale ?: detectTextLocale(clean)
                    dispatchToBrain(clean, targetLocale)
                }
            )
        }
    }

    private fun bootMasterWiring() {
        AltronBrainV2.attachContext(this)
        AltronActivityBrainHub.bindContext(this)

        AltronActivityBrainHub.registerBrandModule(
            AltronBrandModuleBinding(brandId = "ALTRON_BRAIN_V2")
        )

        AltronActivityBrainHub.registerBrain(
            brainId = "ALTRON_BRAIN_V2",
            activate = { ctx -> AltronBrainV2.activateBrain(ctx) },
            ask = { prompt, ctx, speakWithSink, cb ->
                AltronBrainV2.ask(prompt, context = ctx, speakWithVoiceSink = speakWithSink, onResult = cb)
            }
        )

        AltronBrainV2.attachDeviceActionBridge(object : AltronDeviceActionBridge {
            override fun onToggleFeature(featureKey: String, enable: Boolean, context: Context): Boolean {
                val intent = when (featureKey) {
                    "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
                    "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                    "settings" -> Intent(Settings.ACTION_SETTINGS)
                    else -> return false
                }
                return runCatching {
                    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            }

            override fun onPlaceCall(phoneNumber: String, directCall: Boolean, context: Context): Boolean {
                val hasCallPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) ==
                    PackageManager.PERMISSION_GRANTED
                val action = if (directCall && hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
                return runCatching {
                    context.startActivity(Intent(action, Uri.parse("tel:$phoneNumber")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            }
        })

        AltronActivityBrainHub.registerVoicePack(
            sink = object : AltronVoiceSink {
                override val sinkId: String = "MAIN_ACTIVITY_TTS"
                override fun onAiTextReady(text: String, sourceBrainId: String, languageHint: String) {
                    runOnUiThread {
                        val locale = if (languageHint.isNotBlank()) Locale.forLanguageTag(languageHint) else (lockedLocale ?: detectTextLocale(text))
                        speakReply(text, locale)
                    }
                }
                override fun onVoiceAmplitude(level: Float) {
                    runOnUiThread {
                        voiceLevel = level.coerceIn(0f, 1f)
                        AltronBrandBridge.updateVoiceLevel(voiceLevel)
                    }
                }
                override fun stopVoice() {
                    runOnUiThread {
                        runCatching { tts?.stop() }
                        releaseAssistantFocus()
                        isSpeaking = false
                        voiceLevel = 0f
                        AltronBrandBridge.updateVoiceLevel(0f)
                    }
                }
            },
            setActive = true
        )

        AltronActivityBrainHub.activate("ALTRON_BRAIN_V2", this)
    }

    private fun dispatchToBrain(text: String, targetLocale: Locale) {
        updateStatus("ALTRON: PROCESSING", level = 0.35f, mode = "THINK", pushStatusLine = false)
        AltronBrandBridge.pushMessage(text, extension = "txt", role = "USER", context = this)
        AltronActivityBrainHub.askActive(text, context = this, speakWithSink = false) { reply ->
            runOnUiThread {
                AltronBrainConnector.parseBrainTagsAndEmit(reply, extension = "txt", voiceAmplitude = 0.45f, context = this@MainActivity)
                speakReply(reply, targetLocale)
            }
        }
    }

    private fun updateStatus(nextStatus: String, level: Float = voiceLevel, mode: String? = null, pushStatusLine: Boolean = true) {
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
        val brandId = AltronBrandBridge.uiState.value.config.brandId.ifBlank { "ALTRON_BRAIN_V2" }
        when (mode) {
            "LISTEN" -> AltronBrainConnector.bindBrand(brandId, Color(0xFFFF9F1C), Color(0xFFFFBF69), Color(0xFFFF5A5F))
            "THINK" -> AltronBrainConnector.bindBrand(brandId, Color(0xFFFF7A18), Color(0xFFFFA94D), Color(0xFFFF4D4D))
            "SPEAK" -> AltronBrainConnector.bindBrand(brandId, Color(0xFFFF6B00), Color(0xFFFFD166), Color(0xFFFF4D4D))
            "ALERT" -> AltronBrainConnector.bindBrand(brandId, Color(0xFFFF2A2A), Color(0xFFFF8585), Color(0xFFFF3B3B))
            else -> AltronBrainConnector.bindBrand(brandId = brandId)
        }
        AltronBrandBridge.updateVoiceLevel(voiceLevel)
        AltronBrandBridge.setStatusBanner(statusText)
        AltronBrandBridge.setScanningState(scanning = mode == "THINK")
        if (pushStatusLine) {
            AltronBrandBridge.pushMessage("> $statusText", extension = "log", role = "SYS", context = this)
        }
    }
    private fun initTtsEngine() {
        runCatching { tts?.stop(); tts?.shutdown() }
        ttsReady = false
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            updateStatus("ALTRON: TTS UNAVAILABLE", level = 0f, mode = "ALERT")
            return
        }
        val engine = tts ?: return
        engine.language = resolveBestAvailableLocale(engine, Locale.getDefault())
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
                    isSpeaking = true; isListening = false
                    updateStatus("ALTRON: SPEAKING", level = 0.78f, mode = "SPEAK", pushStatusLine = false)
                }
            }
            override fun onDone(utteranceId: String?) {
                runOnUiThread {
                    releaseAssistantFocus(); isSpeaking = false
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
        pendingReply?.let { (text, locale) -> pendingReply = null; speakReply(text, locale) }
    }

    private fun handleMicClick() {
        if (isSpeaking) { runCatching { tts?.stop() }; releaseAssistantFocus(); isSpeaking = false }
        if (isListening) { stopListening("ALTRON: STANDBY"); return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            val loc = lockedLocale ?: Locale.getDefault()
            val msg = if (loc.language == "hi") "वॉइस रिकग्निशन उपलब्ध नहीं है।" else "Speech recognition is not available."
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
                recognizerRetryCount = 0; isListening = true
                updateStatus("MIC ON: LISTENING", level = 0.25f, mode = "LISTEN", pushStatusLine = false)
            }
            override fun onBeginningOfSpeech() { voiceLevel = 0.45f; AltronBrandBridge.updateVoiceLevel(voiceLevel) }
            override fun onRmsChanged(rmsdB: Float) {
                if (isListening && !isSpeaking) {
                    voiceLevel = ((rmsdB + 2f) / 10f).coerceIn(0.12f, 1f)
                    AltronBrandBridge.updateVoiceLevel(voiceLevel)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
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
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (spoken.isBlank()) { updateStatus("MIC: NO SPEECH MATCH", level = 0f, mode = "ALERT"); return }
                if (isResetCommand(spoken)) {
                    lockedLocale = null
                    val resetLocale = Locale.getDefault()
                    val msg = if (resetLocale.language == "hi") "भाषा ऑटो पर रीसेट हो गई है।" else "Language reset to automatic."
                    AltronBrainConnector.parseBrainTagsAndEmit(msg, extension = "txt", context = this@MainActivity)
                    speakReply(msg, resetLocale)
                    return
                }
                val requested = detectRequestedLanguage(spoken)
                if (requested != null) lockedLocale = requested
                val targetLocale = requested ?: lockedLocale ?: detectTextLocale(spoken)
                dispatchToBrain(spoken, targetLocale)
            }
            override fun onError(error: Int) {
                isListening = false
                if (manualCancel || isSpeaking) return
                voiceLevel = 0f
                if ((error == SpeechRecognizer.ERROR_SERVER || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) && recognizerRetryCount < 1) {
                    recognizerRetryCount++
                    runCatching { speechRecognizer?.destroy() }; speechRecognizer = null
                    updateStatus("ALTRON: AUTO-HEALING MIC", level = 0.15f, mode = "THINK")
                    startListening(); return
                }
                val errStatus = when (error) {
                    SpeechRecognizer.ERROR_CLIENT -> "ALTRON: STANDBY"
                    SpeechRecognizer.ERROR_NO_MATCH -> "MIC: NO SPEECH MATCH"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "MIC: TIMEOUT"
                    SpeechRecognizer.ERROR_AUDIO -> "MIC: AUDIO ERROR"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "MIC: NETWORK ERROR"
                    else -> "ALTRON: STANDBY"
                }
                updateStatus(errStatus, level = 0f, mode = if (errStatus == "ALTRON: STANDBY") "IDLE" else "ALERT")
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
        runCatching { recognizer.startListening(intent) }.onFailure {
            selfHealAudioPipeline(restartTts = false)
            updateStatus("ALTRON: MIC RESET", level = 0f, mode = "ALERT")
        }
    }

    private fun selfHealAudioPipeline(restartTts: Boolean) {
        isListening = false; isSpeaking = false; voiceLevel = 0f
        releaseAssistantFocus()
        runCatching { speechRecognizer?.destroy() }; speechRecognizer = null
        if (restartTts) initTtsEngine()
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
            val detected = when (ch.code) {
                in 0x0980..0x09FF -> Locale("bn", "IN")
                in 0x0900..0x097F -> Locale("hi", "IN")
                in 0x0B80..0x0BFF -> Locale("ta", "IN")
                in 0x0C00..0x0C7F -> Locale("te", "IN")
                in 0x0600..0x06FF -> Locale("ur", "PK")
                in 0x3040..0x30FF -> Locale.JAPANESE
                in 0xAC00..0xD7AF -> Locale.KOREAN
                in 0x4E00..0x9FFF -> Locale.CHINESE
                else -> null
            }
            if (detected != null) return detected
        }
        return Locale.US
    }

    private fun resolveBestAvailableLocale(engine: TextToSpeech, target: Locale): Locale {
        val candidates = listOf(target, Locale(target.language, "IN"), Locale(target.language), Locale("hi", "IN"), Locale.US, Locale.ENGLISH)
        for (loc in candidates) {
            val res = engine.isLanguageAvailable(loc)
            if (res == TextToSpeech.LANG_AVAILABLE || res == TextToSpeech.LANG_COUNTRY_AVAILABLE || res == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE) return loc
        }
        return Locale.getDefault()
    }

    private fun speakReply(text: String, targetLocale: Locale) {
        if (text.isBlank()) return
        if (!ttsReady) { pendingReply = text to targetLocale; return }
        val engine = tts ?: return
        engine.language = resolveBestAvailableLocale(engine, targetLocale)
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }
        updateStatus("ALTRON: SPEAKING", level = 0.65f, mode = "SPEAK", pushStatusLine = false)
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, "altron_reply")
    }

    private fun requestAssistantFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .build()
            focusRequest = req; manager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION") manager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        }
    }

    private fun releaseAssistantFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }; focusRequest = null
        } else {
            @Suppress("DEPRECATION") manager.abandonAudioFocus(null)
        }
    }

    private fun stopListening(nextStatus: String) {
        manualCancel = true; isListening = false
        val nextLevel = if (!isSpeaking) 0f else voiceLevel
        runCatching { speechRecognizer?.cancel() }
        updateStatus(nextStatus, level = nextLevel, mode = if (isSpeaking) "SPEAK" else "IDLE")
    }

    private fun handleRest() {
        pendingReply = null; stopListening("ALTRON: RESTING")
        runCatching { tts?.stop() }; releaseAssistantFocus(); isSpeaking = false
        updateStatus("ALTRON: RESTING", level = 0f, mode = "IDLE")
    }

    override fun onStop() { super.onStop(); if (isListening) stopListening("ALTRON: STANDBY") }

    override fun onDestroy() {
        manualCancel = true
        runCatching { speechRecognizer?.destroy() }; speechRecognizer = null
        runCatching { tts?.stop() }; runCatching { tts?.shutdown() }; tts = null
        releaseAssistantFocus(); super.onDestroy()
    }
}
