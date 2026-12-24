package com.example.model

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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

object AltronScreenMediaPlayer {
    @Volatile private var boundPack: AltronUiVoicePack? = null
    @Volatile private var engine: AltronScreenVoiceEngine? = null
    @Volatile private var mediaPlayer: MediaPlayer? = null

    fun bind(pack: AltronUiVoicePack, eng: AltronScreenVoiceEngine?) {
        boundPack = pack
        if (eng != null) engine = eng
    }

    fun currentPack(): AltronUiVoicePack? = boundPack
    fun currentEngine(): AltronScreenVoiceEngine? = engine

    fun playRecording(context: Context, source: String, onAmplitude: ((Float) -> Unit)? = null) {
        if (source.isBlank()) return
        stopRecording(onAmplitude)
        runCatching {
            val mp = MediaPlayer().apply {
                when {
                    source.startsWith("content://") || source.startsWith("file://") ->
                        setDataSource(context, Uri.parse(source))
                    File(source).exists() ->
                        setDataSource(source)
                    else -> {
                        val afd = context.assets.openFd(source)
                        setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                        afd.close()
                    }
                }
                setOnCompletionListener { stopRecording(onAmplitude) }
                prepare()
                start()
            }
            mediaPlayer = mp
            onAmplitude?.invoke(0.85f)
        }
    }

    fun stopRecording(onAmplitude: ((Float) -> Unit)? = null) {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        onAmplitude?.invoke(0f)
    }
}

data class AltronUiVoicePack(
    val packId: String = "ALTRON_AI_VOICE_V1",
    val providerId: String = "altron_voice_pack_file",
    val modelAssetPath: String = "voices/altron_ai_pack.bin",
    val recordingFilePath: String = "",
    val speakerId: String = "altron_core_male",
    val engineMode: AltronVoiceEngineMode = AltronVoiceEngineMode.AI_VOICE_FILE,
    val languageTag: String = "hi-IN",
    val pitch: Float = 0.86f,
    val speechRate: Float = 0.88f,
    val voiceNameHint: String = "",
    val reactiveGain: Float = 1.0f
) {
    fun toBrainPack(): AltronVoicePack = AltronVoicePack(
        packId = packId,
        displayName = voiceNameHint.ifBlank { packId },
        languageTag = languageTag,
        pitch = pitch,
        speechRate = speechRate,
        engineTag = providerId
    )
}

interface AltronScreenVoiceEngine {
    fun onVoicePackBound(pack: AltronUiVoicePack)
    fun speak(text: String, pack: AltronUiVoicePack, onAmplitude: ((Float) -> Unit)? = null)
    fun stopSpeaking()
}

data class AltronVisualConfig(
    val brandId: String = "ALTRON_CORE",
    val particleColor: Color = Color(0xFFFFD54F),
    val sparkColor: Color = Color(0xFFFFF176),
    val webLineColor: Color = Color(0xFFFFA000),
    val hackTextColor: Color = Color(0xFFEAE4F8),
    val fogVioletColor: Color = Color(0xFF7C4DFF),
    val fogBlueColor: Color = Color(0xFF2979FF),
    val fogCyanColor: Color = Color(0xFF00E5FF),
    val fogAmberColor: Color = Color(0xFFFFB300),
    val fogEdgeColor: Color = Color(0xFF000000),
    val clockwiseSpin: Boolean = true,
    val baseSpinSpeed: Float = 0.34f,
    val enableSparkOnZoom: Boolean = true,
    val sparkZoomThreshold: Float = 1.2f,
    val maxZoom: Float = 4.5f,
    val minZoom: Float = 0.65f,
    val coreParticleCount: Int = 4000,
    val mainParticleCount: Int = 7200,
    val fogParticleCount: Int = 7800,
    val microFogCount: Int = 8500,
    val maxRenderBudgetPerFrame: Int = 9200,
    val entryDurationMs: Int = 2200
)

