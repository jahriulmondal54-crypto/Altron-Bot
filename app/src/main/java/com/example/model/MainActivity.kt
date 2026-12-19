package com.example.model

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var statusText: TextView

    private val speechLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                val spoken = matches?.firstOrNull().orEmpty()
                statusText.text = if (spoken.isNotBlank()) spoken else "कुछ सुनाई नहीं दिया।"
            } else {
                statusText.text = "वॉइस कैंसिल हुआ। Ready for API."
            }
        }

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                statusText.text = "Mic OK. Ready for API."
                startVoiceCommand()
            } else {
                statusText.text = "माइक परमिशन ज़रूरी है।"
                Toast.makeText(this, "Microphone permission denied", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }

        statusText = TextView(this).apply {
            text = "Altron Safe Base Active"
            textSize = 20f
        }

        val checkButton = Button(this).apply {
            text = "CHECK MIC"
            setOnClickListener { checkMicAndListen() }
        }

        root.addView(statusText)
        root.addView(checkButton)
        setContentView(root)
    }

    private fun checkMicAndListen() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            startVoiceCommand()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startVoiceCommand() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Altron सुन रहा है...")
        }

        try {
            statusText.text = "सुन रहा हूँ..."
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            statusText.text = "इस फ़ोन में Speech-to-Text उपलब्ध नहीं है।"
            Toast.makeText(this, "Speech recognizer not available", Toast.LENGTH_SHORT).show()
        }
    }
}
