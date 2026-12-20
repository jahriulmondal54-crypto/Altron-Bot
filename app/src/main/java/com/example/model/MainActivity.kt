package com.example.model

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {

    private var isListening by mutableStateOf(false)
    private var voiceLevel by mutableFloatStateOf(0f)
    private var statusText by mutableStateOf("ALTRON: READY")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            AltronParticleScreen(
                statusText = statusText,
                isListening = isListening,
                voiceLevel = voiceLevel,
                onMicClick = {
                    isListening = !isListening
                    voiceLevel = if (isListening) 0.55f else 0f
                    statusText = if (isListening) "ALTRON: ACTIVE" else "ALTRON: STANDBY"
                },
                onRestClick = {
                    isListening = false
                    voiceLevel = 0f
                    statusText = "ALTRON: RESTING"
                },
                onAssembled = {
                    statusText = "ALTRON: HELLO SIR"
                }
            )
        }
    }
}
