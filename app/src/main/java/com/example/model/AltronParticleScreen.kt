package com.example.model

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private data class FilamentNode(
    val x: Float,
    val y: Float,
    val z: Float,
    val startX: Float,
    val startY: Float,
    val startZ: Float,
    val delay: Float,
    val orbitAngle: Float,
    val orbitSpeed: Float,
    val spinSpeed: Float,
    val phase: Float,
    val isHub: Boolean,
    val hubKind: Int,
    val size: Float,
    val seed: Float
)

private data class FilamentEdge(
    val a: Int,
    val b: Int,
    val weight: Float,
    val golden: Boolean
)

private class GalaxySpriteBank(
    val heroSpiral: ImageBitmap,
    val violetGalaxy: ImageBitmap,
    val goldGalaxy: ImageBitmap,
    val roseGalaxy: ImageBitmap,
    val fogCloud: ImageBitmap
)

private class WebRenderBuffers(capacity: Int, edgeCount: Int) {
    val sx = FloatArray(capacity)
    val sy = FloatArray(capacity)
    val depth = FloatArray(capacity)
    val violetDust = ArrayList<Offset>(capacity * 3 + edgeCount * 12)
    val goldDust = ArrayList<Offset>(capacity + edgeCount * 7)
    val roseDust = ArrayList<Offset>(capacity + edgeCount * 5)
    val hubs = IntArray(512)
    var hubCount = 0
}

private class WebClock {
    var elapsed: Float = 0f
    var sparkBurst: Float = -1f
}

