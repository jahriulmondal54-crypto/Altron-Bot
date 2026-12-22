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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import kotlin.math.*
import kotlin.random.Random

data class AltronVisualConfig(
    val brandId: String = "ALTRON_CORE",
    val particleColor: Color = Color(0xFFFF7A18),
    val sparkColor: Color = Color(0xFFFFA94D),
    val webLineColor: Color = Color(0xFFFF8C33),
    val hackTextColor: Color = Color(0xFFFF4D4D),
    val fogCoreColor: Color = Color(0xFF1A0F2E),
    val fogEdgeColor: Color = Color(0xFF05050A),
    val enableSparkOnZoom: Boolean = true,
    val sparkZoomThreshold: Float = 1.45f,
    val maxZoom: Float = 4.5f,
    val minZoom: Float = 0.7f,
    val particleCount: Int = 110,
    val entryDurationMs: Int = 850
)

data class AltronMessageLine(
    val id: String,
    val text: String,
    val isCodeBlock: Boolean = false,
    val suggestedExtension: String = "kt"
)

data class AltronUiState(
    val config: AltronVisualConfig = AltronVisualConfig(),
    val messages: List<AltronMessageLine> = listOf(
        AltronMessageLine("1", "> SYS: ALTRON_CORE ONLINE"),
        AltronMessageLine("2", "> SYNC: BRAND BRIDGE ACTIVE"),
        AltronMessageLine("3", "> MODE: STANDBY // VOICE READY")
    ),
    val voiceLevel: Float = 0f,
    val isScanning: Boolean = false,
    val lastScanResult: String = ""
)

object AltronBrandBridge {
    private val _uiState = MutableStateFlow(AltronUiState())
    val uiState: StateFlow<AltronUiState> = _uiState.asStateFlow()

    fun updateBrandConfig(transform: (AltronVisualConfig) -> AltronVisualConfig) {
        _uiState.update { it.copy(config = transform(it.config)) }
    }

    fun applyFullBrandConfig(newConfig: AltronVisualConfig) {
        _uiState.update { it.copy(config = newConfig) }
    }

    fun updateVoiceLevel(level: Float) {
        _uiState.update { it.copy(voiceLevel = level.coerceIn(0f, 1f)) }
    }

