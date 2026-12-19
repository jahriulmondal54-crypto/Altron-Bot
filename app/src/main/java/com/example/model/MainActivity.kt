package com.example.model

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    enum class Mode { STANDBY, LISTENING, RESTING }

    private var mode = Mode.STANDBY
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private lateinit var statusView: TextView
    private lateinit var brain: AltronBrain

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startSpeech()
            } else {
                updateStatus("माइक परमिशन ज़रूरी है")
            }
        }

    private val speechLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val text = result.data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                    .orEmpty()
                onVoiceInput(text)
            } else {
                mode = Mode.STANDBY
                updateStatus("STANDBY")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        brain = AltronBrain(this)
        tts = TextToSpeech(this, this)

        statusView = TextView(this).apply {
            text = "ALTRON: STANDBY"
            textSize = 18f
            setPadding(32, 48, 32, 32)
        }

        val micBtn = Button(this).apply {
            text = "MIC"
            setOnClickListener { requestMic() }
        }

        val restBtn = Button(this).apply {
            text = "REST"
            setOnClickListener {
                mode = Mode.RESTING
                brain.setResting(true)
                updateStatus("RESTING")
                speak("रेस्ट मोड चालू है")
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            addView(statusView)
            addView(micBtn)
            addView(restBtn)
        }

        setContentView(root)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val langResult = tts?.setLanguage(Locale.forLanguageTag("hi-IN"))
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.US
            }
            ttsReady = true
        }
    }

    private fun requestMic() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) startSpeech() else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startSpeech() {
        mode = Mode.LISTENING
        updateStatus("LISTENING...")
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "अल्ट्रॉन कमांड बोलें")
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            mode = Mode.STANDBY
            updateStatus("STANDBY")
            Toast.makeText(this, "Speech recognizer उपलब्ध नहीं है", Toast.LENGTH_SHORT).show()
        }
    }

    private fun onVoiceInput(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) {
            mode = Mode.STANDBY
            updateStatus("STANDBY")
            return
        }

        when {
            text.contains("अल्ट्रॉन कमांड सुनो मेरा") || text.contains("कमांड सुनो") -> {
                mode = Mode.LISTENING
                brain.setResting(false)
                updateStatus("LISTENING: $text")
                speak("जी, कमांड बोलिए")
            }
            text.contains("अल्ट्रॉन अभी तुम रेस्ट लो") || text.contains("रेस्ट लो") -> {
                mode = Mode.RESTING
                brain.setResting(true)
                updateStatus("RESTING")
                speak("ठीक है, मैं रेस्ट कर रहा हूँ")
            }
            mode == Mode.RESTING -> {
                updateStatus("RESTING (बोलें: अल्ट्रॉन कमांड सुनो मेरा)")
            }
            else -> {
                val reply = brain.reply(text)
                mode = Mode.STANDBY
                updateStatus(reply)
                speak(reply)
            }
        }
    }

    private fun updateStatus(message: String) {
        statusView.text = "ALTRON: $message"
    }

    private fun speak(message: String) {
        if (ttsReady) {
            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "altron_reply")
        }
    }

    override fun onDestroy() {
        brain.destroy()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
