package com.example.model

import android.graphics.BitmapFactory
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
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
    val phase: Float,
    val isHub: Boolean,
    val isGoldHub: Boolean,
    val size: Float,
    val seed: Float
)

private data class FilamentEdge(
    val a: Int,
    val b: Int,
    val weight: Float,
    val golden: Boolean
)

private class WebRenderBuffers(capacity: Int, edgeCount: Int) {
    val sx = FloatArray(capacity)
    val sy = FloatArray(capacity)
    val depth = FloatArray(capacity)
    val violetDust = ArrayList<Offset>(capacity * 2 + edgeCount * 6)
    val goldDust = ArrayList<Offset>(capacity / 2 + edgeCount * 4)
    val hubs = IntArray(256)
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
    particleDensity: Float = 1.25f,
    onMicClick: () -> Unit,
    onRestClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val baseBitmap: ImageBitmap? = remember(context) {
        runCatching {
            val resId = context.resources.getIdentifier("cosmic_web_base", "drawable", context.packageName)
            if (resId != 0) {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeResource(context.resources, resId, opts)?.asImageBitmap()
            } else {
                null
            }
        }.getOrNull()
    }

    var panX by rememberSaveable { mutableFloatStateOf(0f) }
    var panY by rememberSaveable { mutableFloatStateOf(0f) }
    var pitch by rememberSaveable { mutableFloatStateOf(0.18f) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.06f) }
    var sparkTrigger by remember { mutableStateOf(false) }

    val activeSpeech = isListening || voiceLevel > 0.05f
    val clampedVoice = voiceLevel.coerceIn(0f, 1f)
    val latestSpeech by rememberUpdatedState(activeSpeech)
    val latestVoice by rememberUpdatedState(clampedVoice)

    val clock = remember { WebClock() }
    var frameTime by remember { mutableFloatStateOf(0f) }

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
            animationSpec = tween(durationMillis = 18_000, easing = FastOutSlowInEasing)
        )
    }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val speed = if (latestSpeech) 1.20f + latestVoice * 0.28f else 1f
                    clock.elapsed += dt * 0.50f * speed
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

    val nodeCount = (1600 * particleDensity.coerceIn(0.6f, 1.8f)).toInt().coerceIn(900, 2800)
    val cosmos = remember(nodeCount) { buildPhotoCosmicWeb(nodeCount) }
    val buffers = remember(cosmos.first.size, cosmos.second.size) {
        WebRenderBuffers(cosmos.first.size, cosmos.second.size)
    }
    val assembly = assemblyAnim.value

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF04030D))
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
                                    zoom = (zoom * (dist / prevDist)).coerceIn(0.6f, 20f)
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
                                    panX = (panX + dx * 0.65f).coerceIn(-480f, 480f)
                                    panY = (panY + dy * 0.65f).coerceIn(-480f, 480f)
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
            val zoomClamped = zoom.coerceIn(0.6f, 20f)

            val cx = size.width * 0.5f + panX * 0.25f
            val cy = size.height * 0.5f + panY * 0.25f
            val burstWave = if (clock.sparkBurst >= 0f) sin((clock.sparkBurst / 2.2f) * PI.toFloat()) else 0f
            val scale = maxDim * 0.66f * zoomClamped * (1f + burstWave * 0.04f)

            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF050412), Color(0xFF120A2C), Color(0xFF04030E))
                )
            )

            if (baseBitmap != null) {
                val imgW = baseBitmap.width.toFloat()
                val imgH = baseBitmap.height.toFloat()
                val fitScale = maxOf(size.width / imgW, size.height / imgH) *
                    (0.96f + 0.06f * (zoomClamped - 1f).coerceIn(0f, 2.5f))
                val drawW = (imgW * fitScale).toInt().coerceAtLeast(1)
                val drawH = (imgH * fitScale).toInt().coerceAtLeast(1)
                val ox = ((size.width - drawW) * 0.5f + panX * 0.18f + cos(t * 0.15f) * 14f).toInt()
                val oy = ((size.height - drawH) * 0.5f + panY * 0.18f + sin(t * 0.12f) * 14f).toInt()
                drawImage(
                    image = baseBitmap,
                    dstOffset = IntOffset(ox, oy),
                    dstSize = IntSize(drawW, drawH),
                    alpha = (0.72f * (0.4f + 0.6f * assembly)).coerceIn(0.15f, 0.85f)
                )
            }

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFF8E1).copy(alpha = 0.20f),
                        Color(0xFF7E57C2).copy(alpha = 0.16f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = maxDim * 0.58f
                ),
                radius = maxDim * 0.58f,
                center = Offset(cx, cy),
                blendMode = BlendMode.Screen
            )

            val cosP = cos(pitch)
            val sinP = sin(pitch)
            val spinY = t * 0.07f
            val cosY = cos(spinY)
            val sinY = sin(spinY)

            buffers.violetDust.clear()
            buffers.goldDust.clear()
            buffers.hubCount = 0

            for (i in nodes.indices) {
                val n = nodes[i]
                val span = (1f - n.delay).coerceAtLeast(0.1f)
                val localT = ((assembly - n.delay) / span).coerceIn(0f, 1f)
                val ease = localT * localT * (3f - 2f * localT)

                val ang = n.orbitAngle + t * n.orbitSpeed
                val orbitAmp = if (n.isHub) 0.025f else 0.045f
                val tx = n.x + cos(ang) * orbitAmp
                val ty = n.y + sin(t * 0.5f + n.phase) * 0.02f
                val tz = n.z + sin(ang) * orbitAmp

                val rem = 1f - ease
                val px = n.startX * rem + tx * ease
                val py = n.startY * rem + ty * ease
                val pz = n.startZ * rem + tz * ease

                val rx = px * cosY - pz * sinY
                val rz1 = px * sinY + pz * cosY
                val ry = py * cosP - rz1 * sinP
                val rz = py * sinP + rz1 * cosP

                val persp = (1.65f / (1.65f + rz * 0.24f)).coerceIn(0.45f, 2.0f)
                val sx = cx + rx * scale * persp
                val sy = cy + ry * scale * persp

                buffers.sx[i] = sx
                buffers.sy[i] = sy
                buffers.depth[i] = persp

                val p1 = Offset(sx, sy)
                val p2 = Offset(sx + cos(n.phase + t * 0.3f) * 2.2f, sy + sin(n.phase + t * 0.3f) * 2.2f)
                val p3 = Offset(sx - sin(n.phase + t * 0.25f) * 3.4f, sy + cos(n.phase + t * 0.25f) * 3.4f)
                if (n.isGoldHub || i % 6 == 0) {
                    buffers.goldDust.add(p1)
                    buffers.goldDust.add(p2)
                } else {
                    buffers.violetDust.add(p1)
                    buffers.violetDust.add(p2)
                    buffers.violetDust.add(p3)
                }

                if (n.isHub && buffers.hubCount < buffers.hubs.size) {
                    buffers.hubs[buffers.hubCount++] = i
                }
            }
                        val webFade = (0.35f + 0.65f * assembly) * (1f / (1f + (zoomClamped - 5.0f).coerceAtLeast(0f) * 0.16f))
            if (webFade > 0.04f) {
                for (idx in edges.indices) {
                    val e = edges[idx]
                    val pA = Offset(buffers.sx[e.a], buffers.sy[e.a])
                    val pB = Offset(buffers.sx[e.b], buffers.sy[e.b])
                    val wave = sin(t * 1.1f + idx * 0.45f) * 8f
                    val ctrl = Offset((pA.x + pB.x) * 0.5f + wave * 0.35f, (pA.y + pB.y) * 0.5f - wave * 0.35f)

                    val col = if (e.golden) Color(0xFFFFD54F) else Color(0xFF7C8CFF)
                    drawLine(
                        col.copy(alpha = (0.28f * e.weight * webFade).coerceIn(0.05f, 0.42f)),
                        pA, ctrl, 1.3f, StrokeCap.Round, BlendMode.Screen
                    )
                    drawLine(
                        col.copy(alpha = (0.22f * e.weight * webFade).coerceIn(0.04f, 0.34f)),
                        ctrl, pB, 1.1f, StrokeCap.Round, BlendMode.Screen
                    )

                    val steps = 5
                    val flowShift = (t * 0.22f + idx * 0.13f) % 1f
                    for (s in 1..steps) {
                        val u = ((s.toFloat() / (steps + 1)) + flowShift) % 1f
                        val inv = 1f - u
                        val qx = inv * inv * pA.x + 2f * inv * u * ctrl.x + u * u * pB.x
                        val qy = inv * inv * pA.y + 2f * inv * u * ctrl.y + u * u * pB.y
                        val jitter = sin(t * 2.4f + idx * 1.7f + s * 2.1f) * 3.2f
                        val pt = Offset(qx + jitter * 0.5f, qy - jitter * 0.5f)
                        if (e.golden || s == steps / 2) {
                            buffers.goldDust.add(pt)
                        } else {
                            buffers.violetDust.add(pt)
                        }
                    }

                    val sparkPos = (t * 1.05f + idx * 0.19f) % 1f
                    val pulse = sin(sparkPos * PI.toFloat())
                    if (pulse > 0.75f || burstWave > 0.25f) {
                        val sp = Offset(pA.x + (pB.x - pA.x) * sparkPos, pA.y + (pB.y - pA.y) * sparkPos)
                        drawCircle(Color(0xFF40C4FF).copy(alpha = 0.45f), 9f, sp, blendMode = BlendMode.Screen)
                        drawCircle(Color(0xFFFFFFFF).copy(alpha = 0.94f), 3f, sp, blendMode = BlendMode.Screen)
                    }
                }
            }

            val starStroke = (1.65f * sqrt(zoomClamped.coerceIn(0.6f, 4.2f))).coerceIn(1.3f, 3.8f)
            drawPoints(
                points = buffers.violetDust,
                pointMode = PointMode.Points,
                color = Color(0xFFB39DDB).copy(alpha = 0.80f),
                strokeWidth = starStroke,
                cap = StrokeCap.Round
            )
            drawPoints(
                points = buffers.goldDust,
                pointMode = PointMode.Points,
                color = Color(0xFFFFE082).copy(alpha = 0.88f),
                strokeWidth = (starStroke * 1.15f).coerceAtLeast(1.6f),
                cap = StrokeCap.Round
            )

            val margin = maxDim * 0.75f
            for (h in 0 until buffers.hubCount) {
                val i = buffers.hubs[h]
                val sx = buffers.sx[i]
                val sy = buffers.sy[i]
                if (sx < -margin || sx > size.width + margin || sy < -margin || sy > size.height + margin) continue

                val n = nodes[i]
                val persp = buffers.depth[i]
                val center = Offset(sx, sy)
                val baseR = (n.size * persp * sqrt(zoomClamped.coerceIn(0.7f, 6.0f))).coerceIn(7f, 88f)
                val spin = t * (1.1f + n.orbitSpeed * 1.8f) + n.phase

                val wavePhase = (t * 0.42f + n.seed) % 1f
                val waveR = baseR * (0.4f + wavePhase * 2.5f)
                val waveAlpha = (1f - wavePhase) * (1f - wavePhase) * 0.40f
                if (waveAlpha > 0.03f) {
                    drawCircle(
                        color = Color(0xFF40C4FF).copy(alpha = waveAlpha),
                        radius = waveR,
                        center = center,
                        style = Stroke(width = (1.7f * (1f - wavePhase) + 0.7f)),
                        blendMode = BlendMode.Screen
                    )
                }

                val tint = if (n.isGoldHub) Color(0xFFFFD54F) else Color(0xFF7986CB)
                drawFilamentGalaxy(center, baseR, spin, tint)
            }
        }

        // Top clean status text without box, border, or ring
        Text(
            text = statusText,
            color = Color(0xFFD1C4E9),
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
private fun DrawScope.drawFilamentGalaxy(center: Offset, radius: Float, spin: Float, tint: Color) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFFFF8E1).copy(alpha = 0.50f), tint.copy(alpha = 0.24f), Color.Transparent),
            center = center,
            radius = radius * 1.5f
        ),
        radius = radius * 1.5f,
        center = center,
        blendMode = BlendMode.Screen
    )
    for (arm in 0..1) {
        val base = spin + arm * PI.toFloat()
        var prev = center
        for (step in 1..5) {
            val f = step / 5f
            val r = radius * f
            val th = base + f * 2.7f
            val pt = Offset(center.x + cos(th) * r, center.y + sin(th) * r * 0.52f)
            drawLine(
                tint.copy(alpha = (0.72f * (1f - f * 0.65f)).coerceIn(0.06f, 0.82f)),
                prev, pt, 1.5f, StrokeCap.Round, BlendMode.Screen
            )
            prev = pt
        }
    }
}

