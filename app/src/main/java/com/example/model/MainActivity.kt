package com.example.model

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        val orbView = JarvisOrbView(this)
        container.addView(orbView)

        val titleText = TextView(this).apply {
            text = "ALTRON AI — ONLINE"
            setTextColor(Color.rgb(0, 220, 255))
            textSize = 22f
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 120, 0, 0)
        }
        container.addView(titleText)

        setContentView(container)
    }
}