data class AltronBrainProfile(
    val brainId: String = "ALTRON_BRAIN_V1",
    val mode: String = "STANDBY",
    val visual: AltronVisualConfig = AltronVisualConfig(),
    val voicePack: AltronUiVoicePack = AltronUiVoicePack(),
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
    val voicePack: AltronUiVoicePack = AltronUiVoicePack(),
    val activeBrainId: String = "ALTRON_BRAIN_V1",
    val messages: List<AltronMessageLine> = listOf(
        AltronMessageLine("1", "> SYS: ALTRON_CORE ONLINE", role = "SYS", suggestedExtension = "log"),
        AltronMessageLine("2", "> GALAXY: LIVING_NEBULA_FIELD ACTIVE", role = "SYS", suggestedExtension = "log")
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
    val voicePack: AltronUiVoicePack? = null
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
                        recordingFilePath = o.optString("recordingFilePath", ""),
                        speakerId = o.optString("speakerId", "altron_core_male"),
                        engineMode = mode,
                        languageTag = o.optString("languageTag", "hi-IN"),
                        pitch = o.optDouble("pitch", 0.86).toFloat(),
                        speechRate = o.optDouble("speechRate", 0.88).toFloat(),
                        voiceNameHint = o.optString("voiceNameHint", ""),
                        reactiveGain = o.optDouble("reactiveGain", 1.0).toFloat()
                    )
                }.getOrNull()
            }
            val restoredArchive = prefs.getString(KEY_MEMORY_JSON, null)?.let { raw ->
                runCatching {
                    val arr = JSONArray(raw)
                    buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            add(
                                AltronMessageLine(
                                    o.optString("id", "m_$i"),
                                    o.optString("text", ""),
                                    o.optString("role", "SYS"),
                                    o.optString("brainId", "ALTRON_BRAIN_V1"),
                                    o.optBoolean("isCodeBlock", false),
                                    o.optString("ext", "kt")
                                )
                            )
                        }
                    }
                }.getOrNull()
            }.orEmpty()

            _uiState.update { s ->
                val activeVoice = restoredVoice ?: s.voicePack
                AltronScreenMediaPlayer.bind(activeVoice, AltronScreenMediaPlayer.currentEngine())
                AltronVoicePackRegistry.bind(activeVoice.toBrainPack(), AltronVoicePackRegistry.currentEngine())
                s.copy(
                    activeBrainId = savedBrain ?: s.activeBrainId,
                    voicePack = activeVoice,
                    memoryArchive = restoredArchive.ifEmpty { s.memoryArchive },
                    messages = if (restoredArchive.isNotEmpty()) {
                        (restoredArchive + s.messages).distinctBy { it.id }.takeLast(6)
                    } else s.messages
                )
            }
        }
    }

    fun persistMemory(context: Context) {
        runCatching {
            val s = _uiState.value
            val arr = JSONArray().apply {
                s.memoryArchive.takeLast(100).forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id); put("text", m.text); put("role", m.role)
                        put("brainId", m.brainId); put("isCodeBlock", m.isCodeBlock); put("ext", m.suggestedExtension)
                    })
                }
            }
            val vpJson = JSONObject().apply {
                put("packId", s.voicePack.packId); put("providerId", s.voicePack.providerId)
                put("modelAssetPath", s.voicePack.modelAssetPath); put("recordingFilePath", s.voicePack.recordingFilePath)
                put("speakerId", s.voicePack.speakerId); put("engineMode", s.voicePack.engineMode.name)
                put("languageTag", s.voicePack.languageTag); put("pitch", s.voicePack.pitch)
                put("speechRate", s.voicePack.speechRate); put("voiceNameHint", s.voicePack.voiceNameHint)
                put("reactiveGain", s.voicePack.reactiveGain)
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_MEMORY_JSON, arr.toString())
                .putString(KEY_BRAIN_ID, s.activeBrainId)
                .putString(KEY_VOICE_PACK, vpJson.toString())
                .apply()
        }
    }

    fun updateBrandConfig(transform: (AltronVisualConfig) -> AltronVisualConfig) =
        _uiState.update { s -> val u = transform(s.config); s.copy(config = u, activeBrainId = u.brandId) }

    fun applyFullBrandConfig(newConfig: AltronVisualConfig) =
        _uiState.update { it.copy(config = newConfig, activeBrainId = newConfig.brandId) }

    fun applyVoicePack(pack: AltronUiVoicePack, context: Context? = null) {
        _uiState.update { it.copy(voicePack = pack) }
        AltronScreenMediaPlayer.bind(pack, AltronScreenMediaPlayer.currentEngine())
        AltronVoicePackRegistry.bind(pack.toBrainPack(), AltronVoicePackRegistry.currentEngine())
        _screenEngine.value?.onVoicePackBound(pack)
        context?.let { persistMemory(it) }
    }

    fun attachAiVoiceRecording(uriOrPath: String, context: Context? = null) {
        val updated = _uiState.value.voicePack.copy(
            recordingFilePath = uriOrPath,
            engineMode = AltronVoiceEngineMode.AI_VOICE_FILE
        )
        applyVoicePack(updated, context)
        pushMessage("> VOICE_FILE_BOUND: $uriOrPath", extension = "log", context = context)
    }

    fun playBoundAiVoice(context: Context) {
        val pack = _uiState.value.voicePack
        val source = pack.recordingFilePath.ifBlank { pack.modelAssetPath }
        AltronScreenMediaPlayer.playRecording(context, source) { amp -> updateVoiceLevel(amp) }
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

    fun setScanningState(scanning: Boolean, result: String = "") =
        _uiState.update { it.copy(isScanning = scanning, lastScanResult = result) }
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

    fun shareRaw(context: Context, text: String) =
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, sanitizeRawCode(text)) }, "Share Code"))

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
private enum class ParticleTier { CORE_BLUE_WHITE, MAIN_GOLD_CYAN, FOG_NEBULA, MICRO_DUST, ORB_SATELLITE }

