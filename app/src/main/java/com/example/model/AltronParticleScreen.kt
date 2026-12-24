package com.example.model

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.*
import kotlin.random.Random

enum class AltronVoiceEngineMode { SYSTEM_TTS, AI_VOICE_FILE, STREAM_BRIDGE }

data class AltronUiVoicePack(
    val packId: String = "ALTRON_AI_VOICE_V1",
    val providerId: String = "altron_voice_pack_file",
    val modelAssetPath: String = "voices/altron_ai_pack.bin",
    val speakerId: String = "altron_core_male",
    val engineMode: AltronVoiceEngineMode = AltronVoiceEngineMode.AI_VOICE_FILE,
    val languageTag: String = "hi-IN",
    val pitch: Float = 0.86f,
    val speechRate: Float = 0.88f,
    val voiceNameHint: String = "",
    val reactiveGain: Float = 1.0f
) {
    fun toBrainPack(): AltronVoicePack = AltronVoicePack(
        packId = packId, displayName = voiceNameHint.ifBlank { packId },
        languageTag = languageTag, pitch = pitch, speechRate = speechRate, engineTag = providerId
    )
}

interface AltronScreenVoiceEngine {
    fun onVoicePackBound(pack: AltronUiVoicePack)
    fun speak(text: String, pack: AltronUiVoicePack, onAmplitude: ((Float) -> Unit)? = null)
    fun stopSpeaking()
}

data class AltronVisualConfig(
    val brandId: String = "ALTRON_CORE",
    val particleColor: Color = Color(0xFF9BE7FF),
    val sparkColor: Color = Color(0xFFB388FF),
    val webLineColor: Color = Color(0xFF4FC3F7),
    val hackTextColor: Color = Color(0xFFEAE4F8),
    val fogVioletColor: Color = Color(0xFF5E23B8),
    val fogBlueColor: Color = Color(0xFF1A4DB3),
    val fogCyanColor: Color = Color(0xFF128FA8),
    val fogAmberColor: Color = Color(0xFF3E278F),
    val fogEdgeColor: Color = Color(0xFF000000),
    val clockwiseSpin: Boolean = true,
    val baseSpinSpeed: Float = 0.34f,
    val enableSparkOnZoom: Boolean = true,
    val sparkZoomThreshold: Float = 1.25f,
    val maxZoom: Float = 4.5f,
    val minZoom: Float = 0.65f,
    val mainParticleCount: Int = 2000,
    val fogParticleCount: Int = 2000,
    val microFogCount: Int = 1000,
    val maxRenderBudgetPerFrame: Int = 640,
    val entryDurationMs: Int = 900
)

data class AltronBrainProfile(
    val brainId: String = "ALTRON_BRAIN_V1",
    val mode: String = "STANDBY",
    val visual: AltronVisualConfig = AltronVisualConfig(),
    val voicePack: AltronUiVoicePack = AltronUiVoicePack(),
    val keepPastMemory: Boolean = true
)

data class AltronMessageLine(
    val id: String, val text: String, val role: String = "SYS",
    val brainId: String = "ALTRON_BRAIN_V1", val isCodeBlock: Boolean = false, val suggestedExtension: String = "kt"
)

data class AltronUiState(
    val config: AltronVisualConfig = AltronVisualConfig(),
    val voicePack: AltronUiVoicePack = AltronUiVoicePack(),
    val activeBrainId: String = "ALTRON_BRAIN_V1",
    val messages: List<AltronMessageLine> = listOf(
        AltronMessageLine("1", "> SYS: ALTRON_CORE ONLINE", role = "SYS", suggestedExtension = "log"),
        AltronMessageLine("2", "> GHOST_PANE: READY", role = "SYS", suggestedExtension = "log")
    ),
    val memoryArchive: List<AltronMessageLine> = emptyList(),
    val statusBanner: String = "ALTRON: STANDBY",
    val voiceLevel: Float = 0f, val isScanning: Boolean = false, val lastScanResult: String = ""
)

data class AltronBrainThemePacket(
    val brandId: String, val mode: String = "STANDBY",
    val particleColorHex: Long? = null, val sparkColorHex: Long? = null, val webLineColorHex: Long? = null,
    val hackTextColorHex: Long? = null, val fogVioletHex: Long? = null, val fogBlueHex: Long? = null,
    val fogCyanHex: Long? = null, val fogAmberHex: Long? = null, val fogEdgeHex: Long? = null,
    val clockwiseSpin: Boolean? = null, val mainParticleCount: Int? = null, val fogParticleCount: Int? = null,
    val microFogCount: Int? = null, val voiceAmplitude: Float? = null, val voicePack: AltronUiVoicePack? = null
)

object AltronBrandBridge {
    private const val PREFS_NAME = "altron_brain_memory_prefs"
    private const val KEY_MEMORY_JSON = "memory_json_v1"
    private const val KEY_BRAIN_ID = "active_brain_id"
    private const val KEY_VOICE_PACK = "voice_pack_json"

    private val _uiState = MutableStateFlow(AltronUiState())
    val uiState: StateFlow<AltronUiState> = _uiState.asStateFlow()

    private val _screenEngine = MutableStateFlow<AltronScreenVoiceEngine?>(null)
    val screenEngine: StateFlow<AltronScreenVoiceEngine?> = _screenEngine.asStateFlow()

    fun registerScreenEngine(engine: AltronScreenVoiceEngine, pack: AltronUiVoicePack? = null, context: Context? = null) {
        _screenEngine.value = engine
        pack?.let { applyVoicePack(it, context) }
    }