@Composable
fun AltronParticleScreen(
    statusText: String,
    isListening: Boolean = false,
    voiceLevel: Float = 0f,
    particleDensity: Float = 1.55f,
    onMicClick: () -> Unit,
    onRestClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var panX by rememberSaveable { mutableFloatStateOf(0f) }
    var panY by rememberSaveable { mutableFloatStateOf(0f) }
    var pitch by rememberSaveable { mutableFloatStateOf(0.16f) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.08f) }
    var sparkTrigger by remember { mutableStateOf(false) }

    val activeSpeech = isListening || voiceLevel > 0.05f
    val clampedVoice = voiceLevel.coerceIn(0f, 1f)
    val latestSpeech by rememberUpdatedState(activeSpeech)
    val latestVoice by rememberUpdatedState(clampedVoice)

    val clock = remember { WebClock() }
    var frameTime by remember { mutableFloatStateOf(0f) }

    val sprites = remember {
        GalaxySpriteBank(
            heroSpiral = createSpiralGalaxyBitmap(
                sizePx = 512,
                arms = 4,
                coreColor = android.graphics.Color.argb(255, 255, 248, 225),
                armColor = android.graphics.Color.argb(235, 148, 172, 255),
                accentColor = android.graphics.Color.argb(215, 255, 208, 128),
                flare = true
            ),
            violetGalaxy = createSpiralGalaxyBitmap(
                sizePx = 256,
                arms = 3,
                coreColor = android.graphics.Color.argb(245, 240, 236, 255),
                armColor = android.graphics.Color.argb(220, 126, 140, 255),
                accentColor = android.graphics.Color.argb(180, 196, 134, 255),
                flare = false
            ),
            goldGalaxy = createSpiralGalaxyBitmap(
                sizePx = 256,
                arms = 3,
                coreColor = android.graphics.Color.argb(255, 255, 250, 226),
                armColor = android.graphics.Color.argb(225, 255, 202, 92),
                accentColor = android.graphics.Color.argb(185, 255, 148, 178),
                flare = true
            ),
            roseGalaxy = createSpiralGalaxyBitmap(
                sizePx = 256,
                arms = 2,
                coreColor = android.graphics.Color.argb(245, 255, 232, 244),
                armColor = android.graphics.Color.argb(220, 244, 122, 182),
                accentColor = android.graphics.Color.argb(185, 148, 163, 255),
                flare = false
            ),
            fogCloud = createFogCloudBitmap(sizePx = 384)
        )
    }

    LaunchedEffect(sparkTrigger) {
        if (sparkTrigger) {
            clock.sparkBurst = 0f
            sparkTrigger = false
        }
    }

    val assemblyAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        assemblyAnim.snapTo(0f)
        assemblyAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 8_500, easing = FastOutSlowInEasing)
        )
    }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val speed = if (latestSpeech) 1.25f + latestVoice * 0.35f else 1f
                    clock.elapsed += dt * 0.45f * speed
                    if (clock.sparkBurst >= 0f) {
                        clock.sparkBurst += dt
                        if (clock.sparkBurst > 2.2f) clock.sparkBurst = -1f
                    }
                    frameTime = clock.elapsed
                }
                lastNanos = nanos
            }
        }
    }

    val nodeCount = (2800 * particleDensity.coerceIn(0.8f, 1.8f)).toInt().coerceIn(1800, 4600)
    val cosmos = remember(nodeCount) { buildCosmicWeb(nodeCount) }
    val buffers = remember(cosmos.first.size, cosmos.second.size) {
        WebRenderBuffers(cosmos.first.size, cosmos.second.size)
    }
    val assembly = assemblyAnim.value

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { sparkTrigger = true })
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var prevDist = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        when {
                            pressed.size >= 2 -> {
                                val dx = pressed[1].position.x - pressed[0].position.x
                                val dy = pressed[1].position.y - pressed[0].position.y
                                val dist = sqrt(dx * dx + dy * dy)
                                if (prevDist > 1f && dist > 1f) {
                                    zoom = (zoom * (dist / prevDist)).coerceIn(0.55f, 20f)
                                }
                                prevDist = dist
                                pressed.forEach { it.consume() }
                            }
                            pressed.size == 1 -> {
                                prevDist = 0f
                                val c = pressed[0]
                                val dx = c.position.x - c.previousPosition.x
                                val dy = c.position.y - c.previousPosition.y
                                if (dx != 0f || dy != 0f) {
                                    panX = (panX + dx * 0.65f).coerceIn(-560f, 560f)
                                    panY = (panY + dy * 0.65f).coerceIn(-560f, 560f)
                                    pitch = (pitch + dy * 0.002f).coerceIn(-0.75f, 0.75f)
                                    c.consume()
                                }
                            }
                            else -> prevDist = 0f
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val t = frameTime
            val nodes = cosmos.first
            val edges = cosmos.second
            val maxDim = maxOf(size.width, size.height)
            val zoomClamped = zoom.coerceIn(0.55f, 20f)

            val cx = size.width * 0.5f + panX * 0.25f
            val cy = size.height * 0.5f + panY * 0.25f
            val burstWave = if (clock.sparkBurst >= 0f) sin((clock.sparkBurst / 2.2f) * PI.toFloat()) else 0f

            val zoomOutFactor = 1.95f - 0.85f * assembly
            val scale = maxDim * 1.05f * zoomClamped * zoomOutFactor * (1f + burstWave * 0.03f)

            drawRect(color = Color(0xFF000000))

            val cosP = cos(pitch)
            val sinP = sin(pitch)
            val spinY = t * 0.11f
            val cosY = cos(spinY)
            val sinY = sin(spinY)

            buffers.violetDust.clear()
            buffers.goldDust.clear()
            buffers.roseDust.clear()
            buffers.hubCount = 0

            for (i in nodes.indices) {
                val n = nodes[i]
                val span = (1f - n.delay).coerceAtLeast(0.15f)
                val localT = ((assembly - n.delay) / span).coerceIn(0f, 1f)
                val ease = localT * localT * (3f - 2f * localT)

                val ang = n.orbitAngle + t * n.orbitSpeed
                val orbitAmp = if (n.isHub) 0.035f else 0.055f
                val tx = n.x + cos(ang) * orbitAmp
                val ty = n.y + sin(ang * 0.7f + n.phase) * 0.025f
                val tz = n.z + sin(ang) * orbitAmp

                val rem = 1f - ease
                val px = n.startX * rem + tx * ease
                val py = n.startY * rem + ty * ease
                val pz = n.startZ * rem + tz * ease

                val rx = px * cosY - pz * sinY
                val rz1 = px * sinY + pz * cosY
                val ry = py * cosP - rz1 * sinP
                val rz = py * sinP + rz1 * cosP

                val persp = (1.72f / (1.72f + rz * 0.20f)).coerceIn(0.45f, 2.0f)
                val sx = cx + rx * scale * persp
                val sy = cy + ry * scale * persp

                buffers.sx[i] = sx
                buffers.sy[i] = sy
                buffers.depth[i] = persp

                val p1 = Offset(sx, sy)
                val p2 = Offset(
                    sx + cos(ang + n.phase) * 2.8f,
                    sy + sin(ang + n.phase) * 2.8f
                )
                when {
                    n.hubKind == 1 || i % 5 == 0 -> {
                        buffers.goldDust.add(p1)
                        buffers.goldDust.add(p2)
                    }
                    n.hubKind == 2 || i % 7 == 0 -> {
                        buffers.roseDust.add(p1)
                        buffers.roseDust.add(p2)
                    }
                    else -> {
                        buffers.violetDust.add(p1)
                        buffers.violetDust.add(p2)
                    }
                }

                if (n.isHub && buffers.hubCount < buffers.hubs.size) {
                    buffers.hubs[buffers.hubCount++] = i
                }
            }
                        val fogRadius = maxDim * 0.88f
            val fogDriftA = (t * 14f) % 360f
            val fogDriftB = (t * 9f + 120f) % 360f
            drawRotatedSprite(
                bitmap = sprites.fogCloud,
                center = Offset(cx - maxDim * 0.14f, cy - maxDim * 0.10f),
                radius = fogRadius,
                degrees = fogDriftA,
                alpha = 0.34f
            )
            drawRotatedSprite(
                bitmap = sprites.fogCloud,
                center = Offset(cx + maxDim * 0.18f, cy + maxDim * 0.16f),
                radius = fogRadius * 0.92f,
                degrees = fogDriftB,
                alpha = 0.28f
            )

            val webFade = (0.35f + 0.65f * assembly) * (1f / (1f + (zoomClamped - 5.0f).coerceAtLeast(0f) * 0.12f))
            if (webFade > 0.04f) {
                for (idx in edges.indices) {
                    val e = edges[idx]
                    val pA = Offset(buffers.sx[e.a], buffers.sy[e.a])
                    val pB = Offset(buffers.sx[e.b], buffers.sy[e.b])
                    val flowPhase = t * 1.15f + idx * 0.37f
                    val wave = sin(flowPhase) * 18f
                    val ctrl = Offset(
                        (pA.x + pB.x) * 0.5f + wave * 0.35f,
                        (pA.y + pB.y) * 0.5f - wave * 0.35f
                    )

                    val strandColor = if (e.golden) Color(0xFFFFD54F) else Color(0xFF9FA8FF)
                    drawLine(
                        color = strandColor.copy(alpha = (0.24f * e.weight * webFade).coerceIn(0.05f, 0.36f)),
                        start = pA,
                        end = ctrl,
                        strokeWidth = 3.8f,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.Screen
                    )
                    drawLine(
                        color = strandColor.copy(alpha = (0.19f * e.weight * webFade).coerceIn(0.04f, 0.28f)),
                        start = ctrl,
                        end = pB,
                        strokeWidth = 3.2f,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.Screen
                    )
                    drawLine(
                        color = Color(0xFFEDE7F6).copy(alpha = (0.36f * e.weight * webFade).coerceIn(0.07f, 0.50f)),
                        start = pA,
                        end = ctrl,
                        strokeWidth = 1.15f,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.Screen
                    )
                    drawLine(
                        color = Color(0xFFEDE7F6).copy(alpha = (0.28f * e.weight * webFade).coerceIn(0.05f, 0.40f)),
                        start = ctrl,
                        end = pB,
                        strokeWidth = 1.0f,
                        cap = StrokeCap.Round,
                        blendMode = BlendMode.Screen
                    )

                    val steps = 8
                    val flowShift = (t * 0.24f + idx * 0.13f) % 1f
                    for (s in 1..steps) {
                        val u = ((s.toFloat() / (steps + 1)) + flowShift) % 1f
                        val inv = 1f - u
                        val qx = inv * inv * pA.x + 2f * inv * u * ctrl.x + u * u * pB.x
                        val qy = inv * inv * pA.y + 2f * inv * u * ctrl.y + u * u * pB.y
                        val scatter = sin(flowPhase * 1.4f + s * 2.3f) * 10f
                        val pt = Offset(qx + scatter * 0.6f, qy - scatter * 0.5f)
                        when {
                            e.golden || s == steps / 2 -> buffers.goldDust.add(pt)
                            s % 3 == 0 -> buffers.roseDust.add(pt)
                            else -> buffers.violetDust.add(pt)
                        }
                    }

                    val sparkPos = (t * 1.05f + idx * 0.19f) % 1f
                    val pulse = sin(sparkPos * PI.toFloat())
                    if (pulse > 0.78f || burstWave > 0.25f) {
                        val sp = Offset(pA.x + (pB.x - pA.x) * sparkPos, pA.y + (pB.y - pA.y) * sparkPos)
                        drawCircle(Color(0xFF82B1FF).copy(alpha = 0.34f), 7.5f, sp, blendMode = BlendMode.Screen)
                        drawCircle(Color(0xFFFFFFFF).copy(alpha = 0.92f), 2.3f, sp, blendMode = BlendMode.Screen)
                    }
                }
            }

            val starStroke = (1.75f * sqrt(zoomClamped.coerceIn(0.6f, 4.2f))).coerceIn(1.3f, 3.6f)
            drawPoints(
                points = buffers.violetDust,
                pointMode = PointMode.Points,
                color = Color(0xFFC5CAE9).copy(alpha = 0.88f),
                strokeWidth = starStroke,
                cap = StrokeCap.Round
            )
            drawPoints(
                points = buffers.roseDust,
                pointMode = PointMode.Points,
                color = Color(0xFFF48FB1).copy(alpha = 0.84f),
                strokeWidth = (starStroke * 1.05f).coerceAtLeast(1.5f),
                cap = StrokeCap.Round
            )
            drawPoints(
                points = buffers.goldDust,
                pointMode = PointMode.Points,
                color = Color(0xFFFFE082).copy(alpha = 0.95f),
                strokeWidth = (starStroke * 1.15f).coerceAtLeast(1.6f),
                cap = StrokeCap.Round
            )

            val margin = maxDim * 0.80f
            for (h in 0 until buffers.hubCount) {
                val i = buffers.hubs[h]
                val sx = buffers.sx[i]
                val sy = buffers.sy[i]
                if (sx < -margin || sx > size.width + margin || sy < -margin || sy > size.height + margin) continue

                val n = nodes[i]
                val persp = buffers.depth[i]
                val center = Offset(sx, sy)
                val baseR = (n.size * persp * sqrt(zoomClamped.coerceIn(0.7f, 6.0f))).coerceIn(16f, 118f)
                val spinDeg = ((t * n.spinSpeed * 57.3f + n.phase * 57.3f) % 360f)

                val wavePhase = (t * 0.34f + n.seed) % 1f
                val waveAlpha = (1f - wavePhase) * (1f - wavePhase) * 0.16f
                if (waveAlpha > 0.03f) {
                    drawCircle(
                        color = Color(0xFF64B5F6).copy(alpha = waveAlpha),
                        radius = baseR * (0.55f + wavePhase * 1.85f),
                        center = center,
                        style = Stroke(width = 1.0f),
                        blendMode = BlendMode.Screen
                    )
                }

                val sprite = when (n.hubKind) {
                    1 -> sprites.goldGalaxy
                    2 -> sprites.roseGalaxy
                    else -> sprites.violetGalaxy
                }
                drawRotatedSprite(
                    bitmap = sprite,
                    center = center,
                    radius = baseR * 1.35f,
                    degrees = spinDeg,
                    alpha = (0.82f + 0.18f * assembly).coerceIn(0.6f, 1f)
                )
            }

            val heroRadius = (maxDim * (0.40f - 0.18f * assembly) * sqrt(zoomClamped.coerceIn(0.7f, 2.5f)))
                .coerceIn(48f, 320f)
            drawRotatedSprite(
                bitmap = sprites.heroSpiral,
                center = Offset(cx, cy),
                radius = heroRadius,
                degrees = (t * 36f) % 360f,
                alpha = 0.96f
            )
        }

        // Top clean status text without box, border, or ring
        Text(
            text = statusText,
            color = Color(0xFFE8EAF6),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 46.dp, start = 20.dp, end = 20.dp)
        )

        // Bottom normal MIC & REST buttons without ring, glow, or border
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Button(
                onClick = onMicClick,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                    focusedElevation = 0.dp,
                    hoveredElevation = 0.dp,
                    disabledElevation = 0.dp
                ),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF262936),
                    contentColor = Color.White
                )
            ) {
                Text("MIC", color = Color.White, fontWeight = FontWeight.Medium)
            }
            Button(
                onClick = {
                    clock.sparkBurst = 0f
                    onRestClick()
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                    focusedElevation = 0.dp,
                    hoveredElevation = 0.dp,
                    disabledElevation = 0.dp
                ),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF1A1C24),
                    contentColor = Color.White
                )
            ) {
                Text("REST", color = Color.White, fontWeight = FontWeight.Medium)
            }
        }
    }
}
private fun DrawScope.drawRotatedSprite(
    bitmap: ImageBitmap,
    center: Offset,
    radius: Float,
    degrees: Float,
    alpha: Float
) {
    val side = (radius * 2f).toInt().coerceAtLeast(8)
    val left = (center.x - radius).toInt()
    val top = (center.y - radius).toInt()
    rotate(degrees = degrees, pivot = center) {
        drawImage(
            image = bitmap,
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(side, side),
            alpha = alpha,
            blendMode = BlendMode.Screen
        )
    }
}