private data class GalaxyParticle3D(
    val x: Float,
    val y: Float,
    val z: Float,
    val armIndex: Int,
    val speedFactor: Float,
    val baseSize: Float,
    val pulsePhase: Float,
    val tier: ParticleTier,
    val scatterDir: Offset
)

private data class GalaxyFieldPool(
    val coreParticles: List<GalaxyParticle3D>,
    val mainParticles: List<GalaxyParticle3D>,
    val fogParticles: List<GalaxyParticle3D>,
    val microParticles: List<GalaxyParticle3D>,
    val orbParticles: List<GalaxyParticle3D>
)

private data class ProjectedParticle(
    val pos: Offset,
    val depthScale: Float,
    val particle: GalaxyParticle3D
)

private fun createGalaxyFieldPool(
    coreCount: Int,
    mainCount: Int,
    fogCount: Int,
    microCount: Int
): GalaxyFieldPool {
    fun buildTier(count: Int, tier: ParticleTier, seedOffset: Int): List<GalaxyParticle3D> {
        val safeCount = count.coerceIn(2, 12000)
        val random = Random(20261225 + seedOffset)
        return List(safeCount) { index ->
            val arms = 5
            val arm = index % arms

            val r = when (tier) {
                ParticleTier.CORE_BLUE_WHITE -> (random.nextFloat().pow(1.45f) * 0.44f).coerceIn(0.0f, 0.44f)
                ParticleTier.MAIN_GOLD_CYAN -> (0.04f + 1.28f * random.nextFloat().pow(0.72f)).coerceIn(0.04f, 1.32f)
                ParticleTier.FOG_NEBULA -> (0.05f + 1.42f * random.nextFloat().pow(0.66f)).coerceIn(0.05f, 1.47f)
                ParticleTier.MICRO_DUST -> (0.01f + 1.56f * random.nextFloat().pow(0.62f)).coerceIn(0.01f, 1.57f)
                ParticleTier.ORB_SATELLITE -> 0.52f + (index % 3) * 0.25f
            }

            val wingSpread = when (tier) {
                ParticleTier.CORE_BLUE_WHITE -> (random.nextFloat() - 0.5f) * 2f * PI.toFloat()
                ParticleTier.MAIN_GOLD_CYAN -> (random.nextFloat() - 0.5f) * 0.42f
                ParticleTier.FOG_NEBULA -> (random.nextFloat() - 0.5f) * 1.26f
                ParticleTier.MICRO_DUST -> (random.nextFloat() - 0.5f) * 1.62f
                ParticleTier.ORB_SATELLITE -> index * 2.15f
            }

            val theta = if (tier == ParticleTier.CORE_BLUE_WHITE) {
                wingSpread
            } else {
                arm * (PI.toFloat() * 2f / arms) + r * 5.2f + wingSpread
            }

            val thickness = when (tier) {
                ParticleTier.CORE_BLUE_WHITE -> (random.nextFloat() - 0.5f) * 0.26f
                ParticleTier.FOG_NEBULA -> (random.nextFloat() - 0.5f) * (0.56f * (1f - r * 0.28f) + 0.08f)
                ParticleTier.ORB_SATELLITE -> (index - 1f) * 0.14f
                else -> (random.nextFloat() - 0.5f) * (0.38f * (1f - r * 0.44f) + 0.04f)
            }

            val differentialSpeed = when (tier) {
                ParticleTier.ORB_SATELLITE -> 0.48f + index * 0.12f
                else -> (1.18f - (r * 0.24f).coerceIn(0f, 0.34f)) + (random.nextFloat() - 0.5f) * 0.08f
            }
            val sAngle = random.nextFloat() * 2f * PI.toFloat()
            val sMag = 0.75f + random.nextFloat() * 1.75f

            val size = when (tier) {
                ParticleTier.CORE_BLUE_WHITE -> 1.0f + random.nextFloat() * 1.45f
                ParticleTier.MAIN_GOLD_CYAN -> 0.9f + random.nextFloat() * 1.5f
                ParticleTier.FOG_NEBULA -> 4.2f + random.nextFloat() * 7.8f
                ParticleTier.MICRO_DUST -> 0.65f + random.nextFloat() * 1.2f
                ParticleTier.ORB_SATELLITE -> 11f + index * 2.5f
            }

            GalaxyParticle3D(
                x = cos(theta) * r,
                y = thickness,
                z = sin(theta) * r,
                armIndex = arm,
                speedFactor = differentialSpeed,
                baseSize = size,
                pulsePhase = random.nextFloat() * 2f * PI.toFloat(),
                tier = tier,
                scatterDir = Offset(cos(sAngle) * sMag, sin(sAngle) * sMag)
            )
        }
    }

    return GalaxyFieldPool(
        coreParticles = buildTier(coreCount, ParticleTier.CORE_BLUE_WHITE, 7),
        mainParticles = buildTier(mainCount, ParticleTier.MAIN_GOLD_CYAN, 101),
        fogParticles = buildTier(fogCount, ParticleTier.FOG_NEBULA, 202),
        microParticles = buildTier(microCount, ParticleTier.MICRO_DUST, 303),
        orbParticles = buildTier(3, ParticleTier.ORB_SATELLITE, 404)
    )
}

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
    voiceLevel: Float,
    timeSec: Float,
    modifier: Modifier = Modifier
) {
    val totalYaw = continuousSpin + yawRad
    val totalPitch = pitchRad
    val cosY = cos(totalYaw)
    val sinY = sin(totalYaw)
    val cosP = cos(totalPitch)
    val sinP = sin(totalPitch)

    val coreWhite = Color(0xFFE3F2FD)
    val cyanGlow = Color(0xFF00E5FF)
    val goldSpark = config.sparkColor
    val fogPalette = listOf(
        config.fogVioletColor,
        config.fogBlueColor,
        config.fogCyanColor,
        config.fogAmberColor
    )

    Canvas(modifier = modifier.background(Color.Black)) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val maxDim = max(size.width, size.height)
        val baseRadius = min(size.width, size.height) * 0.70f * zoomScale
        val joinFactor = FastOutSlowInEasing.transform(entryProgress.coerceIn(0f, 1f))
        val voicePulse = 1f + voiceLevel * 0.16f

        drawRect(color = Color.Black)

        fun projectTier(source: List<GalaxyParticle3D>, maxBudget: Int): List<ProjectedParticle> {
            if (source.isEmpty() || maxBudget <= 0) return emptyList()
            val step = max(1, source.size / maxBudget)
            val out = ArrayList<ProjectedParticle>(min(source.size, maxBudget))
            var i = 0
            while (i < source.size) {
                val p = source[i]
                val swirlAngle = continuousSpin * (p.speedFactor - 1f) * 2.35f
                val cS = cos(swirlAngle)
                val sS = sin(swirlAngle)
                val x0 = p.x * cS - p.z * sS
                val z0 = p.x * sS + p.z * cS
                val y0 = p.y

                val x1 = x0 * cosY - z0 * sinY
                val z1 = x0 * sinY + z0 * cosY
                val y2 = y0 * cosP - z1 * sinP
                val z2 = y0 * sinP + z1 * cosP

                val persp = (1.55f / (1.55f + z2 * 0.52f)).coerceIn(0.45f, 1.95f)
                val scatterPx = scatterProgress * maxDim * 0.65f

                val target = Offset(
                    center.x + x1 * baseRadius * voicePulse * persp + p.scatterDir.x * scatterPx,
                    center.y + y2 * baseRadius * voicePulse * persp + p.scatterDir.y * scatterPx
                )
                val start = Offset(
                    center.x + p.scatterDir.x * maxDim * 0.85f,
                    center.y + p.scatterDir.y * maxDim * 0.85f
                )
                val pos = Offset(
                    start.x + (target.x - start.x) * joinFactor,
                    start.y + (target.y - start.y) * joinFactor
                )
                out.add(ProjectedParticle(pos, persp, p))
                i += step
            }
            return out
        }

        val budget = config.maxRenderBudgetPerFrame.coerceIn(3000, 11000)
        val fogProjected = projectTier(pool.fogParticles, (budget * 0.24f).toInt())
        val microProjected = projectTier(pool.microParticles, (budget * 0.30f).toInt())
        val mainProjected = projectTier(pool.mainParticles, (budget * 0.28f).toInt())
        val coreProjected = projectTier(pool.coreParticles, (budget * 0.18f).toInt())
        val orbProjected = projectTier(pool.orbParticles, 3)

        // रियल जैसा Nebula Fog (सॉफ्ट रेडियल बादल, बिना रिंग, GPU-safe cap)
        val fogCap = 320
        val fogStep = max(1, fogProjected.size / fogCap)
        var fIdx = 0
        while (fIdx < fogProjected.size) {
            val item = fogProjected[fIdx]
            val p = item.particle
            val blink = 0.68f + 0.32f * sin(timeSec * 1.35f + p.pulsePhase)
            val col = fogPalette[(p.armIndex + (fIdx % 2)) % fogPalette.size]
            val r = (p.baseSize * item.depthScale * zoomScale.coerceIn(0.8f, 1.8f) * 3.2f).coerceIn(30f, 96f)
            val alpha = (0.135f * blink * joinFactor * (0.85f + voiceLevel * 0.35f)).coerceIn(0f, 0.22f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        col.copy(alpha = alpha),
                        col.copy(alpha = alpha * 0.38f),
                        Color.Transparent
                    ),
                    center = item.pos,
                    radius = r
                ),
                radius = r,
                center = item.pos,
                blendMode = BlendMode.Plus
            )
            fIdx += fogStep
        }

        microProjected.forEachIndexed { idx, item ->
            val p = item.particle
            val blink = 0.45f + 0.55f * (0.5f + 0.5f * sin(timeSec * 3.8f + p.pulsePhase))
            val col = if (idx % 3 == 0) coreWhite else fogPalette[(p.armIndex + 1) % fogPalette.size]
            val r = (p.baseSize * item.depthScale).coerceIn(0.65f, 1.75f)
            drawCircle(col.copy(alpha = (0.76f * blink * joinFactor).coerceIn(0f, 0.95f)), r, item.pos, blendMode = BlendMode.Plus)
        }

        mainProjected.forEachIndexed { idx, item ->
            val p = item.particle
            val blink = 0.62f + 0.38f * (0.5f + 0.5f * sin(timeSec * 2.9f + p.pulsePhase))
            val col = when (idx % 6) { 0 -> cyanGlow; 1, 2 -> goldSpark; else -> config.particleColor }
            val r = (p.baseSize * item.depthScale * (0.9f + voiceLevel * 0.24f)).coerceIn(0.9f, 2.4f)
            drawCircle(col.copy(alpha = (0.96f * blink * joinFactor).coerceIn(0f, 1f)), r, item.pos)
        }

        coreProjected.forEachIndexed { idx, item ->
            val p = item.particle
            val blink = 0.72f + 0.28f * (0.5f + 0.5f * sin(timeSec * 3.6f + p.pulsePhase))
            val col = if (idx % 3 == 0) coreWhite else cyanGlow
            val r = (p.baseSize * item.depthScale * (0.95f + voiceLevel * 0.28f)).coerceIn(1.0f, 2.6f)
            drawCircle(col.copy(alpha = (0.98f * blink * joinFactor).coerceIn(0f, 1f)), r, item.pos, blendMode = BlendMode.Plus)
        }

        orbProjected.forEach { item ->
            val r = (item.particle.baseSize * item.depthScale).coerceIn(8f, 22f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.85f), cyanGlow.copy(alpha = 0.35f), Color.Transparent),
                    center = item.pos,
                    radius = r
                ),
                radius = r,
                center = item.pos,
                blendMode = BlendMode.Plus
            )
        }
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

