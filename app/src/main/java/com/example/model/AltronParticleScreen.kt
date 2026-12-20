package com.example.model

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private data class CoreNode(
    val baseX: Float,
    val baseY: Float,
    val baseZ: Float,
    val scatterAngle: Float,
    val scatterRadius: Float,
    val assembleDelay: Float,
    val edgeX: Float,
    val edgeY: Float,
    val edgeZ: Float,
    val size: Float,
    val phase: Float,
    val twinkleSpeed: Float,
    val isGalaxyDust: Boolean
)

@Composable
fun AltronParticleScreen(
    statusText: String,
    isListening: Boolean = false,
    voiceLevel: Float = 0f,
    onMicClick: () -> Unit,
    onRestClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coreResId = remember(context) { findDrawableId(context, "altron_core") }

    var yaw by rememberSaveable { mutableFloatStateOf(0f) }
    var pitch by rememberSaveable { mutableFloatStateOf(0.12f) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var dissolved by remember { mutableStateOf(false) }

    val assemblyAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        assemblyAnim.snapTo(0f)
        assemblyAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 3200, easing = FastOutSlowInEasing)
        )
    }

    val dissolveProgress by animateFloatAsState(
        targetValue = if (dissolved) 1f else 0f,
        animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
        label = "dissolve"
    )

    LaunchedEffect(dissolved) {
        if (dissolved) {
            delay(1700)
            dissolved = false
        }
    }

    val activeSpeech = isListening || voiceLevel > 0.05f
    val clampedVoice = voiceLevel.coerceIn(0f, 1f)

    val infiniteTransition = rememberInfiniteTransition(label = "altron_starlight")
    val twinkleClock by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI * 4.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(if (activeSpeech) 4200 else 8500),
            repeatMode = RepeatMode.Restart
        ),
        label = "twinkleClock"
    )
    val speechPulse by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (activeSpeech) 360 else 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "speechPulse"
    )
    val voiceDrive = if (activeSpeech) (0.45f + clampedVoice * 0.85f) * speechPulse else 0f

    val nodes = remember { buildOpenBrainCoreNodes() }
    val piFloat = PI.toFloat()
    val twoPi = 2f * piFloat
    val radToDeg = 180f / piFloat
    val assembly = assemblyAnim.value
        Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF040406))
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        dissolved = true
                    }
                )
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var prevZoomDist = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        when {
                            pressed.size >= 2 -> {
                                val p0 = pressed[0].position
                                val p1 = pressed[1].position
                                val currDist = hypotLike(p1.x - p0.x, p1.y - p0.y)
                                if (prevZoomDist > 1f && currDist > 1f) {
                                    zoom = (zoom * (currDist / prevZoomDist)).coerceIn(0.45f, 12f)
                                }
                                prevZoomDist = currDist
                                pressed.forEach { it.consume() }
                            }
                            pressed.size == 1 -> {
                                prevZoomDist = 0f
                                val c = pressed[0]
                                val dx = c.position.x - c.previousPosition.x
                                val dy = c.position.y - c.previousPosition.y
                                if (dx != 0f || dy != 0f) {
                                    yaw = (yaw + dx * 0.014f) % twoPi
                                    if (yaw < 0f) yaw += twoPi
                                    pitch = (pitch + dy * 0.010f).coerceIn(-1.4f, 1.4f)
                                    c.consume()
                                }
                            }
                            else -> {
                                prevZoomDist = 0f
                            }
                        }
                    }
                }
            }
    ) {
        if (coreResId != 0) {
            val faceReveal = ((assembly - 0.35f) / 0.65f).coerceIn(0f, 1f)
            Image(
                painter = painterResource(id = coreResId),
                contentDescription = "Altron",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.94f)
                    .graphicsLayer {
                        val faceScale = zoom * (0.84f + faceReveal * 0.16f) *
                            (1f + dissolveProgress * 0.04f + voiceDrive * 0.03f)
                        val targetAlpha = if (activeSpeech) 0.82f else 0.68f
                        alpha = faceReveal * targetAlpha * (1f - dissolveProgress * 0.45f)
                        scaleX = faceScale
                        scaleY = faceScale
                        rotationY = yaw * radToDeg
                        rotationX = pitch * radToDeg * 0.35f
                        cameraDistance = 12f * density
                    }
            )
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2f
            val centerY = size.height / 2f
            val minDim = minOf(size.width, size.height)
            val baseScale = minDim * 0.36f * zoom * (1f + voiceDrive * 0.05f)

            val cosY = cos(yaw)
            val sinY = sin(yaw)
            val cosP = cos(pitch)
            val sinP = sin(pitch)

            val screenX = FloatArray(nodes.size)
            val screenY = FloatArray(nodes.size)
            val depths = FloatArray(nodes.size)
            val nodeEased = FloatArray(nodes.size)
            val snapBoost = FloatArray(nodes.size)

            for (i in nodes.indices) {
                val node = nodes[i]
                val localT = ((assembly - node.assembleDelay) / (1f - node.assembleDelay)).coerceIn(0f, 1f)
                val easedT = 1f - (1f - localT) * (1f - localT) * (1f - localT)
                nodeEased[i] = easedT

                val snapWindow = (1f - abs(localT - 0.88f) * 8f).coerceIn(0f, 1f)
                snapBoost[i] = snapWindow

                val remain = 1f - easedT
                val swirl = remain * 0.65f
                val edgeRotX = node.edgeX * cos(swirl) - node.edgeZ * sin(swirl)
                val edgeRotZ = node.edgeX * sin(swirl) + node.edgeZ * cos(swirl)

                val jitter = sin(twinkleClock * 0.45f + node.phase) * 0.018f * easedT +
                    sin(twinkleClock * 2.4f + node.phase) * 0.025f * voiceDrive * easedT
                val x = node.baseX * easedT + edgeRotX * remain + jitter
                val y = node.baseY * easedT + node.edgeY * remain +
                    cos(twinkleClock * 0.35f + node.phase) * 0.014f * easedT
                val z = node.baseZ * easedT + edgeRotZ * remain

                val rotX = x * cosY - z * sinY
                val rotZ1 = x * sinY + z * cosY
                val rotY = y * cosP - rotZ1 * sinP
                val rotZ = y * sinP + rotZ1 * cosP

                val burst = dissolveProgress * node.scatterRadius
                val sx = rotX * baseScale + cos(node.scatterAngle) * burst
                val sy = rotY * baseScale + sin(node.scatterAngle) * burst
                val depth = (rotZ + 1.5f) / 3.0f

                screenX[i] = centerX + sx
                screenY[i] = centerY + sy
                depths[i] = depth.coerceIn(0.12f, 1.35f)
            }

            val eyeAlpha = ((1f - dissolveProgress * 0.72f) * ((assembly - 0.25f) / 0.75f).coerceIn(0f, 1f))
                .coerceIn(0f, 1f)
            if (eyeAlpha > 0.04f) {
                val eyeScale = zoom.coerceIn(0.65f, 2.0f) * (1f + voiceDrive * 0.08f)
                val eyeW = minDim * 0.26f * eyeScale
                val eyeH = minDim * 0.105f * eyeScale
                val lookX = (sin(yaw) * eyeW * 0.16f).coerceIn(-eyeW * 0.22f, eyeW * 0.22f)
                val lookY = (sin(pitch) * eyeH * 0.22f).coerceIn(-eyeH * 0.22f, eyeH * 0.22f)
                val eyeCenter = Offset(centerX + lookX, centerY + lookY)

                drawCircle(
                    color = Color(0xFFFF9800).copy(alpha = (0.12f + voiceDrive * 0.07f) * eyeAlpha),
                    radius = eyeH * 1.15f,
                    center = eyeCenter
                )
                drawArc(
                    color = Color(0xFFFFCA28).copy(alpha = 0.62f * eyeAlpha),
                    startAngle = 192f,
                    sweepAngle = 156f,
                    useCenter = false,
                    topLeft = Offset(eyeCenter.x - eyeW * 0.5f, eyeCenter.y - eyeH * 0.55f),
                    size = Size(eyeW, eyeH * 1.1f),
                    style = Stroke(width = 2.0f, cap = StrokeCap.Round)
                )
                drawArc(
                    color = Color(0xFFFF8F00).copy(alpha = 0.45f * eyeAlpha),
                    startAngle = 12f,
                    sweepAngle = 156f,
                    useCenter = false,
                    topLeft = Offset(eyeCenter.x - eyeW * 0.5f, eyeCenter.y - eyeH * 0.55f),
                    size = Size(eyeW, eyeH * 1.1f),
                    style = Stroke(width = 1.6f, cap = StrokeCap.Round)
                )
                val irisR = eyeH * 0.44f
                drawCircle(
                    color = Color(0xFFFFE082).copy(alpha = 0.55f * eyeAlpha),
                    radius = irisR,
                    center = eyeCenter,
                    style = Stroke(width = 1.6f)
                )
                drawCircle(
                    color = Color(0xFFFFF8E1).copy(alpha = (0.72f + voiceDrive * 0.18f).coerceAtMost(0.95f) * eyeAlpha),
                    radius = irisR * 0.42f,
                    center = eyeCenter
                )
            }

            val linkFade = (1f - dissolveProgress * 0.65f) * (0.45f + 0.55f * assembly)
            if (linkFade > 0.05f) {
                val zoomLinkBoost = sqrt(zoom.coerceIn(0.5f, 8f))
                val cellSize = (64f * zoomLinkBoost).coerceIn(48f, 220f)
                val maxDist = cellSize * 1.05f
                val maxDistSq = maxDist * maxDist
                val buckets = HashMap<Long, ArrayList<Int>>(nodes.size / 2)

                for (i in nodes.indices) {
                    val gx = (screenX[i] / cellSize).toInt()
                    val gy = (screenY[i] / cellSize).toInt()
                    val key = ((gx.toLong() and 0x7FFFFFFFL) shl 32) or (gy.toLong() and 0xFFFFFFFFL)
                    buckets.getOrPut(key) { ArrayList(6) }.add(i)
                }

                for (i in nodes.indices) {
                    val x1 = screenX[i]
                    val y1 = screenY[i]
                    val d1 = depths[i]
                    val gx = (x1 / cellSize).toInt()
                    val gy = (y1 / cellSize).toInt()
                    var links = 0

                    for (dx in -1..1) {
                        for (dy in -1..1) {
                            if (links >= 4) break
                            val key = (((gx + dx).toLong() and 0x7FFFFFFFL) shl 32) or
                                ((gy + dy).toLong() and 0xFFFFFFFFL)
                            val bucket = buckets[key] ?: continue
                            for (j in bucket) {
                                if (j <= i) continue
                                val ddx = screenX[j] - x1
                                val ddy = screenY[j] - y1
                                val distSq = ddx * ddx + ddy * ddy
                                if (distSq < maxDistSq) {
                                    val dist = sqrt(distSq)
                                    val alpha = (1f - dist / maxDist) * 0.36f * linkFade * d1
                                    drawLine(
                                        color = Color(0xFFFFB74D).copy(alpha = alpha.coerceIn(0.06f, 0.55f)),
                                        start = Offset(x1, y1),
                                        end = Offset(screenX[j], screenY[j]),
                                        strokeWidth = (1.15f + (zoomLinkBoost - 1f) * 0.25f).coerceIn(1f, 2.2f),
                                        cap = StrokeCap.Round
                                    )
                                    links++
                                    if (links >= 4) break
                                }
                            }
                        }
                    }
                }
            }

            val nodeAlpha = (1f - dissolveProgress * 0.72f).coerceIn(0.28f, 1f)
            val zoomRadiusBoost = 0.72f + sqrt(zoom.coerceIn(0.5f, 8f)) * 0.35f
            val speakBoost = if (activeSpeech) 1.25f + voiceDrive * 0.25f else 1f

            for (i in nodes.indices) {
                val node = nodes[i]
                val depth = depths[i]
                val assembled = nodeEased[i]
                val snap = snapBoost[i]
                val rawTwinkle = 0.5f + 0.5f * sin(twinkleClock * node.twinkleSpeed + node.phase)
                val twinkle = rawTwinkle * rawTwinkle

                val glowColor = when {
                    snap > 0.35f -> Color(0xFFFFF3C4)
                    depth > 0.72f -> Color(0xFFFFCA28)
                    depth > 0.45f -> Color(0xFFFF8F00)
                    else -> Color(0xFFE65100)
                }
                val coreColor = if (twinkle > 0.75f || snap > 0.4f) Color(0xFFFFF8E1) else Color(0xFFFFE082)

                val pos = Offset(screenX[i], screenY[i])
                val radius = (node.size * zoomRadiusBoost * (0.78f + twinkle * 0.55f + snap * 0.5f))
                    .coerceIn(1.2f, 10f)
                val backSoftness = if (depth < 0.45f) 0.55f else 1f
                val dustFactor = if (node.isGalaxyDust) 0.8f else 1f
                val entryFade = 0.45f + 0.55f * assembled
                val baseAlpha = depth * nodeAlpha * backSoftness * dustFactor * entryFade

                drawCircle(
                    color = glowColor.copy(
                        alpha = (baseAlpha * (0.16f + twinkle * 0.24f + snap * 0.25f) * speakBoost)
                            .coerceIn(0.05f, 0.58f)
                    ),
                    radius = radius * 2.45f,
                    center = pos
                )
                drawCircle(
                    color = coreColor.copy(
                        alpha = (baseAlpha * (0.42f + twinkle * 0.58f)).coerceIn(0.14f, 1f)
                    ),
                    radius = radius * 0.68f,
                    center = pos
                )
            }
        }

        Text(
            text = statusText,
            color = Color(0xFFFFD54F),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 48.dp, start = 20.dp, end = 20.dp)
        )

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
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF8C00))
            ) {
                Text("MIC", color = Color.Black, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = onRestClick,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2B2B33))
            ) {
                Text("REST", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }
}
private fun findDrawableId(context: Context, name: String): Int =
    context.resources.getIdentifier(name, "drawable", context.packageName)