private fun createFogCloudBitmap(sizePx: Int): ImageBitmap {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val cx = sizePx * 0.5f
    val cy = sizePx * 0.5f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    val puffs = listOf(
        Triple(0.0f, 0.0f, 0.48f) to intArrayOf(
            android.graphics.Color.argb(95, 110, 92, 210),
            android.graphics.Color.argb(38, 66, 52, 140),
            android.graphics.Color.TRANSPARENT
        ),
        Triple(-0.16f, 0.12f, 0.34f) to intArrayOf(
            android.graphics.Color.argb(72, 198, 108, 178),
            android.graphics.Color.argb(24, 110, 52, 130),
            android.graphics.Color.TRANSPARENT
        ),
        Triple(0.18f, -0.14f, 0.30f) to intArrayOf(
            android.graphics.Color.argb(66, 235, 186, 98),
            android.graphics.Color.argb(18, 140, 96, 42),
            android.graphics.Color.TRANSPARENT
        )
    )

    for ((pos, colors) in puffs) {
        val px = cx + pos.first * sizePx
        val py = cy + pos.second * sizePx
        val r = pos.third * sizePx
        paint.shader = RadialGradient(
            px, py, r, colors, floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(px, py, r, paint)
    }
    return bmp.asImageBitmap()
}

private fun createSpiralGalaxyBitmap(
    sizePx: Int,
    arms: Int,
    coreColor: Int,
    armColor: Int,
    accentColor: Int,
    flare: Boolean
): ImageBitmap {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val cx = sizePx * 0.5f
    val cy = sizePx * 0.5f
    val maxR = sizePx * 0.48f

    val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            cx,
            cy,
            maxR * 0.72f,
            intArrayOf(coreColor, armColor, android.graphics.Color.TRANSPARENT),
            floatArrayOf(0f, 0.36f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawCircle(cx, cy, maxR * 0.72f, corePaint)

    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        maskFilter = BlurMaskFilter(sizePx * 0.045f, BlurMaskFilter.Blur.NORMAL)
    }
    val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    var seed = (sizePx * 73856093L + arms * 19349663L) xor coreColor.toLong()
    fun rand(): Float {
        seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL
        return seed.toFloat() / 0xFFFFFFFFL.toFloat()
    }

    val samples = 150
    for (arm in 0 until arms) {
        val baseAngle = arm * (2.0 * PI / arms)
        var prevX = cx
        var prevY = cy

        for (s in 1..samples) {
            val t = s.toFloat() / samples
            val r = maxR * (t.toDouble().pow(0.82))
            val twist = 2.6 * ln(1.0 + t * 5.2)
            val theta = baseAngle + twist
            val x = (cx + cos(theta) * r).toFloat()
            val y = (cy + sin(theta) * r * 0.64f).toFloat()

            val falloff = exp(-t * 2.1f).coerceIn(0.05f, 1f)
            glowPaint.color = if (s % 5 == 0) accentColor else armColor
            glowPaint.alpha = (falloff * 135f).toInt().coerceIn(8, 175)
            glowPaint.strokeWidth = (sizePx * 0.055f * (1f - t * 0.55f)).coerceAtLeast(1.5f)
            canvas.drawLine(prevX, prevY, x, y, glowPaint)

            repeat(3) {
                val spread = (sizePx * 0.085f * (0.25f + t * 0.9f)) * (rand() - 0.5f) * 2f
                val sx = x + spread
                val sy = y + spread * 0.6f
                starPaint.color = when {
                    rand() > 0.72f -> coreColor
                    rand() > 0.4f -> accentColor
                    else -> armColor
                }
                starPaint.alpha = (falloff * (90f + rand() * 150f)).toInt().coerceIn(20, 255)
                canvas.drawCircle(sx, sy, (0.9f + rand() * 2.4f) * (sizePx / 256f), starPaint)
            }

            prevX = x
            prevY = y
        }
    }

    if (flare) {
        val flarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = coreColor
            alpha = 185
            strokeCap = Paint.Cap.ROUND
            maskFilter = BlurMaskFilter(sizePx * 0.015f, BlurMaskFilter.Blur.NORMAL)
        }
        val len = maxR * 0.55f
        flarePaint.strokeWidth = (sizePx * 0.012f).coerceAtLeast(1.5f)
        canvas.drawLine(cx - len, cy, cx + len, cy, flarePaint)
        canvas.drawLine(cx, cy - len * 0.85f, cx, cy + len * 0.85f, flarePaint)
    }

    return bmp.asImageBitmap()
}