    fun attachContextAndRestore(context: Context) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedBrain = prefs.getString(KEY_BRAIN_ID, null)
            val restoredVoice = prefs.getString(KEY_VOICE_PACK, null)?.let { raw ->
                runCatching {
                    val o = JSONObject(raw)
                    val mode = runCatching { AltronVoiceEngineMode.valueOf(o.optString("engineMode", "AI_VOICE_FILE")) }
                        .getOrDefault(AltronVoiceEngineMode.AI_VOICE_FILE)
                    AltronUiVoicePack(
                        packId = o.optString("packId", "ALTRON_AI_VOICE_V1"),
                        providerId = o.optString("providerId", "altron_voice_pack_file"),
                        modelAssetPath = o.optString("modelAssetPath", "voices/altron_ai_pack.bin"),
                        speakerId = o.optString("speakerId", "altron_core_male"),
                        engineMode = mode, languageTag = o.optString("languageTag", "hi-IN"),
                        pitch = o.optDouble("pitch", 0.86).toFloat(), speechRate = o.optDouble("speechRate", 0.88).toFloat(),
                        voiceNameHint = o.optString("voiceNameHint", ""), reactiveGain = o.optDouble("reactiveGain", 1.0).toFloat()
                    )
                }.getOrNull()
            }
            val restoredArchive = prefs.getString(KEY_MEMORY_JSON, null)?.let { raw ->
                runCatching {
                    val arr = JSONArray(raw)
                    buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            add(AltronMessageLine(o.optString("id", "m_$i"), o.optString("text", ""), o.optString("role", "SYS"), o.optString("brainId", "ALTRON_BRAIN_V1"), o.optBoolean("isCodeBlock", false), o.optString("ext", "kt")))
                        }
                    }
                }.getOrNull()
            }.orEmpty()

            _uiState.update { s ->
                s.copy(
                    activeBrainId = savedBrain ?: s.activeBrainId, voicePack = restoredVoice ?: s.voicePack,
                    memoryArchive = restoredArchive.ifEmpty { s.memoryArchive },
                    messages = if (restoredArchive.isNotEmpty()) (restoredArchive + s.messages).distinctBy { it.id }.takeLast(6) else s.messages
                )
            }
        }
    }

    fun persistMemory(context: Context) {
        runCatching {
            val s = _uiState.value
            val arr = JSONArray().apply {
                s.memoryArchive.takeLast(100).forEach { m ->
                    put(JSONObject().apply { put("id", m.id); put("text", m.text); put("role", m.role); put("brainId", m.brainId); put("isCodeBlock", m.isCodeBlock); put("ext", m.suggestedExtension) })
                }
            }
            val vpJson = JSONObject().apply {
                put("packId", s.voicePack.packId); put("providerId", s.voicePack.providerId); put("modelAssetPath", s.voicePack.modelAssetPath)
                put("speakerId", s.voicePack.speakerId); put("engineMode", s.voicePack.engineMode.name); put("languageTag", s.voicePack.languageTag)
                put("pitch", s.voicePack.pitch); put("speechRate", s.voicePack.speechRate); put("voiceNameHint", s.voicePack.voiceNameHint); put("reactiveGain", s.voicePack.reactiveGain)
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_MEMORY_JSON, arr.toString()).putString(KEY_BRAIN_ID, s.activeBrainId).putString(KEY_VOICE_PACK, vpJson.toString()).apply()
        }
    }

    fun updateBrandConfig(transform: (AltronVisualConfig) -> AltronVisualConfig) =
        _uiState.update { s -> val u = transform(s.config); s.copy(config = u, activeBrainId = u.brandId) }

    fun applyFullBrandConfig(newConfig: AltronVisualConfig) =
        _uiState.update { it.copy(config = newConfig, activeBrainId = newConfig.brandId) }

    fun applyVoicePack(pack: AltronUiVoicePack, context: Context? = null) {
        _uiState.update { it.copy(voicePack = pack) }
        AltronVoicePackRegistry.bind(pack.toBrainPack(), AltronVoicePackRegistry.currentEngine())
        _screenEngine.value?.onVoicePackBound(pack)
        context?.let { persistMemory(it) }
    }

    fun setStatusBanner(status: String) = _uiState.update { it.copy(statusBanner = status) }

    fun updateVoiceLevel(level: Float) {
        val g = _uiState.value.voicePack.reactiveGain.coerceIn(0.2f, 2.5f)
        _uiState.update { it.copy(voiceLevel = (level * g).coerceIn(0f, 1f)) }
    }

    fun pushMessage(text: String, isCodeBlock: Boolean = false, extension: String = "kt", role: String = "SYS", context: Context? = null) {
        val item = AltronMessageLine("${System.currentTimeMillis()}_${Random.nextInt(1000)}", text.replace("\r\n", "\n"), role, _uiState.value.activeBrainId, isCodeBlock, extension)
        _uiState.update { s -> s.copy(messages = (s.messages + item).takeLast(6), memoryArchive = (s.memoryArchive + item).takeLast(100)) }
        context?.let { persistMemory(it) }
    }

    fun setScanningState(scanning: Boolean, result: String = "") = _uiState.update { it.copy(isScanning = scanning, lastScanResult = result) }
}

object AltronRawCodeActions {
    fun sanitizeRawCode(input: String): String =
        input.replace("\r\n", "\n").replace("\u201C", "\"").replace("\u201D", "\"").replace("\u2018", "'").replace("\u2019", "'").replace(Regex("\u001B\\[[;\\d]*m"), "")