@Composable
private fun HackStackOverlay(
    messages: List<AltronMessageLine>, textColor: Color, accentColor: Color,
    onPasteIntoInput: (String) -> Unit, modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val ghostStyle = TextStyle(
        color = textColor.copy(alpha = 0.88f), fontSize = 11.sp, lineHeight = 14.5.sp,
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

    val fieldPool = remember(config.coreParticleCount, config.mainParticleCount, config.fogParticleCount, config.microFogCount) {
        createGalaxyFieldPool(config.coreParticleCount, config.mainParticleCount, config.fogParticleCount, config.microFogCount)
    }
    val entryAnim = remember { Animatable(0f) }
    val scatterAnim = remember { Animatable(0f) }
    var continuousSpin by remember { mutableFloatStateOf(0f) }
    var yawRad by remember { mutableFloatStateOf(0f) }
    var pitchRad by remember { mutableFloatStateOf(0.45f) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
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

    val voiceFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            AltronBrandBridge.attachAiVoiceRecording(it.toString(), context)
            AltronScreenMediaPlayer.playRecording(context, it.toString()) { amp -> AltronBrandBridge.updateVoiceLevel(amp) }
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

    LaunchedEffect(config.entryDurationMs) {
        entryAnim.snapTo(0f)
        entryAnim.animateTo(1f, tween(config.entryDurationMs, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.02f)
                    timeSec += dt
                    val cfg = AltronBrandBridge.uiState.value.config
                    val voice = AltronBrandBridge.uiState.value.voiceLevel
                    continuousSpin += dt * (cfg.baseSpinSpeed + voice * 0.42f) * (if (cfg.clockwiseSpin) 1f else -1f)
                }
                lastNanos = frameNanos
            }
        }
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(config.minZoom, config.maxZoom) {
                    detectTransformGestures { _, _, zoomChange, _ ->
                        zoomScale = (zoomScale * zoomChange).coerceIn(config.minZoom, config.maxZoom)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        yawRad += dragAmount.x * 0.006f
                        pitchRad = (pitchRad + dragAmount.y * 0.006f).coerceIn(-1.2f, 1.2f)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            scope.launch {
                                val next = if (scatterAnim.value < 0.5f) 0.85f else 0f
                                scatterAnim.animateTo(next, tween(550, easing = FastOutSlowInEasing))
                            }
                        }
                    )
                }
        ) {
            GalaxyCanvasLayer(
                pool = fieldPool, config = config, entryProgress = entryAnim.value,
                continuousSpin = continuousSpin, yawRad = yawRad, pitchRad = pitchRad,
                scatterProgress = scatterAnim.value, zoomScale = zoomScale,
                voiceLevel = uiState.voiceLevel, timeSec = timeSec, modifier = Modifier.fillMaxSize()
            )
        }

        Surface(
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 12.dp, start = 16.dp, end = 16.dp),
            shape = RoundedCornerShape(14.dp), color = Color.Black.copy(alpha = 0.60f),
            border = BorderStroke(1.dp, Color(0xFF00E5FF).copy(alpha = 0.35f))
        ) {
            Text(
                text = uiState.statusBanner, color = Color(0xFFE3F2FD), fontSize = 12.sp,
                letterSpacing = 1.5.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
            )
        }

        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (showLogStack) {
                HackStackOverlay(uiState.messages, config.hackTextColor, config.sparkColor, { promptInput = it; focusRequester.requestFocus(); keyboardController?.show() }, Modifier.heightIn(max = 170.dp))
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
                    IconOnlyButton("file", "Voice", config.fogCyanColor, false, { voiceFileLauncher.launch("audio/*") }, Modifier.weight(1f))
                    IconOnlyButton("keyboard", "Logs", config.sparkColor, showLogStack, { showLogStack = !showLogStack }, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.04f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (promptInput.isEmpty()) Text("Type message...", color = Color(0xFF9AA3B8), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        BasicTextField(
                            value = promptInput, onValueChange = { promptInput = it }, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { submitManualMessage() }),
                            textStyle = TextStyle(color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                            cursorBrush = SolidColor(config.sparkColor),
                            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
                        )
                    }
                    IconOnlyButton("send", "Send", config.particleColor, false, { submitManualMessage() }, Modifier.width(64.dp))
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(16.dp)).clickable {
                        micActive = !micActive
                        if (onMicClick != null) {
                            onMicClick()
                        } else {
                            if (micActive) AltronBrandBridge.playBoundAiVoice(context) else AltronScreenMediaPlayer.stopRecording { AltronBrandBridge.updateVoiceLevel(it) }
                            AltronBrandBridge.updateVoiceLevel(if (micActive) 0.72f else 0f)
                            AltronBrandBridge.setStatusBanner(if (micActive) "MIC ON: LISTENING" else "${uiState.activeBrainId}: STANDBY")
                            AltronBrandBridge.pushMessage(if (micActive) "> MIC: LISTENING" else "> MIC: STANDBY", extension = "log", context = context)
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = if (micActive) Color(0xFF283552) else Color(0xFF1F242D),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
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
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF182234),
                    border = BorderStroke(1.dp, Color(0xFFFFD54F).copy(alpha = 0.45f))
                ) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        AltronIconGlyph("scan", Color(0xFFFFD54F), Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("SCAN", color = Color.White, fontSize = 13.sp, letterSpacing = 1.2.sp, fontFamily = FontFamily.Monospace)
                    }
                }

                Surface(
                    modifier = Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(16.dp)).clickable {
                        micActive = false
                        showToolRow = !showToolRow
                        AltronScreenMediaPlayer.stopRecording { AltronBrandBridge.updateVoiceLevel(it) }
                        AltronBrandBridge.updateVoiceLevel(0f)
                        AltronBrandBridge.setStatusBanner("ALTRON: RESTING")
                        onRestClick?.invoke()
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF1A1D24),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                ) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Text("REST", color = Color(0xFFD6DCE8), fontSize = 13.sp, letterSpacing = 1.2.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

object AltronBrainConnector {
    fun bindBrand(
        brandId: String,
        particleColor: Color? = null,
        sparkColor: Color? = null,
        hackTextColor: Color? = null
    ) {
        AltronBrandBridge.updateBrandConfig { cfg ->
            cfg.copy(
                brandId = brandId,
                particleColor = particleColor ?: cfg.particleColor,
                sparkColor = sparkColor ?: cfg.sparkColor,
                hackTextColor = hackTextColor ?: cfg.hackTextColor
            )
        }
    }

    fun parseBrainTagsAndEmit(
        rawReply: String,
        extension: String = "txt",
        voiceAmplitude: Float? = null,
        context: Context? = null
    ) {
        if (voiceAmplitude != null) AltronBrandBridge.updateVoiceLevel(voiceAmplitude)
        if (rawReply.isNotBlank()) {
            AltronBrandBridge.pushMessage(
                text = rawReply,
                extension = extension,
                role = "AI",
                context = context
            )
        }
    }
}