private fun buildCosmicWeb(nodeCount: Int): Pair<List<FilamentNode>, List<FilamentEdge>> {
    val nodes = ArrayList<FilamentNode>(nodeCount)
    var seed = 20261221L
    fun rand(): Float {
        seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL
        return seed.toFloat() / 0xFFFFFFFFL.toFloat()
    }

    val hubs = ArrayList<Int>(512)
    for (i in 0 until nodeCount) {
        val isHub = (i % 9 == 0)
        val hubIndex = i / 9
        val hubKind = when {
            !isHub -> 0
            hubIndex % 4 == 0 -> 1
            hubIndex % 3 == 0 -> 2
            else -> 0
        }

        val theta = rand() * (2.0 * PI).toFloat()
        val phi = (rand() * 2f - 1f) * (PI.toFloat() * 0.49f)
        val r = 0.08f + sqrt(rand()) * 1.48f
        val x = cos(phi) * cos(theta) * r * 0.92f
        val y = sin(phi) * r * 1.38f
        val z = cos(phi) * sin(theta) * r * 0.92f

        val spread = 2.4f + rand() * 1.6f
        nodes.add(
            FilamentNode(
                x = x,
                y = y,
                z = z,
                startX = cos(theta + i) * spread,
                startY = sin(phi * 1.3f + i) * spread * 1.2f,
                startZ = sin(theta - i) * spread,
                delay = (rand() * 0.40f).coerceIn(0f, 0.40f),
                orbitAngle = theta,
                orbitSpeed = 0.16f + rand() * 0.24f,
                spinSpeed = 0.14f + rand() * 0.24f,
                phase = rand() * (2.0 * PI).toFloat(),
                isHub = isHub,
                hubKind = hubKind,
                size = if (isHub) 9.5f + rand() * 7.5f else 1.2f,
                seed = rand()
            )
        )
        if (isHub && hubs.size < 512) hubs.add(i)
    }

    val edges = ArrayList<FilamentEdge>(hubs.size * 3)
    for (idx in hubs.indices) {
        val a = hubs[idx]
        val nA = nodes[a]
        var bestB = -1; var secondB = -1; var thirdB = -1
        var bestD = Float.MAX_VALUE; var secondD = Float.MAX_VALUE; var thirdD = Float.MAX_VALUE

        for (j in hubs.indices) {
            if (idx == j) continue
            val b = hubs[j]
            val nB = nodes[b]
            val dx = nB.x - nA.x
            val dy = nB.y - nA.y
            val dz = nB.z - nA.z
            val dSq = dx * dx + dy * dy + dz * dz
            if (dSq < bestD) {
                thirdD = secondD; thirdB = secondB
                secondD = bestD; secondB = bestB
                bestD = dSq; bestB = b
            } else if (dSq < secondD) {
                thirdD = secondD; thirdB = secondB
                secondD = dSq; secondB = b
            } else if (dSq < thirdD) {
                thirdD = dSq; thirdB = b
            }
        }
        if (bestB != -1 && a < bestB) {
            edges.add(FilamentEdge(a, bestB, 1.0f, nA.hubKind == 1 || nodes[bestB].hubKind == 1))
        }
        if (secondB != -1 && a < secondB) {
            edges.add(FilamentEdge(a, secondB, 0.72f, false))
        }
        if (thirdB != -1 && a < thirdB) {
            edges.add(FilamentEdge(a, thirdB, 0.50f, false))
        }
    }

    return nodes to edges
}