private fun hypotLike(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)

private fun buildOpenBrainCoreNodes(): List<CoreNode> {
    val total = 960
    val list = ArrayList<CoreNode>(total)
    var seed = 1337L
    fun nextRand(): Float {
        seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL
        return seed.toFloat() / 0xFFFFFFFFL.toFloat()
    }

    fun pickEdgeCoords(index: Int): Triple<Float, Float, Float> {
        val edge = index % 4
        val spread = (nextRand() * 2f - 1f) * 2.55f
        val z = (nextRand() * 2f - 1f) * 1.4f
        return when (edge) {
            0 -> Triple(-2.75f, spread, z)
            1 -> Triple(2.75f, spread, z)
            2 -> Triple(spread, -3.15f, z)
            else -> Triple(spread, 3.15f, z)
        }
    }

    for (i in 0 until 480) {
        val side = if (i % 2 == 0) -1f else 1f
        val u = nextRand() * 2f - 1f
        val theta = nextRand() * PI.toFloat()
        val fold = 0.72f + 0.28f * sin(u * 7f + theta * 3f)
        val r = sqrt((1f - u * u).coerceAtLeast(0f)) * fold
        val (ex, ey, ez) = pickEdgeCoords(i)

        list.add(
            CoreNode(
                baseX = side * (0.14f + r * cos(theta) * 0.58f),
                baseY = u * 0.64f * (0.85f + 0.15f * cos(theta)),
                baseZ = r * sin(theta) * 0.56f,
                scatterAngle = theta + (if (side > 0f) 0f else PI.toFloat()),
                scatterRadius = 120f + nextRand() * 210f,
                assembleDelay = nextRand() * 0.52f,
                edgeX = ex,
                edgeY = ey,
                edgeZ = ez,
                size = 1.4f + nextRand() * 2.1f,
                phase = nextRand() * 6.28f,
                twinkleSpeed = 0.8f + nextRand() * 2.6f,
                isGalaxyDust = false
            )
        )
    }

    for (i in 0 until 480) {
        val arm = (i % 3) * (2f * PI.toFloat() / 3f)
        val radius = 0.25f + nextRand() * 1.15f
        val twist = arm + radius * 2.2f + (nextRand() - 0.5f) * 0.65f
        val (ex, ey, ez) = pickEdgeCoords(i + 1)

        list.add(
            CoreNode(
                baseX = cos(twist) * radius * 0.92f,
                baseY = (nextRand() - 0.5f) * 1.25f,
                baseZ = sin(twist) * radius * 0.72f,
                scatterAngle = twist,
                scatterRadius = 150f + nextRand() * 240f,
                assembleDelay = 0.08f + nextRand() * 0.55f,
                edgeX = ex,
                edgeY = ey,
                edgeZ = ez,
                size = 1.1f + nextRand() * 2.0f,
                phase = nextRand() * 6.28f,
                twinkleSpeed = 0.7f + nextRand() * 2.8f,
                isGalaxyDust = true
            )
        )
    }
    return list
}