private fun buildPhotoCosmicWeb(nodeCount: Int): Pair<List<FilamentNode>, List<FilamentEdge>> {
    val nodes = ArrayList<FilamentNode>(nodeCount)
    var seed = 20261221L
    fun rand(): Float {
        seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL
        return seed.toFloat() / 0xFFFFFFFFL.toFloat()
    }

    val hubs = ArrayList<Int>(256)
    for (i in 0 until nodeCount) {
        val isHub = (i % 12 == 0)
        val isGoldHub = isHub && ((i / 12) % 3 == 0)

        val theta = rand() * (2.0 * PI).toFloat()
        val phi = (rand() * 2f - 1f) * (PI.toFloat() * 0.49f)
        val r = 0.08f + sqrt(rand()) * 1.25f
        val x = cos(phi) * cos(theta) * r * 0.85f
        val y = sin(phi) * r * 1.28f
        val z = cos(phi) * sin(theta) * r * 0.85f

        val spread = 2.4f + rand() * 1.8f
        nodes.add(
            FilamentNode(
                x = x, y = y, z = z,
                startX = cos(theta + i) * spread,
                startY = sin(phi * 1.3f + i) * spread * 1.2f,
                startZ = sin(theta - i) * spread,
                delay = (rand() * 0.55f).coerceIn(0f, 0.55f),
                orbitAngle = theta,
                orbitSpeed = (0.20f + rand() * 0.45f) * if (i % 2 == 0) 1f else -1f,
                phase = rand() * (2.0 * PI).toFloat(),
                isHub = isHub,
                isGoldHub = isGoldHub,
                size = if (isHub) 5.5f + rand() * 4.5f else 1.2f,
                seed = rand()
            )
        )
        if (isHub && hubs.size < 256) hubs.add(i)
    }

    val edges = ArrayList<FilamentEdge>(hubs.size * 2)
    for (idx in hubs.indices) {
        val a = hubs[idx]
        val nA = nodes[a]
        var bestB = -1
        var secondB = -1
        var bestD = Float.MAX_VALUE
        var secondD = Float.MAX_VALUE

        for (j in hubs.indices) {
            if (idx == j) continue
            val b = hubs[j]
            val nB = nodes[b]
            val dx = nB.x - nA.x
            val dy = nB.y - nA.y
            val dz = nB.z - nA.z
            val dSq = dx * dx + dy * dy + dz * dz
            if (dSq < bestD) {
                secondD = bestD; secondB = bestB; bestD = dSq; bestB = b
            } else if (dSq < secondD) {
                secondD = dSq; secondB = b
            }
        }
        if (bestB != -1 && a < bestB) {
            edges.add(FilamentEdge(a, bestB, 1.0f, nA.isGoldHub || nodes[bestB].isGoldHub))
        }
        if (secondB != -1 && a < secondB) {
            edges.add(FilamentEdge(a, secondB, 0.65f, false))
        }
    }

    return nodes to edges
}
