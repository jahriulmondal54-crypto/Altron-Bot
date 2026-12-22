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

enum class AltronVoiceEngineMode {
    SYSTEM_TTS,
    AI_VOICE_FILE,
    STREAM_BRIDGE
}

data class AltronVoicePack(
    val packId: String = "ALTRON_AI_VOICE_V1",
    val providerId: String = "altron_voice_pack_file",
    val modelAssetPath: String = "voices/altron_ai_pack.bin",
    val speakerId: String = "altron_core_male",
    val engineMode: AltronVoiceEngineMode = AltronVoiceEngineMode.AI_VOICE_FILE,
    val languageTag: String = "hi-IN",
    val pitch: Float = 1.0f,
    val speechRate: Float = 1.0f,
    val voiceNameHint: String = "",
    val reactiveGain: Float = 1.0f
)

interface AltronAiVoiceEngine {
    fun onVoicePackBound(pack: AltronVoicePack)
    fun speak(text: String, pack: AltronVoicePack, onAmplitude: ((Float) -> Unit)? = null)
    fun stopSpeaking()
}

object AltronVoicePackRegistry {
    private val _activeEngine = MutableStateFlow<AltronAiVoiceEngine?>(null)
    val activeEngine: StateFlow<AltronAiVoiceEngine?> = _activeEngine.asStateFlow()

    fun registerEngine(engine: AltronAiVoiceEngine, pack: AltronVoicePack? = null, context: Context? = null) {
        _activeEngine.value = engine
        pack?.let {
            AltronBrandBridge.applyVoicePack(it, context)
            engine.onVoicePackBound(it)
        }
    }

    fun speakWithActivePack(text: String, onAmplitude: ((Float) -> Unit)? = null) {
        val pack = AltronBrandBridge.uiState.value.voicePack
        _activeEngine.value?.speak(text, pack, onAmplitude)
    }
}

data class AltronVisualConfig(
    val brandId: String = "ALTRON_CORE",
    val particleColor: Color = Color(0xFFFFD54F),
    val sparkColor: Color = Color(0xFFFFA726),
    val webLineColor: Color = Color(0xFFFFCA28),
    val hackTextColor: Color = Color(0xFFFF5252),
    val fogVioletColor: Color = Color(0xFF4A1C88),
    val fogBlueColor: Color = Color(0xFF143A82),
    val fogCyanColor: Color = Color(0xFF125B73),
    val fogAmberColor: Color = Color(0xFF6B2D0B),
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
    val voicePack: AltronVoicePack = AltronVoicePack(),
    val keepPastMemory: Boolean = true
)

data class AltronMessageLine(
    val id: String,
    val text: String,
    val role: String = "SYS",
    val brainId: String = "ALTRON_BRAIN_V1",
    val isCodeBlock: Boolean = false,
    val suggestedExtension: String = "kt"
)

data class AltronUiState(
    val config: AltronVisualConfig = AltronVisualConfig(),
    val voicePack: AltronVoicePack = AltronVoicePack(),
    val activeBrainId: String = "ALTRON_BRAIN_V1",
    val messages: List<AltronMessageLine> = listOf(
        AltronMessageLine("1", "> SYS: ALTRON_CORE ONLINE", role = "SYS", suggestedExtension = "log"),
        AltronMessageLine("2", "> SYNC: 2000M / 2000F / 1000µF READY", role = "SYS", suggestedExtension = "log"),
        AltronMessageLine("3", "> MEMORY: PERSISTENT THREAD ACTIVE", role = "SYS", suggestedExtension = "log")
    ),
    val memoryArchive: List<AltronMessageLine> = emptyList(),
    val statusBanner: String = "ALTRON: STANDBY",
    val voiceLevel: Float = 0f,
    val isScanning: Boolean = false,
    val lastScanResult: String = ""
)

data class AltronBrainThemePacket(
    val brandId: String,
    val mode: String = "STANDBY",
    val particleColorHex: Long? = null,
    val sparkColorHex: Long? = null,
    val webLineColorHex: Long? = null,
    val hackTextColorHex: Long? = null,
    val fogVioletHex: Long? = null,
    val fogBlueHex: Long? = null,
    val fogCyanHex: Long? = null,
    val fogAmberHex: Long? = null,
    val fogEdgeHex: Long? = null,
    val clockwiseSpin: Boolean? = null,
    val mainParticleCount: Int? = null,
    val fogParticleCount: Int? = null,
    val microFogCount: Int? = null,
    val voiceAmplitude: Float? = null,
    val voicePack: AltronVoicePack? = null
)

object AltronBrandBridge {
    private const val PREFS_NAME = "altron_brain_memory_prefs"
    private const val KEY_MEMORY_JSON = "memory_json_v1"
    private const val KEY_BRAIN_ID = "active_brain_id"
    private const val KEY_VOICE_PACK = "voice_pack_json"

    private val _uiState = MutableStateFlow(AltronUiState())
    val uiState: StateFlow<AltronUiState> = _uiState.asStateFlow()

    private val _voicePackFlow = MutableStateFlow(AltronVoicePack())
    val voicePackFlow: StateFlow<AltronVoicePack> = _voicePackFlow.asStateFlow()

    fun attachContextAndRestore(context: Context) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedBrain = prefs.getString(KEY_BRAIN_ID, null)
            val voiceJson = prefs.getString(KEY_VOICE_PACK, null)
            val memJson = prefs.getString(KEY_MEMORY_JSON, null)