    fun copyRaw(context: Context, text: String) {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("AltronRawCode", sanitizeRawCode(text)))
        Toast.makeText(context, "Copied (Raw Code)", Toast.LENGTH_SHORT).show()
    }

    fun readClipboard(context: Context): String {
        val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip ?: return ""
        return if (clip.itemCount == 0) "" else sanitizeRawCode(clip.getItemAt(0).coerceToText(context)?.toString().orEmpty())
    }

    fun shareRaw(context: Context, text: String) = context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, sanitizeRawCode(text)) }, "Share Code"))

    fun downloadRaw(context: Context, text: String, extension: String = "kt") {
        val clean = sanitizeRawCode(text)
        val fileName = "altron_code_${System.currentTimeMillis()}.$extension"
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName); put(MediaStore.Downloads.MIME_TYPE, "text/plain"); put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                })
                uri?.let { context.contentResolver.openOutputStream(it)?.use { out -> out.write(clean.toByteArray(Charsets.UTF_8)) }; Toast.makeText(context, "Saved: Downloads/$fileName", Toast.LENGTH_SHORT).show() }
            } else {
                val file = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), fileName).apply { parentFile?.mkdirs() }
                FileOutputStream(file).use { it.write(clean.toByteArray(Charsets.UTF_8)) }
                Toast.makeText(context, "Saved: ${file.name}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
private enum class ParticleTier { MAIN_CORE, FOG_CLOUD, MICRO_FOG }

private data class GalaxyParticle3D(
    val x: Float, val y: Float, val z: Float,
    val speedFactor: Float, val baseSize: Float, val pulsePhase: Float,
    val sparkBias: Float, val fogBand: Int, val tier: ParticleTier, val scatterDir: Offset
)

private data class GalaxyFieldPool(
    val mainParticles: List<GalaxyParticle3D>,
    val fogParticles: List<GalaxyParticle3D>,
    val microFogParticles: List<GalaxyParticle3D>
)

private data class ProjectedParticle(val pos: Offset, val depthScale: Float, val particle: GalaxyParticle3D)

private fun createGalaxyFieldPool(mainCount: Int, fogCount: Int, microCount: Int): GalaxyFieldPool {
    fun buildTier(count: Int, tier: ParticleTier, seedOffset: Int): List<GalaxyParticle3D> {
        val safeCount = count.coerceIn(0, 3000)
        val random = Random(20261222 + seedOffset)
        return List(safeCount) { index ->
            val arm = index % 4
            val r = sqrt(random.nextFloat()).coerceIn(0.04f, 1.0f)
            val theta = (arm * (PI.toFloat() / 2f)) + r * 3.75f + (random.nextFloat() - 0.5f) * 0.80f
            val thickness = (random.nextFloat() - 0.5f) * (0.52f * (1f - r * 0.50f) + 0.08f)
            val sAngle = random.nextFloat() * 2f * PI.toFloat()
            val sMag = 0.85f + random.nextFloat() * 1.45f
            val size = when (tier) {
                ParticleTier.MAIN_CORE -> 1.2f + random.nextFloat() * 2.1f
                ParticleTier.FOG_CLOUD -> 5.2f + random.nextFloat() * 7.8f
                ParticleTier.MICRO_FOG -> 1.8f + random.nextFloat() * 2.6f
            }
            GalaxyParticle3D(
                x = cos(theta) * r, y = thickness, z = sin(theta) * r,
                speedFactor = 0.97f + random.nextFloat() * 0.06f, baseSize = size,
                pulsePhase = random.nextFloat() * 2f * PI.toFloat(), sparkBias = random.nextFloat(),
                fogBand = index % 4, tier = tier, scatterDir = Offset(cos(sAngle) * sMag, sin(sAngle) * sMag)
            )
        }
    }
    return GalaxyFieldPool(buildTier(mainCount, ParticleTier.MAIN_CORE, 11), buildTier(fogCount, ParticleTier.FOG_CLOUD, 29), buildTier(microCount, ParticleTier.MICRO_FOG, 73))
}

@Composable
private fun GalaxyCanvasLayer(
    pool: GalaxyFieldPool, config: AltronVisualConfig, entryProgress: Float, continuousSpin: Float,
    yawRad: Float, pitchRad: Float, scatterProgress: Float, zoomScale: Float, panOffset: Offset,
    voiceLevel: Float, timeSec: Float, modifier: Modifier = Modifier
) {
    val dirSign = if (config.clockwiseSpin) 1f else -1f
    val totalYaw = continuousSpin + yawRad
    val totalPitch = pitchRad
    val fogSpinDeg = Math.toDegrees(totalYaw.toDouble()).toFloat()
    val sparkActive = config.enableSparkOnZoom && zoomScale >= config.sparkZoomThreshold
    val sparkStrength = if (sparkActive) ((zoomScale - config.sparkZoomThreshold) / 0.85f).coerceIn(0.35f, 1.0f) else 0.28f

    Canvas(modifier = modifier.background(Color.Black)) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f) + panOffset
        val maxDim = max(size.width, size.height)
        val baseRadius = min(size.width, size.height) * 0.52f * zoomScale
        val joinFactor = FastOutSlowInEasing.transform(entryProgress.coerceIn(0f, 1f))
        val voicePulse = 1f + voiceLevel * 0.16f

        drawRect(color = Color.Black)

        rotate(degrees = fogSpinDeg, pivot = center) {
            val fogRadius = maxDim * 0.72f
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFF9BE7FF).copy(alpha = 0.28f * joinFactor),
                        0.18f to config.fogVioletColor.copy(alpha = 0.48f * joinFactor),
                        0.46f to config.fogBlueColor.copy(alpha = 0.34f * joinFactor),
                        0.74f to config.fogCyanColor.copy(alpha = 0.18f * joinFactor),
                        1.0f to config.fogEdgeColor
                    ),
                    center = center, radius = fogRadius
                ),
                radius = fogRadius, center = center
            )
            val lobeA = Offset(center.x + baseRadius * 0.34f, center.y - baseRadius * 0.14f)
            val lobeB = Offset(center.x - baseRadius * 0.34f, center.y + baseRadius * 0.16f)
            drawCircle(Brush.radialGradient(listOf(config.fogVioletColor.copy(alpha = 0.34f * joinFactor), Color.Transparent), lobeA, baseRadius * 0.72f), baseRadius * 0.72f, lobeA, blendMode = BlendMode.Plus)
            drawCircle(Brush.radialGradient(listOf(config.fogCyanColor.copy(alpha = 0.26f * joinFactor), Color.Transparent), lobeB, baseRadius * 0.70f), baseRadius * 0.70f, lobeB, blendMode = BlendMode.Plus)
        }

        val cosY = cos(totalYaw); val sinY = sin(totalYaw); val cosP = cos(totalPitch); val sinP = sin(totalPitch)
        fun projectList(source: List<GalaxyParticle3D>, maxBudget: Int): List<ProjectedParticle> {
            if (source.isEmpty() || maxBudget <= 0) return emptyList()
            val step = max(1, source.size / maxBudget)
            val out = ArrayList<ProjectedParticle>(min(source.size, maxBudget))
            var idx = 0
            while (idx < source.size) {
                val p = source[idx]
                val dO = totalYaw * (p.speedFactor - 1f); val cO = cos(dO); val sO = sin(dO)
                val x0 = p.x * cO - p.z * sO; val z0 = p.x * sO + p.z * cO; val y0 = p.y
                val x1 = x0 * cosY - z0 * sinY; val z1 = x0 * sinY + z0 * cosY
                val y2 = y0 * cosP - z1 * sinP; val z2 = y0 * sinP + z1 * cosP
                val persp = (1.45f / (1.45f + z2 * 0.55f)).coerceIn(0.45f, 1.95f)
                val scatterPx = scatterProgress * maxDim * 0.58f
                val targetPos = Offset(center.x + x1 * baseRadius * voicePulse * persp + p.scatterDir.x * scatterPx, center.y + y2 * baseRadius * voicePulse * persp + p.scatterDir.y * scatterPx)
                val startPos = Offset(center.x + p.scatterDir.x * maxDim * 0.72f, center.y + p.scatterDir.y * maxDim * 0.72f)
                out.add(ProjectedParticle(Offset(startPos.x + (targetPos.x - startPos.x) * joinFactor, startPos.y + (targetPos.y - startPos.y) * joinFactor), persp, p))
                idx += step
            }
            return out
        }

        val budget = config.maxRenderBudgetPerFrame.coerceIn(180, 1200)
        val fogProjected = projectList(pool.fogParticles, (budget * 0.34f).toInt())
        val microProjected = projectList(pool.microFogParticles, (budget * 0.26f).toInt())
        val mainProjected = projectList(pool.mainParticles, (budget * 0.40f).toInt())

        fogProjected.forEach { item ->
            val p = item.particle
            val blink = 0.58f + 0.42f * (0.5f + 0.5f * sin(timeSec * 2.1f + p.pulsePhase))
            val col = when (p.fogBand) { 0 -> config.fogVioletColor; 1 -> config.fogBlueColor; 2 -> config.fogCyanColor; else -> config.fogAmberColor }
            drawCircle(col.copy(alpha = (0.15f * blink * joinFactor).coerceIn(0f, 0.28f)), (p.baseSize * item.depthScale * zoomScale.coerceIn(0.75f, 1.8f)).coerceAtLeast(3.5f) * 1.8f, item.pos, blendMode = BlendMode.Plus)
        }
        microProjected.forEach { item ->
            val p = item.particle
            val blink = 0.58f + 0.42f * (0.5f + 0.5f * sin(timeSec * 2.5f + p.pulsePhase))
            val col = when (p.fogBand) { 0 -> config.fogVioletColor; 1 -> config.fogBlueColor; 2 -> config.fogCyanColor; else -> config.fogAmberColor }
            drawCircle(col.copy(alpha = (0.36f * blink * joinFactor).coerceIn(0f, 0.55f)), (p.baseSize * item.depthScale * zoomScale.coerceIn(0.75f, 1.8f)).coerceAtLeast(1.4f) * 1.5f, item.pos, blendMode = BlendMode.Plus)
        }

        // हल्के स्पाइरल स्पार्क्स (कोई क्यूब/ग्रिड नहीं)
        for (i in mainProjected.indices step 14) {
            val a = mainProjected[i]
            val t = ((timeSec * 1.35f * dirSign + i * 0.17f) % 1f + 1f) % 1f
            drawCircle(config.sparkColor.copy(alpha = (0.42f * sparkStrength * joinFactor).coerceIn(0f, 0.72f)), 1.5f + sparkStrength, Offset(a.pos.x + t * 6f, a.pos.y - t * 4f), blendMode = BlendMode.Plus)
        }

        mainProjected.forEach { item ->
            val p = item.particle
            val blink = 0.60f + 0.40f * (0.5f + 0.5f * sin(timeSec * 2.3f + p.pulsePhase))
            val radius = (p.baseSize * item.depthScale * (0.84f + voiceLevel * 0.28f) * zoomScale.coerceIn(0.75f, 1.9f)).coerceAtLeast(1.1f)
            drawCircle(config.particleColor.copy(alpha = (0.20f * blink * joinFactor).coerceIn(0f, 0.42f)), radius * 2.0f, item.pos, blendMode = BlendMode.Plus)
            drawCircle((if (p.sparkBias > 0.72f) config.sparkColor else config.particleColor).copy(alpha = (0.95f * blink * joinFactor).coerceIn(0f, 1f)), radius, item.pos)
        }

        val coreRadius = baseRadius * (0.22f + voiceLevel * 0.06f)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.78f * joinFactor), Color(0xFF80D8FF).copy(alpha = 0.42f * joinFactor), Color(0xFF5E23B8).copy(alpha = 0.14f * joinFactor), Color.Transparent), center, coreRadius), coreRadius, center, blendMode = BlendMode.Plus)
        drawCircle(Color(0xFF9BE7FF).copy(alpha = 0.22f * joinFactor), baseRadius * 0.24f, center, style = Stroke(width = 1.2f))
    }
}
@Composable
private fun AltronIconGlyph(kind: String, tint: Color, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height
        val stroke = Stroke(width = w * 0.115f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            "mic" -> {
                drawRoundRect(tint, Offset(w * 0.34f, h * 0.12f), Size(w * 0.32f, h * 0.46f), CornerRadius(w * 0.16f, w * 0.16f), style = stroke)
                drawArc(tint, 15f, 150f, false, Offset(w * 0.22f, h * 0.34f), Size(w * 0.56f, h * 0.42f), style = stroke)
                drawLine(tint, Offset(w * 0.5f, h * 0.76f), Offset(w * 0.5f, h * 0.90f), stroke.width)
                drawLine(tint, Offset(w * 0.30f, h * 0.90f), Offset(w * 0.70f, h * 0.90f), stroke.width)
            }
            "scan" -> {
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.18f), Size(w * 0.72f, h * 0.64f), CornerRadius(w * 0.12f, w * 0.12f), style = stroke)
                drawLine(tint, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.78f, h * 0.50f), stroke.width)
            }
            "paste" -> {
                drawRoundRect(tint, Offset(w * 0.20f, h * 0.22f), Size(w * 0.60f, h * 0.66f), CornerRadius(w * 0.10f, w * 0.10f), style = stroke)
                drawRoundRect(tint, Offset(w * 0.34f, h * 0.08f), Size(w * 0.32f, h * 0.18f), CornerRadius(w * 0.06f, w * 0.06f), style = stroke)
            }
            "keyboard" -> {
                drawRoundRect(tint, Offset(w * 0.10f, h * 0.24f), Size(w * 0.80f, h * 0.52f), CornerRadius(w * 0.10f, w * 0.10f), style = stroke)
                for (r in 0..1) for (c in 0..2) drawCircle(tint, w * 0.055f, Offset(w * (0.28f + c * 0.22f), h * (0.42f + r * 0.18f)))
            }
            "send" -> drawPath(Path().apply { moveTo(w * 0.16f, h * 0.20f); lineTo(w * 0.88f, h * 0.50f); lineTo(w * 0.16f, h * 0.80f); lineTo(w * 0.30f, h * 0.50f); close() }, tint, style = stroke)
            "copy" -> {
                drawRoundRect(tint, Offset(w * 0.32f, h * 0.28f), Size(w * 0.52f, h * 0.56f), CornerRadius(w * 0.08f, w * 0.08f), style = stroke)
                drawRoundRect(tint, Offset(w * 0.16f, h * 0.14f), Size(w * 0.52f, h * 0.56f), CornerRadius(w * 0.08f, w * 0.08f), style = stroke)
            }
            "share" -> {
                val p1 = Offset(w * 0.74f, h * 0.22f); val p2 = Offset(w * 0.26f, h * 0.50f); val p3 = Offset(w * 0.74f, h * 0.78f)
                drawLine(tint, p2, p1, stroke.width); drawLine(tint, p2, p3, stroke.width)
                drawCircle(tint, w * 0.11f, p1); drawCircle(tint, w * 0.11f, p2); drawCircle(tint, w * 0.11f, p3)
            }
            "download" -> {
                drawLine(tint, Offset(w * 0.5f, h * 0.16f), Offset(w * 0.5f, h * 0.66f), stroke.width)
                drawPath(Path().apply { moveTo(w * 0.28f, h * 0.48f); lineTo(w * 0.50f, h * 0.70f); lineTo(w * 0.72f, h * 0.48f) }, tint, style = stroke)
                drawLine(tint, Offset(w * 0.20f, h * 0.86f), Offset(w * 0.80f, h * 0.86f), stroke.width)
            }
            "cam" -> {
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.26f), Size(w * 0.72f, h * 0.54f), CornerRadius(w * 0.12f, w * 0.12f), style = stroke)
                drawCircle(tint, w * 0.16f, Offset(w * 0.5f, h * 0.53f), style = stroke)
            }
            "file" -> {
                drawRoundRect(tint, Offset(w * 0.20f, h * 0.14f), Size(w * 0.60f, h * 0.72f), CornerRadius(w * 0.08f, w * 0.08f), style = stroke)
                drawLine(tint, Offset(w * 0.34f, h * 0.42f), Offset(w * 0.66f, h * 0.42f), stroke.width)
                drawLine(tint, Offset(w * 0.34f, h * 0.60f), Offset(w * 0.58f, h * 0.60f), stroke.width)
            }
            "text" -> {
                drawRoundRect(tint, Offset(w * 0.14f, h * 0.18f), Size(w * 0.72f, h * 0.50f), CornerRadius(w * 0.14f, w * 0.14f), style = stroke)
                drawPath(Path().apply { moveTo(w * 0.32f, h * 0.68f); lineTo(w * 0.24f, h * 0.88f); lineTo(w * 0.50f, h * 0.68f) }, tint, style = stroke)
            }
            else -> {
                drawArc(tint, 300f, 300f, false, Offset(w * 0.20f, h * 0.20f), Size(w * 0.60f, h * 0.60f), style = stroke)
                drawLine(tint, Offset(w * 0.5f, h * 0.12f), Offset(w * 0.5f, h * 0.48f), stroke.width)
            }
        }
    }
}

