package com.example.model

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
    mode: MainActivity.Mode,
    onMicClick: () -> Unit,
    onRestClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isSpeaking = mode == MainActivity.Mode.LISTENING

    // सिर्फ़ हाथ से घुमाने के लिए 360° (radians) — कोई auto-rotation नहीं
    var yaw by rememberSaveable { mutableFloatStateOf(0f) }
    var pitch by rememberSaveable { mutableFloatStateOf(0.12f) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var dissolved by remember { mutableStateOf(false) }

    // चारों किनारों से पार्टिकल्स जुड़कर अल्ट्रॉन बनाने वाला एंट्री सीन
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

    val infiniteTransition = rememberInfiniteTransition(label = "altron_starlight")
    val twinkleClock by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI * 4.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(if (isSpeaking) 4200 else 8500),
            repeatMode = RepeatMode.Restart
        ),
        label = "twinkleClock"
    )

    val nodes = remember { buildAltronGalaxyNodes() }
    val piFloat = PI.toFloat()
    val twoPi = 2f * piFloat
    val radToDeg = 180f / piFloat
    val assembly = assemblyAnim.value

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF040406))
            .pointerInput(Unit) {
                detectTapGestures(onTap = { dissolved = !dissolved })
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            val p0 = pressed[0].position
                            val p1 = pressed[1].position
                            val prev0 = pressed[0].previousPosition
                            val prev1 = pressed[1].previousPosition

                            val prevDist = hypotLike(prev1.x - prev0.x, prev1.y - prev0.y)
                            val currDist = hypotLike(p1.x - p0.x, p1.y - p0.y)
                            if (prevDist > 1f && currDist > 1f) {
                                zoom = (zoom * (currDist / prevDist)).coerceIn(0.45f, 12f)
                            }
                            pressed.forEach { it.consume() }
                        } else if (pressed.size == 1) {
                            val c = pressed[0]
                            val dx = c.position.x - c.previousPosition.x
                            val dy = c.position.y - c.previousPosition.y
                            if (dx != 0f || dy != 0f) {
                                yaw = (yaw + dx * 0.012f) % twoPi
                                if (yaw < 0f) yaw += twoPi
                                pitch = (pitch + dy * 0.008f).coerceIn(-1.2f, 1.2f)
                                c.consume()
                            }
                        }
                    }
                }
            }
    ) {
        // खुला चेहरा — बिना किसी सर्कल/रिंग बॉर्डर के
        val faceReveal = ((assembly - 0.42f) / 0.58f).coerceIn(0f, 1f)
        Image(
            painter = painterResource(id = R.drawable.altron_core),
            contentDescription = "Altron",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(0.92f)
                .graphicsLayer {
                    val faceScale = zoom * (0.82f + faceReveal * 0.18f) * (1f + dissolveProgress * 0.04f)
                    val targetAlpha = if (isSpeaking) 0.58f else 0.44f
                    alpha = faceReveal * targetAlpha * (1f - dissolveProgress * 0.55f)
                    scaleX = faceScale
                    scaleY = faceScale
                    rotationY = yaw * radToDeg
                    rotationX = pitch * radToDeg * 0.35f
                    cameraDistance = 12f * density
                }
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2f
            val centerY = size.height / 2f
            val baseScale = minOf(size.width, size.height) * 0.36f * zoom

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

                val jitter = sin(twinkleClock * 0.45f + node.phase) * 0.018f * easedT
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

            // Spatial Grid कनेक्शन जाल
            val linkFade = (1f - dissolveProgress * 0.78f) * (0.4f + 0.6f * assembly)
            if (linkFade > 0.05f) {
                val cellSize = (64f * sqrt(zoom.coerceIn(0.6f, 4.5f))).coerceIn(46f, 165f)
                val maxDist = cellSize * 0.96f
                val maxDistSq = maxDist * maxDist
                val buckets = HashMap<Long, ArrayList<Int>>(nodes.size / 2)

                for (i in nodes.indices) {
                    val gx = (screenX[i] / cellSize).toInt()
                    val gy = (screenY[i] / cellSize).toInt()
                    val key = ((gx.toLong() and 0x7FFFFFFFL) shl 32) or (gy.toLong() and 0xFFFFFFFFL)
                    buckets.getOrPut(key) { ArrayList(6) }.add(i)
                }

                for (i in 0 until nodes.size step 2) {
                    val x1 = screenX[i]
                    val y1 = screenY[i]
                    val d1 = depths[i]
                    val gx = (x1 / cellSize).toInt()
                    val gy = (y1 / cellSize).toInt()
                    var links = 0

                    for (dx in -1..1) {
                        for (dy in -1..1) {
                            if (links >= 3) break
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
                                    val alpha = (1f - dist / maxDist) * 0.28f * linkFade * d1
                                    drawLine(
                                        color = Color(0xFFFFB74D).copy(alpha = alpha.coerceIn(0.03f, 0.42f)),
                                        start = Offset(x1, y1),
                                        end = Offset(screenX[j], screenY[j]),
                                        strokeWidth = 1.1f,
                                        cap = StrokeCap.Round
                                    )
                                    links++
                                    if (links >= 3) break
                                }
                            }
                        }
                    }
                }
            }

            // हर छोटे पार्टिकल की twinkle + snap glow + core
            val nodeAlpha = (1f - dissolveProgress * 0.8f).coerceIn(0.22f, 1f)
            val zoomRadiusBoost = 0.72f + sqrt(zoom.coerceIn(0.5f, 6f)) * 0.35f
            val speakBoost = if (isSpeaking) 1.25f else 1f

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
                            .coerceIn(0.04f, 0.52f)
                    ),
                    radius = radius * 2.45f,
                    center = pos
                )
                drawCircle(
                    color = coreColor.copy(
                        alpha = (baseAlpha * (0.42f + twinkle * 0.58f)).coerceIn(0.12f, 1f)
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

private fun hypotLike(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)

private fun buildAltronGalaxyNodes(): List<CoreNode> {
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

    for (i in 0 until 460) {
        val u = nextRand() * 2f - 1f
        val theta = nextRand() * 2f * PI.toFloat()
        val shell = 0.25f + 0.75f * sqrt(nextRand())
        val r = sqrt((1f - u * u).coerceAtLeast(0f)) * shell
        val (ex, ey, ez) = pickEdgeCoords(i)

        list.add(
            CoreNode(
                baseX = r * cos(theta) * 0.52f,
                baseY = u * 0.68f - 0.14f,
                baseZ = r * sin(theta) * 0.52f,
                scatterAngle = theta,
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

    for (i in 0 until 500) {
        val arm = (i % 3) * (2f * PI.toFloat() / 3f)
        val radius = 0.35f + nextRand() * 1.15f
        val twist = arm + radius * 2.4f + (nextRand() - 0.5f) * 0.55f
        val isShoulder = i % 5 == 0
        val (ex, ey, ez) = pickEdgeCoords(i + 1)

        list.add(
            CoreNode(
                baseX = if (isShoulder) cos(twist) * 0.92f else cos(twist) * radius,
                baseY = if (isShoulder) 0.36f + sin(twist) * 0.24f else (nextRand() - 0.5f) * 1.35f,
                baseZ = if (isShoulder) sin(twist) * 0.55f else sin(twist) * radius,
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