            val restoredVoice = voiceJson?.let { raw ->
                runCatching {
                    val o = JSONObject(raw)
                    val modeName = o.optString("engineMode", AltronVoiceEngineMode.AI_VOICE_FILE.name)
                    val mode = runCatching { AltronVoiceEngineMode.valueOf(modeName) }
                        .getOrDefault(AltronVoiceEngineMode.AI_VOICE_FILE)
                    AltronVoicePack(
                        packId = o.optString("packId", "ALTRON_AI_VOICE_V1"),
                        providerId = o.optString("providerId", "altron_voice_pack_file"),
                        modelAssetPath = o.optString("modelAssetPath", "voices/altron_ai_pack.bin"),
                        speakerId = o.optString("speakerId", "altron_core_male"),
                        engineMode = mode,
                        languageTag = o.optString("languageTag", "hi-IN"),
                        pitch = o.optDouble("pitch", 1.0).toFloat(),
                        speechRate = o.optDouble("speechRate", 1.0).toFloat(),
                        voiceNameHint = o.optString("voiceNameHint", ""),
                        reactiveGain = o.optDouble("reactiveGain", 1.0).toFloat()
                    )
                }.getOrNull()
            }

            val restoredArchive = memJson?.let { raw ->
                runCatching {
                    val arr = JSONArray(raw)
                    buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            add(
                                AltronMessageLine(
                                    id = o.optString("id", "m_$i"),
                                    text = o.optString("text", ""),
                                    role = o.optString("role", "SYS"),
                                    brainId = o.optString("brainId", "ALTRON_BRAIN_V1"),
                                    isCodeBlock = o.optBoolean("isCodeBlock", false),
                                    suggestedExtension = o.optString("ext", "kt")
                                )
                            )
                        }
                    }
                }.getOrNull()
            }.orEmpty()

            if (restoredVoice != null) _voicePackFlow.value = restoredVoice

            _uiState.update { state ->
                val merged = if (restoredArchive.isNotEmpty()) {
                    (restoredArchive + state.messages).distinctBy { it.id }.takeLast(6)
                } else {
                    state.messages
                }
                state.copy(
                    activeBrainId = savedBrain ?: state.activeBrainId,
                    voicePack = restoredVoice ?: state.voicePack,
                    memoryArchive = if (restoredArchive.isNotEmpty()) restoredArchive else state.memoryArchive,
                    messages = merged
                )
            }
        } catch (_: Exception) {
        }
    }

    fun persistMemory(context: Context) {
        try {
            val state = _uiState.value
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val arr = JSONArray()
            for (m in state.memoryArchive.takeLast(100)) {
                arr.put(
                    JSONObject().apply {
                        put("id", m.id)
                        put("text", m.text)
                        put("role", m.role)
                        put("brainId", m.brainId)
                        put("isCodeBlock", m.isCodeBlock)
                        put("ext", m.suggestedExtension)
                    }
                )
            }
            val vp = state.voicePack
            val vpJson = JSONObject().apply {
                put("packId", vp.packId)
                put("providerId", vp.providerId)
                put("modelAssetPath", vp.modelAssetPath)
                put("speakerId", vp.speakerId)
                put("engineMode", vp.engineMode.name)
                put("languageTag", vp.languageTag)
                put("pitch", vp.pitch)
                put("speechRate", vp.speechRate)
                put("voiceNameHint", vp.voiceNameHint)
                put("reactiveGain", vp.reactiveGain)
            }
            prefs.edit()
                .putString(KEY_MEMORY_JSON, arr.toString())
                .putString(KEY_BRAIN_ID, state.activeBrainId)
                .putString(KEY_VOICE_PACK, vpJson.toString())
                .apply()
        } catch (_: Exception) {
        }
    }

    fun updateBrandConfig(transform: (AltronVisualConfig) -> AltronVisualConfig) {
        _uiState.update { state ->
            val updated = transform(state.config)
            state.copy(config = updated, activeBrainId = updated.brandId)
        }
    }

    fun applyFullBrandConfig(newConfig: AltronVisualConfig) {
        _uiState.update { it.copy(config = newConfig, activeBrainId = newConfig.brandId) }
    }

    fun applyVoicePack(pack: AltronVoicePack, context: Context? = null) {
        _voicePackFlow.value = pack
        _uiState.update { it.copy(voicePack = pack) }
        AltronVoicePackRegistry.activeEngine.value?.onVoicePackBound(pack)
        context?.let { persistMemory(it) }
    }

    fun setStatusBanner(status: String) {
        _uiState.update { it.copy(statusBanner = status) }
    }

    fun updateVoiceLevel(level: Float) {
        val gain = _uiState.value.voicePack.reactiveGain.coerceIn(0.2f, 2.5f)
        _uiState.update { it.copy(voiceLevel = (level * gain).coerceIn(0f, 1f)) }
    }

    fun pushMessage(
        text: String,
        isCodeBlock: Boolean = false,
        extension: String = "kt",
        role: String = "SYS",
        context: Context? = null
    ) {
        val cleanText = text.replace("\r\n", "\n")
        val brainId = _uiState.value.activeBrainId
        val newItem = AltronMessageLine(
            id = "${System.currentTimeMillis()}_${Random.nextInt(1000)}",
            text = cleanText,
            role = role,
            brainId = brainId,
            isCodeBlock = isCodeBlock,
            suggestedExtension = extension
        )
        _uiState.update { state ->
            val archive = (state.memoryArchive + newItem).takeLast(100)
            val visible = (state.messages + newItem).takeLast(6)
            state.copy(messages = visible, memoryArchive = archive)
        }
        context?.let { persistMemory(it) }
    }

    fun buildMemoryContextPrompt(maxLines: Int = 14): String {
        val items = _uiState.value.memoryArchive.takeLast(maxLines)
        if (items.isEmpty()) return ""
        return items.joinToString("\n") { "[${it.role}/${it.brainId}] ${it.text}" }
    }

    fun setScanningState(scanning: Boolean, result: String = "") {
        _uiState.update { it.copy(isScanning = scanning, lastScanResult = result) }
    }
}

object AltronRawCodeActions {