@Composable
private fun IconOnlyButton(
    iconKind: String, contentDesc: String, accent: Color, active: Boolean = false,
    onClick: () -> Unit, modifier: Modifier = Modifier
) {
    val bgColor = if (active) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f)
    Surface(
        modifier = modifier.height(44.dp).clip(RoundedCornerShape(14.dp)).semantics { contentDescription = contentDesc }.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp), color = bgColor,
        border = BorderStroke(1.dp, if (active) accent.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.14f))
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            AltronIconGlyph(kind = iconKind, tint = if (active) Color.White else accent, modifier = Modifier.size(16.dp))
            Text(text = contentDesc.uppercase(), color = Color(0xFFD6DCE8), fontSize = 7.sp, lineHeight = 8.sp, maxLines = 1, fontFamily = FontFamily.Monospace)
        }
    }
}

// घोस्ट प्लान (Ghost Chat Pane): पारदर्शी/हल्का ग्लास ओवरले, बिना भारी सॉलिड बॉक्स के
@Composable
private fun HackStackOverlay(
    messages: List<AltronMessageLine>, textColor: Color, accentColor: Color,
    onPasteIntoInput: (String) -> Unit, modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val ghostStyle = TextStyle(
        color = textColor.copy(alpha = 0.86f), fontSize = 11.sp, lineHeight = 14.5.sp,
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium,
        shadow = Shadow(Color.Black.copy(alpha = 0.92f), Offset(0f, 1f), 4f)
    )
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).verticalScroll(scrollState), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                messages.forEach { item ->
                    val rawText = AltronRawCodeActions.sanitizeRawCode(item.text)
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.03f))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(text = rawText, style = ghostStyle)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconOnlyButton("copy", "Copy", accentColor, onClick = { AltronRawCodeActions.copyRaw(context, rawText) }, modifier = Modifier.weight(1f))
                            IconOnlyButton("share", "Share", accentColor, onClick = { AltronRawCodeActions.shareRaw(context, rawText) }, modifier = Modifier.weight(1f))
                            IconOnlyButton("download", "Save", accentColor, onClick = { AltronRawCodeActions.downloadRaw(context, rawText, item.suggestedExtension) }, modifier = Modifier.weight(1f))
                            IconOnlyButton("paste", "Use", textColor, onClick = { onPasteIntoInput(rawText) }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
@Composable
fun AltronParticleScreen(
    modifier: Modifier = Modifier,
    onScanImageUri: ((Uri, String) -> Unit)? = null,
    onMicClick: (() -> Unit)? = null,
    onRestClick: (() -> Unit)? = null,
    onSendPrompt: ((String) -> Unit)? = null,
    onVoicePackChanged: ((AltronUiVoicePack) -> Unit)? = null
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val uiState by AltronBrandBridge.uiState.collectAsState()
    val config = uiState.config

    LaunchedEffect(Unit) { AltronBrandBridge.attachContextAndRestore(context) }
    LaunchedEffect(uiState.voicePack) { onVoicePackChanged?.invoke(uiState.voicePack) }

    val fieldPool = remember(config.mainParticleCount, config.fogParticleCount, config.microFogCount) {
        createGalaxyFieldPool(config.mainParticleCount, config.fogParticleCount, config.microFogCount)
    }
    val entryAnim = remember { Animatable(0f) }
    val scatterAnim = remember { Animatable(0f) }
    var continuousSpin by remember { mutableFloatStateOf(0f) }
    var yawRad by remember { mutableFloatStateOf(0f) }
    var pitchRad by remember { mutableFloatStateOf(0f) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var timeSec by remember { mutableFloatStateOf(0f) }
    var micActive by remember { mutableStateOf(false) }
    var showLogStack by remember { mutableStateOf(false) }
    var showToolRow by remember { mutableStateOf(false) }
    var promptInput by remember { mutableStateOf("") }

    fun submitManualMessage() {
        val trimmed = promptInput.trim()
        if (trimmed.isNotEmpty()) {
            AltronBrandBridge.pushMessage(trimmed, isCodeBlock = true, extension = "kt", role = "USER", context = context)
            showLogStack = true; onSendPrompt?.invoke(trimmed); promptInput = ""
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        AltronBrandBridge.setScanningState(false, if (uri != null) "FILE_LOADED" else "FILE_CANCELLED")
        uri?.let { AltronBrandBridge.pushMessage("> SCAN: FILE ATTACHED", extension = "txt", context = context); onScanImageUri?.invoke(it, "FILE") }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        AltronBrandBridge.setScanningState(false, if (bmp != null) "CAM_CAPTURED" else "CAM_CANCELLED")
        if (bmp != null) AltronBrandBridge.pushMessage("> SCAN: CAMERA FRAME READY", extension = "txt", context = context)
    }

    LaunchedEffect(config.entryDurationMs) { entryAnim.snapTo(0f); entryAnim.animateTo(1f, tween(config.entryDurationMs, easing = FastOutSlowInEasing)) }
    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                    timeSec += dt
                    val cfg = AltronBrandBridge.uiState.value.config
                    val voice = AltronBrandBridge.uiState.value.voiceLevel
                    continuousSpin += dt * (cfg.baseSpinSpeed + voice * 0.42f) * (if (cfg.clockwiseSpin) 1f else -1f)
                }
                lastNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scope.launch { scatterAnim.animateTo(1f, tween(340)); scatterAnim.animateTo(0f, tween(920)) } }) }
            .pointerInput(Unit) { detectDragGestures { ch, d -> ch.consume(); yawRad += d.x * 0.0085f; pitchRad = (pitchRad + d.y * 0.0085f).coerceIn(-PI.toFloat(), PI.toFloat()) } }
            .pointerInput(config.minZoom, config.maxZoom) { detectTransformGestures { _, pan, zoom, _ -> zoomScale = (zoomScale * zoom).coerceIn(config.minZoom, config.maxZoom); panOffset += pan } }
    ) {
        GalaxyCanvasLayer(fieldPool, config, entryAnim.value, continuousSpin, yawRad, pitchRad, scatterAnim.value, zoomScale, panOffset, uiState.voiceLevel, timeSec, Modifier.fillMaxSize())

        Text(
            text = if (micActive) "MIC ON: LISTENING" else uiState.statusBanner,
            color = Color(0xFFEAE4F8).copy(alpha = 0.94f), fontSize = 15.sp, letterSpacing = 2.sp,
            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 24.dp)
        )

        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (showLogStack) {
                HackStackOverlay(uiState.messages, config.hackTextColor, config.sparkColor, { promptInput = it; focusRequester.requestFocus(); keyboardController?.show() }, Modifier.heightIn(max = 200.dp))
            }

            if (showToolRow) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconOnlyButton("text", "Chat", config.sparkColor, showLogStack, { showLogStack = true; focusRequester.requestFocus(); keyboardController?.show() }, Modifier.weight(1f))
                    IconOnlyButton("paste", "Paste", config.particleColor, false, {
                        val clip = AltronRawCodeActions.readClipboard(context)
                        if (clip.isNotBlank()) { promptInput = clip; showLogStack = true; AltronBrandBridge.pushMessage(clip, true, "kt", "USER", context) }
                        else Toast.makeText(context, "Clipboard empty", Toast.LENGTH_SHORT).show()
                    }, Modifier.weight(1f))
                    IconOnlyButton("cam", "Cam", config.sparkColor, uiState.isScanning, { AltronBrandBridge.setScanningState(true, "OPEN_CAM"); cameraLauncher.launch(null) }, Modifier.weight(1f))
                    IconOnlyButton("file", "File", config.particleColor, uiState.isScanning, { AltronBrandBridge.setScanningState(true, "OPEN_FILE"); galleryLauncher.launch("*/*") }, Modifier.weight(1f))
                    IconOnlyButton("keyboard", "Logs", config.sparkColor, showLogStack, { showLogStack = !showLogStack }, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.04f)).border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (promptInput.isEmpty()) Text("Type message...", color = Color(0xFF9AA3B8), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        BasicTextField(value = promptInput, onValueChange = { promptInput = it }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { submitManualMessage() }), textStyle = TextStyle(color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace), cursorBrush = SolidColor(config.sparkColor), modifier = Modifier.fillMaxWidth().focusRequester(focusRequester))
                    }
                    IconOnlyButton("send", "Send", config.particleColor, false, { submitManualMessage() }, Modifier.width(64.dp))
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(16.dp)).clickable {
                        micActive = !micActive
                        if (onMicClick != null) onMicClick() else {
                            AltronBrandBridge.updateVoiceLevel(if (micActive) 0.72f else 0f)
                            AltronBrandBridge.setStatusBanner(if (micActive) "MIC ON: LISTENING" else "${uiState.activeBrainId}: STANDBY")
                            AltronBrandBridge.pushMessage(if (micActive) "> MIC: LISTENING" else "> MIC: STANDBY", extension = "log", context = context)
                        }
                    },
                    shape = RoundedCornerShape(16.dp), color = if (micActive) Color(0xFF283552) else Color(0xFF1F242D), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                ) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        AltronIconGlyph("mic", Color.White, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("MIC", color = Color.White, fontSize = 13.sp, letterSpacing = 1.2.sp, fontFamily = FontFamily.Monospace)
                    }
                }

                Surface(
                    modifier = Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(16.dp)).clickable {
                        AltronBrandBridge.setScanningState(true, "SCAN_ACTIVE")
                        showLogStack = true
                        galleryLauncher.launch("*/*")
                    },
                    shape = RoundedCornerShape(16.dp), color = Color(0xFF182234), border = BorderStroke(1.dp, Color(0xFF80D8FF).copy(alpha = 0.45f))
                ) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        AltronIconGlyph("scan", Color(0xFF9BE7FF), Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("SCAN", color = Color.White, fontSize = 13.sp, letterSpacing = 1.2.sp, fontFamily = FontFamily.Monospace)
                    }
                }

                Surface(
                    modifier = Modifier.width(50.dp).height(54.dp).clip(RoundedCornerShape(16.dp)).clickable { showToolRow = !showToolRow },
                    shape = RoundedCornerShape(16.dp), color = if (showToolRow) Color(0xFF2A223D) else Color(0xFF161920), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                ) { Box(contentAlignment = Alignment.Center) { AltronIconGlyph("keyboard", Color(0xFF9BE7FF), Modifier.size(18.dp)) } }

                Surface(
                    modifier = Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(16.dp)).clickable {
                        micActive = false; showLogStack = false; showToolRow = false; keyboardController?.hide()
                        AltronBrandBridge.screenEngine.value?.stopSpeaking()
                        if (onRestClick != null) onRestClick() else {
                            AltronBrandBridge.updateVoiceLevel(0f); AltronBrandBridge.setScanningState(false, "")
                            AltronBrandBridge.setStatusBanner("${uiState.activeBrainId}: STANDBY")
                            AltronBrandBridge.pushMessage("> MODE: RESTING", extension = "log", context = context)
                        }
                    },
                    shape = RoundedCornerShape(16.dp), color = Color(0xFF1F242D), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                ) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        AltronIconGlyph("rest", Color.White, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("REST", color = Color.White, fontSize = 13.sp, letterSpacing = 1.2.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

object AltronBrainConnector {
    fun bindBrainAndVoice(profile: AltronBrainProfile, context: Context? = null) {
        AltronBrandBridge.applyFullBrandConfig(profile.visual); AltronBrandBridge.applyVoicePack(profile.voicePack, context)
        AltronBrandBridge.setStatusBanner("${profile.brainId}: ${profile.mode.uppercase()}")
        AltronBrandBridge.pushMessage("> BRAIN_LINK: ${profile.brainId} | VOICE: ${profile.voicePack.packId} (${profile.voicePack.engineMode.name})", role = "SYS", extension = "log", context = context)
    }

    fun bindBrand(brandId: String, particleColor: Color? = null, sparkColor: Color? = null, hackTextColor: Color? = null, fogCoreColor: Color? = null, fogMidColor: Color? = null, fogAmberColor: Color? = null, fogEdgeColor: Color? = null, clockwiseSpin: Boolean? = null, mainParticleCount: Int? = null, fogParticleCount: Int? = null, microFogCount: Int? = null, voicePack: AltronUiVoicePack? = null, context: Context? = null) {
        AltronBrandBridge.updateBrandConfig { cur ->
            cur.copy(brandId = brandId, particleColor = particleColor ?: cur.particleColor, sparkColor = sparkColor ?: cur.sparkColor, webLineColor = particleColor ?: cur.webLineColor, hackTextColor = hackTextColor ?: cur.hackTextColor, fogVioletColor = fogCoreColor ?: cur.fogVioletColor, fogBlueColor = fogMidColor ?: cur.fogBlueColor, fogCyanColor = fogAmberColor ?: cur.fogCyanColor, fogEdgeColor = fogEdgeColor ?: cur.fogEdgeColor, clockwiseSpin = clockwiseSpin ?: cur.clockwiseSpin, mainParticleCount = mainParticleCount ?: cur.mainParticleCount, fogParticleCount = fogParticleCount ?: cur.fogParticleCount, microFogCount = microFogCount ?: cur.microFogCount)
        }
        voicePack?.let { AltronBrandBridge.applyVoicePack(it, context) }
        AltronBrandBridge.pushMessage("> BRAND_SYNC: $brandId ACTIVE", role = "SYS", extension = "kt", context = context)
    }

    fun applyBrainTheme(packet: AltronBrainThemePacket, context: Context? = null) {
        val modeParticle = when (packet.mode.uppercase()) { "ALERT" -> Color(0xFFFF6D00); "THINKING" -> Color(0xFFFFEA70); "LISTENING" -> Color(0xFF9BE7FF); "REST" -> Color(0xFFB0BEC5); else -> Color(0xFF9BE7FF) }
        AltronBrandBridge.updateBrandConfig { cur ->
            cur.copy(brandId = packet.brandId, particleColor = packet.particleColorHex?.let(::Color) ?: modeParticle, sparkColor = packet.sparkColorHex?.let(::Color) ?: cur.sparkColor, webLineColor = packet.webLineColorHex?.let(::Color) ?: cur.webLineColor, hackTextColor = packet.hackTextColorHex?.let(::Color) ?: cur.hackTextColor, fogVioletColor = packet.fogVioletHex?.let(::Color) ?: cur.fogVioletColor, fogBlueColor = packet.fogBlueHex?.let(::Color) ?: cur.fogBlueColor, fogCyanColor = packet.fogCyanHex?.let(::Color) ?: cur.fogCyanColor, fogAmberColor = packet.fogAmberHex?.let(::Color) ?: cur.fogAmberColor, fogEdgeColor = packet.fogEdgeHex?.let(::Color) ?: cur.fogEdgeColor, clockwiseSpin = packet.clockwiseSpin ?: cur.clockwiseSpin, mainParticleCount = packet.mainParticleCount ?: cur.mainParticleCount, fogParticleCount = packet.fogParticleCount ?: cur.fogParticleCount, microFogCount = packet.microFogCount ?: cur.microFogCount)
        }
        packet.voicePack?.let { AltronBrandBridge.applyVoicePack(it, context) }
        AltronBrandBridge.setStatusBanner("${packet.brandId}: ${packet.mode.uppercase()}")
        packet.voiceAmplitude?.let { AltronBrandBridge.updateVoiceLevel(it) }
        AltronBrandBridge.pushMessage("> BRAIN_AUTO_UI: ${packet.brandId} [${packet.mode.uppercase()}]", role = "SYS", extension = "log", context = context)
    }

    fun parseBrainTagsAndEmit(rawReply: String, isCode: Boolean = false, extension: String = "kt", voiceAmplitude: Float? = null, speakViaPack: Boolean = false, context: Context? = null) {
        Regex("\\[THEME:([A-Z_]+)\\]").find(rawReply)?.let { m -> applyBrainTheme(AltronBrainThemePacket(AltronBrandBridge.uiState.value.activeBrainId, m.groupValues[1], voiceAmplitude = voiceAmplitude), context) }
        Regex("\\[VOICE:([^,]+),([0-9.]+),([0-9.]+)\\]").find(rawReply)?.let { m ->
            val cur = AltronBrandBridge.uiState.value.voicePack
            AltronBrandBridge.applyVoicePack(cur.copy(languageTag = m.groupValues[1].trim(), pitch = m.groupValues[2].toFloatOrNull() ?: cur.pitch, speechRate = m.groupValues[3].toFloatOrNull() ?: cur.speechRate), context)
        }
        val clean = rawReply.replace(Regex("\\[(THEME|VOICE):[^\\]]+\\]"), "").trim()
        if (clean.isNotEmpty()) {
            AltronBrandBridge.pushMessage(clean, isCode, extension, "AI", context)
            if (speakViaPack) AltronBrandBridge.screenEngine.value?.speak(clean, AltronBrandBridge.uiState.value.voicePack) { AltronBrandBridge.updateVoiceLevel(it) }
        }
    }
}