    fun pushMessage(text: String, isCodeBlock: Boolean = false, extension: String = "kt") {
        val cleanText = text.replace("\r\n", "\n")
        val newItem = AltronMessageLine(
            id = "${System.currentTimeMillis()}_${Random.nextInt(1000)}",
            text = cleanText,
            isCodeBlock = isCodeBlock,
            suggestedExtension = extension
        )
        _uiState.update { state ->
            val updated = (state.messages + newItem).takeLast(6)
            state.copy(messages = updated)
        }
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
private data class GalaxyParticle(
    val angle: Float,
    val radiusRatio: Float,
    val speedFactor: Float,
    val baseSize: Float,
    val pulsePhase: Float,
    val spawnOffset: Offset
)

private fun createGalaxyParticles(count: Int): List<GalaxyParticle> {
    val random = Random(20261222)
    return List(count) { index ->
        val arm = index % 3
        val baseAngle = (arm * (2f * PI.toFloat() / 3f)) + random.nextFloat() * 1.35f
        val radiusRatio = sqrt(random.nextFloat()).coerceIn(0.08f, 1.0f)
        val edgeAngle = random.nextFloat() * 2f * PI.toFloat()
        val spawnDist = 1.35f + random.nextFloat() * 0.55f
        GalaxyParticle(
            angle = baseAngle + radiusRatio * 2.4f,
            radiusRatio = radiusRatio,
            speedFactor = 0.65f + random.nextFloat() * 0.7f,
            baseSize = 1.8f + random.nextFloat() * 3.2f,
            pulsePhase = random.nextFloat() * 2f * PI.toFloat(),
            spawnOffset = Offset(
                x = cos(edgeAngle) * spawnDist,
                y = sin(edgeAngle) * spawnDist
            )
        )
    }
}

@Composable
private fun GalaxyCanvasLayer(
    particles: List<GalaxyParticle>,
    config: AltronVisualConfig,
    entryProgress: Float,
    rotationAngle: Float,
    zoomScale: Float,
    panOffset: Offset,
    voiceLevel: Float,
    timeSec: Float,
    modifier: Modifier = Modifier
) {
    val sparkActive = config.enableSparkOnZoom && zoomScale >= config.sparkZoomThreshold
    val sparkStrength = if (sparkActive) {
        ((zoomScale - config.sparkZoomThreshold) / 0.85f).coerceIn(0.25f, 1.0f)
    } else {
        0f
    }

    Canvas(modifier = modifier) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f) + panOffset
        val maxRadius = min(size.width, size.height) * 0.46f * zoomScale

        val fogBrush = Brush.radialGradient(
            colors = listOf(
                config.fogCoreColor.copy(alpha = 0.52f),
                config.fogCoreColor.copy(alpha = 0.22f),
                config.fogEdgeColor.copy(alpha = 0.96f)
            ),
            center = center,
            radius = max(size.width, size.height) * 0.72f
        )
        drawRect(brush = fogBrush)

        val joinFactor = FastOutSlowInEasing.transform(entryProgress.coerceIn(0f, 1f))
        val voicePulse = 1f + voiceLevel * 0.14f

        val projectedPoints = ArrayList<Offset>(particles.size)
        for (p in particles) {
            val currentAngle = p.angle + rotationAngle * p.speedFactor
            val targetR = p.radiusRatio * maxRadius * voicePulse
            val targetPos = Offset(
                x = center.x + cos(currentAngle) * targetR,
                y = center.y + sin(currentAngle) * targetR
            )

            val startPos = Offset(
                x = center.x + p.spawnOffset.x * max(size.width, size.height) * 0.65f,
                y = center.y + p.spawnOffset.y * max(size.width, size.height) * 0.65f
            )

            val pos = Offset(
                x = startPos.x + (targetPos.x - startPos.x) * joinFactor,
                y = startPos.y + (targetPos.y - startPos.y) * joinFactor
            )
            projectedPoints.add(pos)
        }

        val maxLinkDist = maxRadius * 0.23f
        val maxLinkDistSq = maxLinkDist * maxLinkDist
        for (i in projectedPoints.indices) {
            val a = projectedPoints[i]
            var linksDrawn = 0
            for (j in (i + 1) until projectedPoints.size) {
                if (linksDrawn >= 2) break
                val b = projectedPoints[j]
                val dx = a.x - b.x
                val dy = a.y - b.y
                val distSq = dx * dx + dy * dy
                if (distSq < maxLinkDistSq) {
                    val dist = sqrt(distSq)
                    val proximity = 1f - (dist / max(1f, maxLinkDist))
                    val baseWebAlpha = (0.08f + proximity * 0.11f) * joinFactor
                    drawLine(
                        color = config.webLineColor.copy(alpha = baseWebAlpha),
                        start = a,
                        end = b,
                        strokeWidth = 0.8f
                    )

                    if (sparkStrength > 0f && ((i + j) % 5 == 0)) {
                        val travel = ((timeSec * 1.4f + i * 0.17f) % 1f)
                        val sparkPos = Offset(
                            x = a.x + (b.x - a.x) * travel,
                            y = a.y + (b.y - a.y) * travel
                        )
                        drawCircle(
                            color = config.sparkColor.copy(alpha = 0.55f * sparkStrength),
                            radius = 2.2f * sparkStrength,
                            center = sparkPos
                        )
                    }
                    linksDrawn++
                }
            }
        }

        for (i in particles.indices) {
            val p = particles[i]
            val pos = projectedPoints[i]
            val blink = 0.45f + 0.55f * (0.5f + 0.5f * sin(timeSec * 2.6f + p.pulsePhase))
            val radius = (
                p.baseSize *
                    (0.75f + voiceLevel * 0.35f) *
                    zoomScale.coerceIn(0.8f, 1.8f)
                ).coerceAtLeast(1.2f)

            drawCircle(
                color = config.particleColor.copy(alpha = (0.22f * blink * joinFactor).coerceIn(0f, 1f)),
                radius = radius * 2.1f,
                center = pos
            )
            drawCircle(
                color = config.particleColor.copy(alpha = (0.92f * blink * joinFactor).coerceIn(0f, 1f)),
                radius = radius,
                center = pos
            )
        }
    }
}
@Composable
private fun HackStackOverlay(
    messages: List<AltronMessageLine>,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    val hackStyle = TextStyle(
        color = textColor,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        shadow = Shadow(
            color = Color.Black.copy(alpha = 0.75f),
            offset = Offset(0f, 1f),
            blurRadius = 3f
        )
    )

    val actionStyle = TextStyle(
        color = textColor.copy(alpha = 0.88f),
        fontSize = 10.5.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        shadow = Shadow(
            color = Color.Black.copy(alpha = 0.7f),
            offset = Offset(0f, 1f),
            blurRadius = 2f
        )
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .verticalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (item in messages) {
                    val rawText = AltronRawCodeActions.sanitizeRawCode(item.text)

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = rawText,
                            style = hackStyle
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "copy",
                                style = actionStyle,
                                modifier = Modifier
                                    .clickable {
                                        AltronRawCodeActions.copyRaw(context, rawText)
                                    }
                                    .padding(vertical = 1.dp)
                            )
                            Text(
                                text = "share",
                                style = actionStyle,
                                modifier = Modifier
                                    .clickable {
                                        AltronRawCodeActions.shareRaw(context, rawText)
                                    }
                                    .padding(vertical = 1.dp)
                            )
                            Text(
                                text = "save",
                                style = actionStyle,
                                modifier = Modifier
                                    .clickable {
                                        AltronRawCodeActions.downloadRaw(
                                            context = context,
                                            text = rawText,
                                            extension = item.suggestedExtension
                                        )
                                    }
                                    .padding(vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun ScanActionBar(
    accentColor: Color,
    isScanning: Boolean,
    lastResult: String,
    onCameraScan: () -> Unit,
    onFileScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    val style = TextStyle(
        color = accentColor,
        fontSize = 11.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        shadow = Shadow(
            color = Color.Black.copy(alpha = 0.75f),
            offset = Offset(0f, 1f),
            blurRadius = 2f
        )
    )

    Column(
        modifier = modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = if (isScanning) "scan:busy" else "scan:cam",
                style = style,
                modifier = Modifier
                    .clickable(onClick = onCameraScan)
                    .padding(vertical = 1.dp)
            )
            Text(
                text = "scan:file",
                style = style,
                modifier = Modifier
                    .clickable(onClick = onFileScan)
                    .padding(vertical = 1.dp)
            )
        }
        if (lastResult.isNotBlank()) {
            Text(
                text = "> $lastResult",
                style = style.copy(fontSize = 10.sp, color = accentColor.copy(alpha = 0.85f))
            )
        }
    }
}

@Composable
fun AltronParticleScreen(
    modifier: Modifier = Modifier,
    onScanImageUri: ((Uri, String) -> Unit)? = null
) {
    val uiState by AltronBrandBridge.uiState.collectAsState()
    val config = uiState.config

    val particles = remember(config.particleCount) {
        createGalaxyParticles(config.particleCount)
    }

    val entryAnim = remember { Animatable(0f) }
    var rotationAngle by remember { mutableStateOf(0f) }
    var zoomScale by remember { mutableStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var timeSec by remember { mutableStateOf(0f) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            AltronBrandBridge.setScanningState(false, "FILE_LOADED")
            AltronBrandBridge.pushMessage("> SCAN: FILE ATTACHED", extension = "txt")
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
            AltronBrandBridge.pushMessage("> SCAN: CAMERA FRAME READY", extension = "txt")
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
                    val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    timeSec += dt
                    if (entryAnim.value >= 0.99f) {
                        rotationAngle += dt * (0.22f + uiState.voiceLevel * 0.45f)
                    }
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(config.minZoom, config.maxZoom) {
                detectTransformGestures { _, pan, zoom, _ ->
                    zoomScale = (zoomScale * zoom).coerceIn(config.minZoom, config.maxZoom)
                    panOffset += pan
                }
            }
    ) {
        GalaxyCanvasLayer(
            particles = particles,
            config = config,
            entryProgress = entryAnim.value,
            rotationAngle = rotationAngle,
            zoomScale = zoomScale,
            panOffset = panOffset,
            voiceLevel = uiState.voiceLevel,
            timeSec = timeSec,
            modifier = Modifier.fillMaxSize()
        )

        ScanActionBar(
            accentColor = config.hackTextColor,
            isScanning = uiState.isScanning,
            lastResult = uiState.lastScanResult,
            onCameraScan = {
                AltronBrandBridge.setScanningState(true, "OPEN_CAM")
                cameraLauncher.launch(null)
            },
            onFileScan = {
                AltronBrandBridge.setScanningState(true, "OPEN_FILE")
                galleryLauncher.launch("*/*")
            },
            modifier = Modifier.align(Alignment.TopStart)
        )

        HackStackOverlay(
            messages = uiState.messages,
            textColor = config.hackTextColor,
            modifier = Modifier.align(Alignment.BottomStart)
        )
    }
}
object AltronBrainConnector {

    fun bindBrand(
        brandId: String,
        particleColor: Color? = null,
        sparkColor: Color? = null,
        hackTextColor: Color? = null,
        fogCoreColor: Color? = null,
        fogEdgeColor: Color? = null
    ) {
        AltronBrandBridge.updateBrandConfig { current ->
            current.copy(
                brandId = brandId,
                particleColor = particleColor ?: current.particleColor,
                sparkColor = sparkColor ?: current.sparkColor,
                hackTextColor = hackTextColor ?: current.hackTextColor,
                fogCoreColor = fogCoreColor ?: current.fogCoreColor,
                fogEdgeColor = fogEdgeColor ?: current.fogEdgeColor
            )
        }
        AltronBrandBridge.pushMessage("> BRAND_SYNC: $brandId ACTIVE", extension = "kt")
    }

    fun emitFromBrain(
        replyOrCode: String,
        isCode: Boolean = false,
        extension: String = "kt",
        voiceAmplitude: Float? = null
    ) {
        voiceAmplitude?.let { AltronBrandBridge.updateVoiceLevel(it) }
        AltronBrandBridge.pushMessage(
            text = replyOrCode,
            isCodeBlock = isCode,
            extension = extension
        )
    }

    fun syncVoiceAmplitude(level: Float) {
        AltronBrandBridge.updateVoiceLevel(level)
    }
}