    fun sanitizeRawCode(input: String): String {
        return input
            .replace("\r\n", "\n")
            .replace("\u201C", "\"")
            .replace("\u201D", "\"")
            .replace("\u2018", "'")
            .replace("\u2019", "'")
            .replace(Regex("\u001B\\[[;\\d]*m"), "")
    }

    fun copyRaw(context: Context, text: String) {
        val clean = sanitizeRawCode(text)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("AltronRawCode", clean))
        Toast.makeText(context, "Copied (Raw Code)", Toast.LENGTH_SHORT).show()
    }

    fun readClipboard(context: Context): String {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return sanitizeRawCode(clip.getItemAt(0).coerceToText(context)?.toString().orEmpty())
    }

    fun shareRaw(context: Context, text: String) {
        val clean = sanitizeRawCode(text)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, clean)
        }
        context.startActivity(Intent.createChooser(intent, "Share Code"))
    }

    fun downloadRaw(context: Context, text: String, extension: String = "kt") {
        val clean = sanitizeRawCode(text)
        val fileName = "altron_code_${System.currentTimeMillis()}.$extension"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri: Uri? = context.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    values
                )
                uri?.let {
                    context.contentResolver.openOutputStream(it)?.use { out ->
                        out.write(clean.toByteArray(Charsets.UTF_8))
                    }
                    Toast.makeText(context, "Saved: Downloads/$fileName", Toast.LENGTH_SHORT).show()
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    out.write(clean.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Saved: ${file.name}", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
private enum class ParticleTier {
    MAIN_CORE,
    FOG_CLOUD,
    MICRO_FOG
}

private data class GalaxyParticle3D(
    val x: Float,
    val y: Float,
    val z: Float,
    val speedFactor: Float,
    val baseSize: Float,
    val pulsePhase: Float,
    val sparkBias: Float,
    val fogBand: Int,
    val tier: ParticleTier,
    val scatterDir: Offset
)

private data class GalaxyFieldPool(
    val mainParticles: List<GalaxyParticle3D>,
    val fogParticles: List<GalaxyParticle3D>,
    val microFogParticles: List<GalaxyParticle3D>
)

private fun createGalaxyFieldPool(
    mainCount: Int,
    fogCount: Int,
    microCount: Int
): GalaxyFieldPool {
    fun buildTier(count: Int, tier: ParticleTier, seedOffset: Int): List<GalaxyParticle3D> {
        val safeCount = count.coerceIn(0, 3000)
        val random = Random(20261222 + seedOffset)
        return List(safeCount) { index ->
            val arm = index % 4
            val r = sqrt(random.nextFloat()).coerceIn(0.03f, 1.0f)
            val theta = (arm * (PI.toFloat() / 2f)) + r * 3.75f + (random.nextFloat() - 0.5f) * 0.80f
            val thickness = (random.nextFloat() - 0.5f) * (0.52f * (1f - r * 0.50f) + 0.08f)

            val scatterAngle = random.nextFloat() * 2f * PI.toFloat()
            val scatterMag = 0.85f + random.nextFloat() * 1.45f

            val size = when (tier) {
                ParticleTier.MAIN_CORE -> 1.3f + random.nextFloat() * 2.3f
                ParticleTier.FOG_CLOUD -> 4.2f + random.nextFloat() * 6.4f
                ParticleTier.MICRO_FOG -> 1.6f + random.nextFloat() * 2.4f
            }

            GalaxyParticle3D(
                x = cos(theta) * r,
                y = thickness,
                z = sin(theta) * r,
                speedFactor = 0.97f + random.nextFloat() * 0.06f,
                baseSize = size,
                pulsePhase = random.nextFloat() * 2f * PI.toFloat(),
                sparkBias = random.nextFloat(),
                fogBand = index % 4,
                tier = tier,
                scatterDir = Offset(cos(scatterAngle) * scatterMag, sin(scatterAngle) * scatterMag)
            )
        }
    }

    return GalaxyFieldPool(
        mainParticles = buildTier(mainCount, ParticleTier.MAIN_CORE, 11),
        fogParticles = buildTier(fogCount, ParticleTier.FOG_CLOUD, 29),
        microFogParticles = buildTier(microCount, ParticleTier.MICRO_FOG, 73)
    )
}

private data class ProjectedParticle(
    val pos: Offset,
    val depthScale: Float,
    val particle: GalaxyParticle3D
)

@Composable
private fun GalaxyCanvasLayer(
    pool: GalaxyFieldPool,
    config: AltronVisualConfig,
    entryProgress: Float,
    continuousSpin: Float,
    yawRad: Float,
    pitchRad: Float,
    scatterProgress: Float,
    zoomScale: Float,
    panOffset: Offset,
    voiceLevel: Float,
    timeSec: Float,
    modifier: Modifier = Modifier
) {
    val dirSign = if (config.clockwiseSpin) 1f else -1f
    val totalYaw = continuousSpin + yawRad
    val totalPitch = pitchRad
    val fogSpinDeg = Math.toDegrees(totalYaw.toDouble()).toFloat()

    val sparkActive = config.enableSparkOnZoom && zoomScale >= config.sparkZoomThreshold
    val sparkStrength = if (sparkActive) {
        ((zoomScale - config.sparkZoomThreshold) / 0.85f).coerceIn(0.35f, 1.0f)
    } else {
        0.28f
    }

    Canvas(modifier = modifier.background(Color.Black)) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f) + panOffset
        val maxDim = max(size.width, size.height)
        val baseRadius = min(size.width, size.height) * 0.49f * zoomScale

        val joinFactor = FastOutSlowInEasing.transform(entryProgress.coerceIn(0f, 1f))
        val voicePulse = 1f + voiceLevel * 0.14f

        drawRect(color = Color.Black)

        rotate(degrees = fogSpinDeg, pivot = center) {
            val fogRadius = maxDim * 0.74f
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to config.fogVioletColor.copy(alpha = 0.50f * joinFactor),
                        0.36f to config.fogBlueColor.copy(alpha = 0.38f * joinFactor),
                        0.66f to config.fogCyanColor.copy(alpha = 0.22f * joinFactor),
                        1.0f to config.fogEdgeColor
                    ),
                    center = center,
                    radius = fogRadius
                ),
                radius = fogRadius,
                center = center
            )

            val amberLobe = Offset(center.x + baseRadius * 0.32f, center.y - baseRadius * 0.10f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(config.fogAmberColor.copy(alpha = 0.28f * joinFactor), Color.Transparent),
                    center = amberLobe,
                    radius = baseRadius * 0.76f
                ),
                radius = baseRadius * 0.76f,
                center = amberLobe,
                blendMode = BlendMode.Plus
            )
        }

        val cosY = cos(totalYaw)
        val sinY = sin(totalYaw)
        val cosP = cos(totalPitch)
        val sinP = sin(totalPitch)

        fun projectList(source: List<GalaxyParticle3D>, maxBudget: Int): List<ProjectedParticle> {
            if (source.isEmpty() || maxBudget <= 0) return emptyList()
            val step = max(1, source.size / maxBudget)
            val out = ArrayList<ProjectedParticle>(min(source.size, maxBudget))
            var idx = 0
            while (idx < source.size) {
                val p = source[idx]
                val deltaOrbit = totalYaw * (p.speedFactor - 1f)
                val cosO = cos(deltaOrbit)
                val sinO = sin(deltaOrbit)
                val x0 = p.x * cosO - p.z * sinO
                val z0 = p.x * sinO + p.z * cosO
                val y0 = p.y

                val x1 = x0 * cosY - z0 * sinY
                val z1 = x0 * sinY + z0 * cosY

                val y2 = y0 * cosP - z1 * sinP
                val z2 = y0 * sinP + z1 * cosP

                val persp = (1.45f / (1.45f + z2 * 0.55f)).coerceIn(0.45f, 1.95f)
                val scatterPx = scatterProgress * maxDim * 0.58f
                val targetPos = Offset(
                    x = center.x + x1 * baseRadius * voicePulse * persp + p.scatterDir.x * scatterPx,
                    y = center.y + y2 * baseRadius * voicePulse * persp + p.scatterDir.y * scatterPx
                )
                val startPos = Offset(
                    x = center.x + p.scatterDir.x * maxDim * 0.72f,
                    y = center.y + p.scatterDir.y * maxDim * 0.72f
                )
                val pos = Offset(
                    x = startPos.x + (targetPos.x - startPos.x) * joinFactor,
                    y = startPos.y + (targetPos.y - startPos.y) * joinFactor
                )
                out.add(ProjectedParticle(pos = pos, depthScale = persp, particle = p))
                idx += step
            }
            return out
        }

        val budget = config.maxRenderBudgetPerFrame.coerceIn(180, 1200)
        val fogProjected = projectList(pool.fogParticles, (budget * 0.34f).toInt())
        val microProjected = projectList(pool.microFogParticles, (budget * 0.26f).toInt())
        val mainProjected = projectList(pool.mainParticles, (budget * 0.40f).toInt())

        for (item in fogProjected) {
            val p = item.particle
            val blink = 0.58f + 0.42f * (0.5f + 0.5f * sin(timeSec * 2.1f + p.pulsePhase))
            val radius = (p.baseSize * item.depthScale * zoomScale.coerceIn(0.75f, 1.8f)).coerceAtLeast(3f)
            val fogCol = when (p.fogBand) {
                0 -> config.fogVioletColor
                1 -> config.fogBlueColor
                2 -> config.fogCyanColor
                else -> config.fogAmberColor
            }
            drawCircle(
                color = fogCol.copy(alpha = (0.14f * blink * joinFactor).coerceIn(0f, 0.26f)),
                radius = radius * 1.7f,
                center = item.pos,
                blendMode = BlendMode.Plus
            )
        }

        for (item in microProjected) {
            val p = item.particle
            val blink = 0.58f + 0.42f * (0.5f + 0.5f * sin(timeSec * 2.5f + p.pulsePhase))
            val radius = (p.baseSize * item.depthScale * zoomScale.coerceIn(0.75f, 1.8f)).coerceAtLeast(1.3f)
            val fogCol = when (p.fogBand) {
                0 -> config.fogVioletColor
                1 -> config.fogBlueColor
                2 -> config.fogCyanColor
                else -> config.fogAmberColor
            }
            drawCircle(
                color = fogCol.copy(alpha = (0.35f * blink * joinFactor).coerceIn(0f, 0.54f)),
                radius = radius * 1.5f,
                center = item.pos,
                blendMode = BlendMode.Plus
            )
        }

        val maxLinkDist = baseRadius * 0.19f
        val maxLinkDistSq = maxLinkDist * maxLinkDist
        for (i in mainProjected.indices) {
            val a = mainProjected[i]
            var linksDrawn = 0
            for (j in (i + 1) until mainProjected.size step 3) {
                if (linksDrawn >= 2) break
                val b = mainProjected[j]
                val dx = a.pos.x - b.pos.x
                val dy = a.pos.y - b.pos.y
                val distSq = dx * dx + dy * dy
                if (distSq < maxLinkDistSq) {
                    val dist = sqrt(distSq)
                    val proximity = 1f - (dist / max(1f, maxLinkDist))
                    val threadAlpha = (0.07f + proximity * 0.13f) * joinFactor * (1f - scatterProgress * 0.65f)
                    drawLine(
                        color = config.webLineColor.copy(alpha = threadAlpha.coerceIn(0f, 0.24f)),
                        start = a.pos,
                        end = b.pos,
                        strokeWidth = 0.75f
                    )
                    if ((i + j) % 8 == 0) {
                        val travel = ((timeSec * 1.35f * dirSign + i * 0.17f) % 1f + 1f) % 1f
                        val sparkPos = Offset(
                            x = a.pos.x + (b.pos.x - a.pos.x) * travel,
                            y = a.pos.y + (b.pos.y - a.pos.y) * travel
                        )
                        drawCircle(
                            color = config.sparkColor.copy(
                                alpha = (0.60f * sparkStrength * joinFactor).coerceIn(0f, 0.88f)
                            ),
                            radius = (1.8f + sparkStrength * 1.2f),
                            center = sparkPos,
                            blendMode = BlendMode.Plus
                        )
                    }
                    linksDrawn++
                }
            }
        }

        for (item in mainProjected) {
            val p = item.particle
            val blink = 0.60f + 0.40f * (0.5f + 0.5f * sin(timeSec * 2.3f + p.pulsePhase))
            val radius = (
                p.baseSize *
                    item.depthScale *
                    (0.84f + voiceLevel * 0.28f) *
                    zoomScale.coerceIn(0.75f, 1.9f)
                ).coerceAtLeast(1.1f)

            drawCircle(
                color = config.particleColor.copy(alpha = (0.22f * blink * joinFactor).coerceIn(0f, 0.45f)),
                radius = radius * 2.0f,
                center = item.pos,
                blendMode = BlendMode.Plus
            )
            val coreCol = if (p.sparkBias > 0.72f) config.sparkColor else config.particleColor
            drawCircle(
                color = coreCol.copy(alpha = (0.96f * blink * joinFactor).coerceIn(0f, 1f)),
                radius = radius,
                center = item.pos
            )
        }
    }
}
@Composable
private fun AltronIconGlyph(
    kind: String,
    tint: Color,
    modifier: Modifier = Modifier.size(18.dp)
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.115f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (kind) {
            "mic" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.34f, h * 0.12f),
                    size = Size(w * 0.32f, h * 0.46f),
                    cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
                    style = stroke
                )
                drawArc(
                    color = tint,
                    startAngle = 15f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(w * 0.22f, h * 0.34f),
                    size = Size(w * 0.56f, h * 0.42f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.5f, h * 0.76f), Offset(w * 0.5f, h * 0.90f), stroke.width)
                drawLine(tint, Offset(w * 0.30f, h * 0.90f), Offset(w * 0.70f, h * 0.90f), stroke.width)
            }
            "paste" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.20f, h * 0.22f),
                    size = Size(w * 0.60f, h * 0.66f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.34f, h * 0.08f),
                    size = Size(w * 0.32f, h * 0.18f),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
                    style = stroke
                )
            }
            "keyboard" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.10f, h * 0.24f),
                    size = Size(w * 0.80f, h * 0.52f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke
                )
                for (r in 0..1) {
                    for (c in 0..2) {
                        drawCircle(
                            color = tint,
                            radius = w * 0.055f,
                            center = Offset(w * (0.28f + c * 0.22f), h * (0.42f + r * 0.18f))
                        )
                    }
                }
            }
            "send" -> {
                val p = Path().apply {
                    moveTo(w * 0.16f, h * 0.20f)
                    lineTo(w * 0.88f, h * 0.50f)
                    lineTo(w * 0.16f, h * 0.80f)
                    lineTo(w * 0.30f, h * 0.50f)
                    close()
                }
                drawPath(p, color = tint, style = stroke)
            }
            "copy" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.32f, h * 0.28f),
                    size = Size(w * 0.52f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.16f, h * 0.14f),
                    size = Size(w * 0.52f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
            }
            "share" -> {
                val p1 = Offset(w * 0.74f, h * 0.22f)
                val p2 = Offset(w * 0.26f, h * 0.50f)
                val p3 = Offset(w * 0.74f, h * 0.78f)
                drawLine(tint, p2, p1, stroke.width)
                drawLine(tint, p2, p3, stroke.width)
                drawCircle(tint, w * 0.11f, p1)
                drawCircle(tint, w * 0.11f, p2)
                drawCircle(tint, w * 0.11f, p3)
            }
            "download" -> {
                drawLine(tint, Offset(w * 0.5f, h * 0.16f), Offset(w * 0.5f, h * 0.66f), stroke.width)
                val arrow = Path().apply {
                    moveTo(w * 0.28f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.70f)
                    lineTo(w * 0.72f, h * 0.48f)
                }
                drawPath(arrow, color = tint, style = stroke)
                drawLine(tint, Offset(w * 0.20f, h * 0.86f), Offset(w * 0.80f, h * 0.86f), stroke.width)
            }
            "cam" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.26f),
                    size = Size(w * 0.72f, h * 0.54f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                    style = stroke
                )
                drawCircle(tint, w * 0.16f, Offset(w * 0.5f, h * 0.53f), style = stroke)
            }
            "file" -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.20f, h * 0.14f),
                    size = Size(w * 0.60f, h * 0.72f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.34f, h * 0.42f), Offset(w * 0.66f, h * 0.42f), stroke.width)
                drawLine(tint, Offset(w * 0.34f, h * 0.60f), Offset(w * 0.58f, h * 0.60f), stroke.width)
            }
            "text" -> {
                drawLine(tint, Offset(w * 0.20f, h * 0.24f), Offset(w * 0.80f, h * 0.24f), stroke.width)
                drawLine(tint, Offset(w * 0.50f, h * 0.24f), Offset(w * 0.50f, h * 0.84f), stroke.width)
                drawLine(tint, Offset(w * 0.64f, h * 0.56f), Offset(w * 0.84f, h * 0.56f), stroke.width)
                drawLine(tint, Offset(w * 0.74f, h * 0.56f), Offset(w * 0.74f, h * 0.84f), stroke.width)
            }
            else -> {
                drawArc(
                    color = tint,
                    startAngle = 300f,
                    sweepAngle = 300f,
                    useCenter = false,
                    topLeft = Offset(w * 0.20f, h * 0.20f),
                    size = Size(w * 0.60f, h * 0.60f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.5f, h * 0.12f), Offset(w * 0.5f, h * 0.48f), stroke.width)
            }
        }
    }
}

