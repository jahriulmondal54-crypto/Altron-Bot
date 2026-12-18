package com.example.model
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
class MainActivity : ComponentActivity() {
private lateinit var statusText: TextView
private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> statusText.text = if (ok) "Mic connected. Altron ready." else "Mic denied, app still safe." }
override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); try { val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 96, 48, 48) }; statusText = TextView(this).apply { text = "Altron Safe Base Active"; textSize = 20f }; val btn = Button(this).apply { text = "Check Mic"; setOnClickListener { checkMic() } }; box.addView(statusText); box.addView(btn); setContentView(box) } catch (e: Throwable) { setContentView(TextView(this).apply { text = "Safe fallback: ${e.message}" }) } }
private fun checkMic() { if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) statusText.text = "Mic OK. Ready for API." else micPermission.launch(Manifest.permission.RECORD_AUDIO) }
}
