package com.example.model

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

private enum class BodyKind { PARTICLE, EARTH_CONTINENT, JUPITER_BANDED, ROCKY_GOLD }

private data class CoreNode(
    val baseX: Float, val baseY: Float, val baseZ: Float,
    val orbitRadius: Float, val orbitAngle: Float, val orbitSpeed: Float,
    val scatterAngle: Float, val scatterRadius: Float, val assembleDelay: Float,
    val edgeX: Float, val edgeY: Float, val edgeZ: Float,
    val size: Float, val phase: Float, val twinkleSpeed: Float,
    val isGalaxyDust: Boolean, val bodyKind: BodyKind,
    val bodyScale: Float, val bodySeed: Float, val tint: Color
)

private class RenderBuffers(capacity: Int) {
    val screenX = FloatArray(capacity)
    val screenY = FloatArray(capacity)
    val depths = FloatArray(capacity)
    val nodeEased = FloatArray(capacity)
    val snapBoost = FloatArray(capacity)
    val starPoints = ArrayList<Offset>(capacity)
    val hubIndices = IntArray(128)
    var hubCount = 0
}

private class MonotonicClock {
    var elapsed: Float = 0f
    var burstTimer: Float = -1f
}

@Composable
fun AltronParticleScreen(
    statusText: String,
    isListening: Boolean = false,
    voiceLevel: Float = 0f,
    onMicClick: () -> Unit,
    onRestClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var yaw by rememberSaveable { mutableFloatStateOf(0f) }
    var pitch by rememberSaveable { mutableFloatStateOf(0.62f) }
    var zoom by rememberSaveable { mutableFloatStateOf(1.05f) }
    var burstTrigger by remember { mutableStateOf(false) }

    val activeSpeech = isListening || voiceLevel > 0.05f
    val clampedVoice = voiceLevel.coerceIn(0f, 1f)
    val latestSpeech by rememberUpdatedState(activeSpeech)
    val latestVoice by rememberUpdatedState(clampedVoice)

    val clock = remember { MonotonicClock() }
    var frameClock by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(burstTrigger) {
        if (burstTrigger) { clock.burstTimer = 0f; burstTrigger = false }
    }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val speedBoost = if (latestSpeech) 1.32f + latestVoice * 0.42f else 1f
                    clock.elapsed += dt * 0.72f * speedBoost
                    if (clock.burstTimer >= 0f) {
                        clock.burstTimer += dt
                        if (clock.burstTimer > 2.5f) clock.burstTimer = -1f
                    }
                    frameClock = clock.elapsed
                }
                lastNanos = nanos
            }
        }
    }

    val assemblyAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        assemblyAnim.snapTo(0f)
        assemblyAnim.animateTo(1f, tween(2800, easing = FastOutSlowInEasing))
    }

    val nodes = remember { buildOpenBrainCoreNodes() }
    val buffers = remember(nodes.size) { RenderBuffers(nodes.size) }
    val twoPi = (2.0 * PI).toFloat()
    val assembly = assemblyAnim.value

    Box(
        modifier = modifier.fillMaxSize().background(Color(0xFF030408))
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { burstTrigger = true }) }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var prevZoomDist = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        when {
                            pressed.size >= 2 -> {
                                val d = hypotLike(pressed[1].position.x - pressed[0].position.x, pressed[1].position.y - pressed[0].position.y)
                                if (prevZoomDist > 1f && d > 1f) zoom = (zoom * (d / prevZoomDist)).coerceIn(0.5f, 22f)
                                prevZoomDist = d
                                pressed.forEach { it.consume() }
                            }
                            pressed.size == 1 -> {
                                prevZoomDist = 0f
                                val c = pressed[0]
                                val dx = c.position.x - c.previousPosition.x
                                val dy = c.position.y - c.previousPosition.y
                                if (dx != 0f || dy != 0f) {
                                    yaw = (yaw + dx * 0.012f) % (twoPi * 64f)
                                    pitch = (pitch + dy * 0.009f).coerceIn(-1.35f, 1.35f)
                                    c.consume()
                                }
                            }
                            else -> prevZoomDist = 0f
                        }
                    }
                }
            }
    ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
            val tNow = frameClock
            val centerX = size.width / 2f
            val centerY = size.height / 2f
            val minDim = minOf(size.width, size.height)
            val zoomFactor = zoom.coerceIn(0.5f, 22f)

            val pulse = if (latestSpeech) 0.88f + 0.14f * sin(tNow * 9.5f) else 0.96f + 0.04f * sin(tNow * 1.4f)
            val voiceDrive = if (latestSpeech) (0.45f + latestVoice * 0.85f) * pulse else 0f

            val burstWave = if (clock.burstTimer >= 0f) {
                val bt = clock.burstTimer
                if (bt < 0.85f) 1f - (1f - bt / 0.85f) * (1f - bt / 0.85f)
                else {
                    val u = ((bt - 0.85f) / 1.65f).coerceIn(0f, 1f)
                    1f - u * u * (3f - 2f * u)
                }
            } else 0f

            val baseScale = minDim * 0.44f * zoomFactor * (1f + voiceDrive * 0.04f)
            val rotYaw = yaw + tNow * 0.16f
            val cosY = cos(rotYaw); val sinY = sin(rotYaw)
            val cosP = cos(pitch); val sinP = sin(pitch)

            drawRect(
                Brush.radialGradient(
                    listOf(
                        Color(0xFFFFF3C4).copy(alpha = (0.14f * assembly).coerceIn(0.02f, 0.2f)),
                        Color(0xFFFF9800).copy(alpha = (0.08f * assembly).coerceIn(0.01f, 0.12f)),
                        Color(0xFF3949AB).copy(alpha = (0.05f * assembly).coerceIn(0.01f, 0.08f)),
                        Color.Transparent
                    ),
                    Offset(centerX, centerY), minDim * 0.65f
                )
            )

            buffers.hubCount = 0
            buffers.starPoints.clear()

            for (i in nodes.indices) {
                val node = nodes[i]
                val span = (1f - node.assembleDelay).coerceAtLeast(0.08f)
                val localT = ((assembly - node.assembleDelay) / span).coerceIn(0f, 1f)
                val easedT = 1f - (1f - localT) * (1f - localT) * (1f - localT)
                buffers.nodeEased[i] = easedT
                buffers.snapBoost[i] = (1f - abs(localT - 0.88f) * 8f).coerceIn(0f, 1f)

                val remain = 1f - easedT
                val swirl = remain * 0.95f
                val edgeRotX = node.edgeX * cos(swirl) - node.edgeZ * sin(swirl)
                val edgeRotZ = node.edgeX * sin(swirl) + node.edgeZ * cos(swirl)

                val flowAngle = node.orbitAngle + tNow * node.orbitSpeed + sin(tNow * 0.85f + node.orbitRadius * 4.2f) * 0.05f
                val barStretch = if (node.orbitRadius < 0.42f) 1.28f else 1.0f
                val flowX = cos(flowAngle) * node.orbitRadius * barStretch
                val flowZ = sin(flowAngle) * node.orbitRadius

                val jitter = sin(tNow * 0.55f + node.phase) * 0.015f * easedT + sin(tNow * 2.6f + node.phase) * 0.022f * voiceDrive * easedT
                val x = (node.baseX * 0.25f + flowX * 0.75f) * easedT + edgeRotX * remain + jitter
                val y = node.baseY * easedT + node.edgeY * remain + cos(tNow * 0.4f + node.phase) * 0.012f * easedT
                val z = (node.baseZ * 0.25f + flowZ * 0.75f) * easedT + edgeRotZ * remain

                val rotX = x * cosY - z * sinY
                val rotZ1 = x * sinY + z * cosY
                val rotY = y * cosP - rotZ1 * sinP
                val rotZ = y * sinP + rotZ1 * cosP

                val burst = burstWave * node.scatterRadius
                val sx = centerX + rotX * baseScale + cos(node.scatterAngle) * burst
                val sy = centerY + rotY * baseScale + sin(node.scatterAngle) * burst
                val depth = ((rotZ + 1.8f) / 3.6f).coerceIn(0.15f, 1.35f)

                buffers.screenX[i] = sx; buffers.screenY[i] = sy; buffers.depths[i] = depth
                buffers.starPoints.add(Offset(sx, sy))

                if (node.bodyKind != BodyKind.PARTICLE && buffers.hubCount < buffers.hubIndices.size) {
                    buffers.hubIndices[buffers.hubCount++] = i
                }
                if (i % 3 == 0 && node.bodyKind == BodyKind.PARTICLE) {
                    val alpha = (depth * (1f - burstWave * 0.55f) * (0.35f + 0.65f * easedT)).coerceIn(0.12f, 1f)
                    val rPt = (node.size * 0.55f * sqrt(zoomFactor.coerceIn(0.6f, 6f))).coerceIn(1.2f, 4.5f)
                    drawCircle(node.tint.copy(alpha = alpha * 0.35f), rPt, Offset(sx, sy))
                }
            }

            drawPoints(
                buffers.starPoints, PointMode.Points,
                Color(0xFFFFF5D6).copy(alpha = (0.78f * (1f - burstWave * 0.55f)).coerceIn(0.15f, 0.92f)),
                (2.2f * sqrt(zoomFactor.coerceIn(0.6f, 6f))).coerceIn(2.0f, 6.2f), StrokeCap.Round
            )

            val linkFade = (1f - burstWave * 0.6f) * (0.35f + 0.65f * assembly)
            if (linkFade > 0.05f) {
                val maxDist = (minDim * 0.24f * sqrt(zoomFactor.coerceIn(0.5f, 4f))).coerceIn(70f, 220f)
                val maxDistSq = maxDist * maxDist
                for (a in 0 until buffers.hubCount) {
                    val idxA = buffers.hubIndices[a]
                    val xA = buffers.screenX[idxA]; val yA = buffers.screenY[idxA]
                    var links = 0
                    for (b in a + 1 until buffers.hubCount) {
                        if (links >= 2) break
                        val idxB = buffers.hubIndices[b]
                        val dx = buffers.screenX[idxB] - xA; val dy = buffers.screenY[idxB] - yA
                        val dSq = dx * dx + dy * dy
                        if (dSq < maxDistSq) {
                            val alpha = (1f - sqrt(dSq) / maxDist) * 0.22f * linkFade * buffers.depths[idxA]
                            drawLine(Color(0xFFFFB74D).copy(alpha = alpha.coerceIn(0.03f, 0.32f)), Offset(xA, yA), Offset(buffers.screenX[idxB], buffers.screenY[idxB]), 1f, StrokeCap.Round)
                            links++
                        }
                    }
                }
            }

            val detailReveal = ((zoomFactor - 1.5f) / 5.5f).coerceIn(0f, 1f)
            val margin = minDim * 0.24f
            for (h in 0 until buffers.hubCount) {
                val i = buffers.hubIndices[h]
                val sx = buffers.screenX[i]; val sy = buffers.screenY[i]
                if (sx < -margin || sx > size.width + margin || sy < -margin || sy > size.height + margin) continue
                val node = nodes[i]
                val bodyR = (minDim * 0.025f * node.bodyScale * sqrt(zoomFactor) * (0.5f + 0.5f * buffers.nodeEased[i])).coerceIn(7f, 165f)
                drawTrueBody(node.bodyKind, Offset(sx, sy), bodyR, tNow * (0.85f + node.bodySeed * 0.4f) + yaw * 0.3f, node.bodySeed, (0.25f + detailReveal * 0.75f).coerceIn(0f, 1f), ((1f - burstWave * 0.65f) * (0.45f + 0.55f * buffers.nodeEased[i])).coerceIn(0.14f, 1f))
            }
                }
                        Text(
            text = statusText, color = Color(0xFFFFD54F), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp, start = 20.dp, end = 20.dp)
        )
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Button(onClick = onMicClick, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF8C00))) {
                Text("MIC", color = Color.Black, fontWeight = FontWeight.Bold)
            }
            Button(onClick = onRestClick, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2B2B33))) {
                Text("REST", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun DrawScope.drawTrueBody(kind: BodyKind, center: Offset, radius: Float, spin: Float, seed: Float, detail: Float, alpha: Float) {
    when (kind) {
        BodyKind.EARTH_CONTINENT -> {
            val masses = arrayOf(Triple(-0.32f, -0.22f, 0.36f), Triple(0.12f, -0.28f, 0.30f), Triple(0.24f, 0.12f, 0.34f), Triple(0.48f, -0.06f, 0.38f), Triple(-0.16f, 0.25f, 0.26f))
            for ((latOff, lonOff, factor) in masses) {
                val shifted = lonOff + seed * 1.6f
                val lon = ((shifted + spin * 0.25f) % 2f) - 1f
                val lat = latOff + sin(spin * 0.15f + shifted * 2.5f) * 0.05f
                val r = radius * factor * (0.34f + detail * 0.20f)
                val maxOff = (radius - r * 0.5f).coerceAtLeast(0f)
                val cPos = Offset(center.x + (lon * radius * 0.55f).coerceIn(-maxOff, maxOff), center.y + (lat * radius * 0.55f).coerceIn(-maxOff, maxOff))
                drawCircle(Color(0xFF558B2F).copy(alpha = (0.55f + detail * 0.4f) * alpha), r, cPos)
                drawCircle(Color(0xFF9CCC65).copy(alpha = (0.38f + detail * 0.35f) * alpha), r * 0.62f, Offset(cPos.x + r * 0.15f, cPos.y - r * 0.12f))
            }
            if (detail > 0.3f) drawCircle(Color(0xFFF5F5F5).copy(alpha = detail * 0.32f * alpha), radius * 0.24f, Offset(center.x + sin(spin) * radius * 0.25f, center.y - radius * 0.18f))
        }
        BodyKind.JUPITER_BANDED -> {
            val bands = arrayOf(Color(0xFFD7CCC8) to -0.55f, Color(0xFFBCAAA4) to -0.28f, Color(0xFFA1887F) to 0f, Color(0xFFD7CCC8) to 0.28f, Color(0xFF8D6E63) to 0.55f)
            for ((color, yF) in bands) {
                val shift = sin(spin * 1.4f + seed * 5f + yF * 3f) * radius * 0.14f
                drawLine(color.copy(alpha = (0.48f + detail * 0.42f) * alpha), Offset(center.x - radius * 0.8f, center.y + yF * radius * 0.68f + shift), Offset(center.x + radius * 0.8f, center.y + yF * radius * 0.68f - shift), (radius * 0.20f).coerceIn(2f, 24f), StrokeCap.Round)
            }
            drawCircle(Color(0xFFD84315).copy(alpha = (0.45f + detail * 0.4f) * alpha), radius * 0.22f, Offset(center.x + cos(spin * 0.8f + seed * 6f) * radius * 0.30f, center.y + radius * 0.16f))
        }
        BodyKind.ROCKY_GOLD -> {
            drawCircle(Color(0xFFFFB300).copy(alpha = (0.35f + detail * 0.35f) * alpha), radius * 0.78f, center)
            for (k in 0..3) {
                val a = spin * 0.6f + k * 1.57f + seed * 4f
                drawCircle(Color(0xFF6D4C41).copy(alpha = (0.38f + detail * 0.35f) * alpha), radius * 0.22f, Offset(center.x + cos(a) * radius * 0.38f, center.y + sin(a) * radius * 0.38f))
            }
        }
        BodyKind.PARTICLE -> Unit
    }
}

private fun hypotLike(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)

private fun buildOpenBrainCoreNodes(): List<CoreNode> {
    val total = 960; val list = ArrayList<CoreNode>(total); var seed = 1337L
    fun nextRand(): Float { seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL; return seed.toFloat() / 0xFFFFFFFFL.toFloat() }
    val arms = 4; val twoPi = (2.0 * PI).toFloat()
    val coreGold = Color(0xFFFFF0C2); val midAmber = Color(0xFFFFB347); val armBlue = Color(0xFF7986CB)
    for (i in 0 until total) {
        val arm = i % arms; val u = nextRand(); val radius = 0.06f + sqrt(u) * 1.24f
        val angle = ((arm.toFloat() / arms) * twoPi + ln(1.0 + radius * 3.2) * 1.55 + (nextRand() - 0.5f) * 0.50f).toFloat()
        val spread = (nextRand() * 2f - 1f) * 2.65f; val z = (nextRand() * 2f - 1f) * 1.4f
        val (ex, ey, ez) = when (i % 4) { 0 -> Triple(-2.85f, spread, z); 1 -> Triple(2.85f, spread, z); 2 -> Triple(spread, -3.25f, z); else -> Triple(spread, 3.25f, z) }
        val isDust = i >= 480; val hubRoll = i % 36
        val kind = when { !isDust || hubRoll != 0 -> BodyKind.PARTICLE; (i / 36) % 3 == 0 -> BodyKind.EARTH_CONTINENT; (i / 36) % 3 == 1 -> BodyKind.JUPITER_BANDED; else -> BodyKind.ROCKY_GOLD }
        val tint = when { radius < 0.34f -> coreGold; radius < 0.80f -> midAmber; else -> armBlue }
        list.add(CoreNode(cos(angle) * radius * 0.92f, (nextRand() - 0.5f) * (0.14f + radius * 0.09f), sin(angle) * radius * 0.92f, radius, angle, (0.68f / (0.35f + radius)).coerceIn(0.24f, 1.38f), nextRand() * twoPi, 120f + nextRand() * 220f, (u * 0.42f).coerceIn(0f, 0.48f), ex, ey, ez, 1.2f + nextRand() * 2.1f, nextRand() * twoPi, 0.8f + nextRand() * 2.6f, isDust, kind, if (kind != BodyKind.PARTICLE) 0.75f + nextRand() * 0.75f else 1f, nextRand(), tint))
    }
    return list
}