@Composable
private fun IconOnlyButton(
    iconKind: String,
    contentDesc: String,
    accent: Color,
    active: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgBrush = if (active) {
        Brush.verticalGradient(listOf(accent.copy(alpha = 0.42f), accent.copy(alpha = 0.16f)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFF1A1624).copy(alpha = 0.94f), Color(0xFF09070F).copy(alpha = 0.94f)))
    }
    val borderColor = if (active) accent else accent.copy(alpha = 0.62f)

    Surface(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .semantics { contentDescription = contentDesc }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        border = BorderStroke(1.1.dp, borderColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush),
            contentAlignment = Alignment.Center
        ) {
            AltronIconGlyph(
                kind = iconKind,
                tint = if (active) Color.White else accent,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun HackStackOverlay(
    messages: List<AltronMessageLine>,
    textColor: Color,
    accentColor: Color,
    onPasteIntoInput: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    val hackStyle = TextStyle(
        color = textColor,
        fontSize = 11.sp,
        lineHeight = 14.5.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        shadow = Shadow(
            color = Color.Black.copy(alpha = 0.85f),
            offset = Offset(0f, 1f),
            blurRadius = 3f
        )
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (item in messages) {
                    val rawText = AltronRawCodeActions.sanitizeRawCode(item.text)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF09070E).copy(alpha = 0.82f))
                            .border(1.dp, textColor.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(text = rawText, style = hackStyle)

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconOnlyButton(
                                iconKind = "copy",
                                contentDesc = "Copy",
                                accent = accentColor,
                                onClick = { AltronRawCodeActions.copyRaw(context, rawText) },
                                modifier = Modifier.weight(1f)
                            )
                            IconOnlyButton(
                                iconKind = "share",
                                contentDesc = "Share",
                                accent = accentColor,
                                onClick = { AltronRawCodeActions.shareRaw(context, rawText) },
                                modifier = Modifier.weight(1f)
                            )
                            IconOnlyButton(
                                iconKind = "download",
                                contentDesc = "Save",
                                accent = accentColor,
                                onClick = {
                                    AltronRawCodeActions.downloadRaw(
                                        context = context,
                                        text = rawText,
                                        extension = item.suggestedExtension
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                            IconOnlyButton(
                                iconKind = "paste",
                                contentDesc = "Use",
                                accent = textColor,
                                onClick = { onPasteIntoInput(rawText) },
                                modifier = Modifier.weight(1f)
                            )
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
    onVoicePackChanged: ((AltronVoicePack) -> Unit)? = null
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    val uiState by AltronBrandBridge.uiState.collectAsState()
    val config = uiState.config

    LaunchedEffect(Unit) {
        AltronBrandBridge.attachContextAndRestore(context)
    }

    LaunchedEffect(uiState.voicePack) {
        onVoicePackChanged?.invoke(uiState.voicePack)
    }

    val fieldPool = remember(
        config.mainParticleCount,
        config.fogParticleCount,
        config.microFogCount
    ) {
        createGalaxyFieldPool(
            mainCount = config.mainParticleCount,
            fogCount = config.fogParticleCount,
            microCount = config.microFogCount
        )
    }

    val entryAnim = remember { Animatable(0f) }
    val scatterAnim = remember { Animatable(0f) }

    var continuousSpin by remember { mutableStateOf(0f) }
    var yawRad by remember { mutableStateOf(0f) }
    var pitchRad by remember { mutableStateOf(0.42f) }
    var zoomScale by remember { mutableStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var timeSec by remember { mutableStateOf(0f) }

    var showLogStack by remember { mutableStateOf(false) }
    var promptInput by remember { mutableStateOf("") }
    var micActive by remember { mutableStateOf(false) }

    fun submitManualMessage() {
        val trimmed = promptInput.trim()
        if (trimmed.isNotEmpty()) {
            AltronBrandBridge.pushMessage(
                text = trimmed,
                isCodeBlock = true,
                extension = "kt",
                role = "USER",
                context = context
            )
            showLogStack = true
            onSendPrompt?.invoke(trimmed)
            promptInput = ""
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            AltronBrandBridge.setScanningState(false, "FILE_LOADED")
            AltronBrandBridge.pushMessage("> SCAN: FILE ATTACHED", extension = "txt", context = context)
            onScanImageUri?.invoke(uri, "FILE")
        } else {
            AltronBrandBridge.setScanningState(false, "FILE_CANCELLED")
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            AltronBrandBridge.setScanningState(false, "CAM_CAPTURED")
            AltronBrandBridge.pushMessage("> SCAN: CAMERA FRAME READY", extension = "txt", context = context)
        } else {
            AltronBrandBridge.setScanningState(false, "CAM_CANCELLED")
        }
    }

    LaunchedEffect(config.entryDurationMs) {
        entryAnim.snapTo(0f)
        entryAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = config.entryDurationMs,
                easing = FastOutSlowInEasing
            )
        )
    }

    LaunchedEffect(Unit) {
        var lastFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                    timeSec += dt
                    val cfg = AltronBrandBridge.uiState.value.config
                    val voice = AltronBrandBridge.uiState.value.voiceLevel
                    val dirSign = if (cfg.clockwiseSpin) 1f else -1f
                    continuousSpin += dt * (cfg.baseSpinSpeed + voice * 0.42f) * dirSign
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        scope.launch {
                            scatterAnim.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
                            scatterAnim.animateTo(0f, tween(920, easing = FastOutSlowInEasing))
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    yawRad += dragAmount.x * 0.0085f
                    pitchRad = (pitchRad + dragAmount.y * 0.0085f).coerceIn(-PI.toFloat(), PI.toFloat())
                }
            }
            .pointerInput(config.minZoom, config.maxZoom) {
                detectTransformGestures { _, pan, zoom, _ ->
                    zoomScale = (zoomScale * zoom).coerceIn(config.minZoom, config.maxZoom)
                    panOffset += pan
                }
            }
    ) {
        GalaxyCanvasLayer(
            pool = fieldPool,
            config = config,
            entryProgress = entryAnim.value,
            continuousSpin = continuousSpin,
            yawRad = yawRad,
            pitchRad = pitchRad,
            scatterProgress = scatterAnim.value,
            zoomScale = zoomScale,
            panOffset = panOffset,
            voiceLevel = uiState.voiceLevel,
            timeSec = timeSec,
            modifier = Modifier.fillMaxSize()
        )

        Text(
            text = if (micActive) "MIC ON: LISTENING" else uiState.statusBanner,
            color = Color(0xFFEAE4F8).copy(alpha = 0.92f),
            fontSize = 14.sp,
            letterSpacing = 2.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 14.dp)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (showLogStack) {
                HackStackOverlay(
                    messages = uiState.messages,
                    textColor = config.hackTextColor,
                    accentColor = config.sparkColor,
                    onPasteIntoInput = { text ->
                        promptInput = text
                        focusRequester.requestFocus()
                        keyboardController?.show()
                    },
                    modifier = Modifier.heightIn(max = 200.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconOnlyButton(
                    iconKind = "mic",
                    contentDesc = "Mic",
                    accent = config.sparkColor,
                    active = micActive,
                    onClick = {
                        micActive = !micActive
                        if (onMicClick != null) {
                            onMicClick()
                        } else {
                            AltronBrandBridge.updateVoiceLevel(if (micActive) 0.72f else 0f)
                            AltronBrandBridge.setStatusBanner(
                                if (micActive) "MIC ON: LISTENING" else "${uiState.activeBrainId}: STANDBY"
                            )
                            AltronBrandBridge.pushMessage(
                                if (micActive) "> MIC: LISTENING" else "> MIC: STANDBY",
                                extension = "log",
                                context = context
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                IconOnlyButton(
                    iconKind = "text",
                    contentDesc = "Text",
                    accent = config.sparkColor,
                    active = showLogStack,
                    onClick = {
                        showLogStack = true
                        focusRequester.requestFocus()
                        keyboardController?.show()
                    },
                    modifier = Modifier.weight(1f)
                )
                IconOnlyButton(
                    iconKind = "paste",
                    contentDesc = "Paste",
                    accent = config.particleColor,
                    onClick = {
                        val clip = AltronRawCodeActions.readClipboard(context)
                        if (clip.isNotBlank()) {
                            promptInput = clip
                            showLogStack = true
                            AltronBrandBridge.pushMessage(clip, isCodeBlock = true, extension = "kt", role = "USER", context = context)
                        } else {
                            Toast.makeText(context, "Clipboard empty", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                IconOnlyButton(
                    iconKind = "cam",
                    contentDesc = "Scan Cam",
                    accent = config.sparkColor,
                    active = uiState.isScanning,
                    onClick = {
                        AltronBrandBridge.setScanningState(true, "OPEN_CAM")
                        cameraLauncher.launch(null)
                    },
                    modifier = Modifier.weight(1f)
                )
                IconOnlyButton(
                    iconKind = "file",
                    contentDesc = "Scan File",
                    accent = config.particleColor,
                    onClick = {
                        AltronBrandBridge.setScanningState(true, "OPEN_FILE")
                        galleryLauncher.launch("*/*")
                    },
                    modifier = Modifier.weight(1f)
                )
                IconOnlyButton(
                    iconKind = "rest",
                    contentDesc = "Rest",
                    accent = config.hackTextColor,
                    onClick = {
                        micActive = false
                        showLogStack = false
                        keyboardController?.hide()
                        AltronVoicePackRegistry.activeEngine.value?.stopSpeaking()
                        if (onRestClick != null) {
                            onRestClick()
                        } else {
                            AltronBrandBridge.updateVoiceLevel(0f)
                            AltronBrandBridge.setScanningState(false, "")
                            AltronBrandBridge.setStatusBanner("${uiState.activeBrainId}: STANDBY")
                            AltronBrandBridge.pushMessage("> MODE: RESTING", extension = "log", context = context)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0E0B14).copy(alpha = 0.94f))
                        .border(1.dp, config.sparkColor.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (promptInput.isEmpty()) {
                        Text(
                            text = "Type message...",
                            color = Color(0xFF8F86A8),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    BasicTextField(
                        value = promptInput,
                        onValueChange = { promptInput = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitManualMessage() }),
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        ),
                        cursorBrush = SolidColor(config.sparkColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                }

                IconOnlyButton(
                    iconKind = "keyboard",
                    contentDesc = "Toggle Logs",
                    accent = config.sparkColor,
                    active = showLogStack,
                    onClick = { showLogStack = !showLogStack },
                    modifier = Modifier.width(48.dp)
                )

                IconOnlyButton(
                    iconKind = "send",
                    contentDesc = "Send",
                    accent = config.particleColor,
                    onClick = { submitManualMessage() },
                    modifier = Modifier.width(48.dp)
                )
            }
        }
    }
}

object AltronBrainConnector {

    fun bindBrainAndVoice(profile: AltronBrainProfile, context: Context? = null) {
        AltronBrandBridge.applyFullBrandConfig(profile.visual)
        AltronBrandBridge.applyVoicePack(profile.voicePack, context)
        AltronBrandBridge.setStatusBanner("${profile.brainId}: ${profile.mode.uppercase()}")
        AltronBrandBridge.pushMessage(
            text = "> BRAIN_LINK: ${profile.brainId} | VOICE: ${profile.voicePack.packId} (${profile.voicePack.engineMode.name})",
            role = "SYS",
            extension = "log",
            context = context
        )
    }

    fun bindBrand(
        brandId: String,
        particleColor: Color? = null,
        sparkColor: Color? = null,
        hackTextColor: Color? = null,
        fogCoreColor: Color? = null,
        fogMidColor: Color? = null,
        fogAmberColor: Color? = null,
        fogEdgeColor: Color? = null,
        clockwiseSpin: Boolean? = null,
        mainParticleCount: Int? = null,
        fogParticleCount: Int? = null,
        microFogCount: Int? = null,
        voicePack: AltronVoicePack? = null,
        context: Context? = null
    ) {
        AltronBrandBridge.updateBrandConfig { current ->
            current.copy(
                brandId = brandId,
                particleColor = particleColor ?: current.particleColor,
                sparkColor = sparkColor ?: current.sparkColor,
                webLineColor = particleColor ?: current.webLineColor,
                hackTextColor = hackTextColor ?: current.hackTextColor,
                fogVioletColor = fogCoreColor ?: current.fogVioletColor,
                fogBlueColor = fogMidColor ?: current.fogBlueColor,
                fogCyanColor = fogAmberColor ?: current.fogCyanColor,
                fogEdgeColor = fogEdgeColor ?: current.fogEdgeColor,
                clockwiseSpin = clockwiseSpin ?: current.clockwiseSpin,
                mainParticleCount = mainParticleCount ?: current.mainParticleCount,
                fogParticleCount = fogParticleCount ?: current.fogParticleCount,
                microFogCount = microFogCount ?: current.microFogCount
            )
        }
        voicePack?.let { AltronBrandBridge.applyVoicePack(it, context) }
        AltronBrandBridge.pushMessage("> BRAND_SYNC: $brandId ACTIVE", role = "SYS", extension = "kt", context = context)
    }

    fun applyBrainTheme(packet: AltronBrainThemePacket, context: Context? = null) {
        val modeParticle = when (packet.mode.uppercase()) {
            "ALERT" -> Color(0xFFFF6D00)
            "THINKING" -> Color(0xFFFFEA70)
            "LISTENING" -> Color(0xFFFFD54F)
            "REST" -> Color(0xFFB0BEC5)
            else -> Color(0xFFFFD54F)
        }

        AltronBrandBridge.updateBrandConfig { cur ->
            cur.copy(
                brandId = packet.brandId,
                particleColor = packet.particleColorHex?.let(::Color) ?: modeParticle,
                sparkColor = packet.sparkColorHex?.let(::Color) ?: cur.sparkColor,
                webLineColor = packet.webLineColorHex?.let(::Color) ?: cur.webLineColor,
                hackTextColor = packet.hackTextColorHex?.let(::Color) ?: cur.hackTextColor,
                fogVioletColor = packet.fogVioletHex?.let(::Color) ?: cur.fogVioletColor,
                fogBlueColor = packet.fogBlueHex?.let(::Color) ?: cur.fogBlueColor,
                fogCyanColor = packet.fogCyanHex?.let(::Color) ?: cur.fogCyanColor,
                fogAmberColor = packet.fogAmberHex?.let(::Color) ?: cur.fogAmberColor,
                fogEdgeColor = packet.fogEdgeHex?.let(::Color) ?: cur.fogEdgeColor,
                clockwiseSpin = packet.clockwiseSpin ?: cur.clockwiseSpin,
                mainParticleCount = packet.mainParticleCount ?: cur.mainParticleCount,
                fogParticleCount = packet.fogParticleCount ?: cur.fogParticleCount,
                microFogCount = packet.microFogCount ?: cur.microFogCount
            )
        }
        packet.voicePack?.let { AltronBrandBridge.applyVoicePack(it, context) }
        AltronBrandBridge.setStatusBanner("${packet.brandId}: ${packet.mode.uppercase()}")
        packet.voiceAmplitude?.let { AltronBrandBridge.updateVoiceLevel(it) }
        AltronBrandBridge.pushMessage(
            text = "> BRAIN_AUTO_UI: ${packet.brandId} [${packet.mode.uppercase()}]",
            role = "SYS",
            extension = "log",
            context = context
        )
    }

    fun parseBrainTagsAndEmit(
        rawReply: String,
        isCode: Boolean = false,
        extension: String = "kt",
        voiceAmplitude: Float? = null,
        speakViaPack: Boolean = false,
        context: Context? = null
    ) {
        val themeMatch = Regex("\\[THEME:([A-Z_]+)\\]").find(rawReply)
        if (themeMatch != null) {
            val tag = themeMatch.groupValues[1]
            applyBrainTheme(
                AltronBrainThemePacket(
                    brandId = AltronBrandBridge.uiState.value.activeBrainId,
                    mode = tag,
                    voiceAmplitude = voiceAmplitude
                ),
                context = context
            )
        }

        val voiceMatch = Regex("\\[VOICE:([^,]+),([0-9.]+),([0-9.]+)\\]").find(rawReply)
        if (voiceMatch != null) {
            val lang = voiceMatch.groupValues[1].trim()
            val pitch = voiceMatch.groupValues[2].toFloatOrNull() ?: 1.0f
            val rate = voiceMatch.groupValues[3].toFloatOrNull() ?: 1.0f
            val cur = AltronBrandBridge.uiState.value.voicePack
            AltronBrandBridge.applyVoicePack(
                cur.copy
