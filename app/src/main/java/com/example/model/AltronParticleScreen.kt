package com.example.model

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

private data class CoreNode(
    val baseX: Float,
    val baseY: Float,
    val baseZ: Float,
    val scatterAngle: Float,
    val scatterRadius: Float,
    val size: Float,
    val phase: Float
)

@Composable
fun AltronParticleScreen(
    modifier: Modifier = Modifier,
    isSpeaking: Boolean = false
) {
    var yaw by remember { mutableFloatStateOf(0f) }
    var pitch by remember { mutableFloatStateOf(0.12f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var dissolved by remember { mutableStateOf(false) }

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

    val infiniteTransition = rememberInfiniteTransition(label = "altron_core")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isSpeaking) 700 else 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val drift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(if (isSpeaking) 3200 else 7500),
            repeatMode = RepeatMode.Restart
        ),
        label = "drift"
    )

    val nodes = remember { buildAltronCoreNodes() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF050507))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { dissolved = !dissolved }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoomChange, _ ->
                    zoom = (zoom * zoomChange).coerceIn(0.75f, 2.8f)
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    yaw += dragAmount.x * 0.012f
                    pitch = (pitch + dragAmount.y * 0.008f).coerceIn(-0.9f, 0.9f)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2f
            val centerY = size.height / 2f
            val baseScale = minOf(size.width, size.height) * 0.34f * zoom

            // गहरा सिनेमैटिक कोर ग्लो
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x55FF8C00),
                        Color(0x22D84315),
                        Color.Transparent
                    ),
                    center = Offset(centerX, centerY),
                    radius = baseScale * 1.45f * pulse * (1f - dissolveProgress * 0.45f)
                ),
                radius = baseScale * 1.45f * pulse,
                center = Offset(centerX, centerY)
            )

            // बाहरी होलोग्राफ़िक रिंग्स
            val ringAlpha = (1f - dissolveProgress * 0.8f).coerceIn(0.08f, 1f)
            drawCircle(
                color = Color(0x66FF9E2C).copy(alpha = 0.45f * ringAlpha),
                radius = baseScale * 1.08f * pulse,
                center = Offset(centerX, centerY),
                style = Stroke(width = 2f)
            )

            val totalYaw = yaw + drift * 0.18f
            val cosY = cos(totalYaw)
            val sinY = sin(totalYaw)
            val cosP = cos(pitch)
            val sinP = sin(pitch)

            val projected = ArrayList<Triple<Float, Float, Float>>(nodes.size)

            for (node in nodes) {
                val micro = sin(drift * 2f + node.phase) * 0.025f
                var x = node.baseX + micro
                var y = node.baseY + cos(drift * 1.5f + node.phase) * 0.02f
                var z = node.baseZ

                // 3D-फ़ील रोटेशन
                val rotX = x * cosY - z * sinY
                val rotZ1 = x * sinY + z * cosY
                val rotY = y * cosP - rotZ1 * sinP
                val rotZ = y * sinP + rotZ1 * cosP

                // टैप करने पर बाहर बिखरना (Dissolve)
                val burst = dissolveProgress * node.scatterRadius
                val sx = rotX * baseScale + cos(node.scatterAngle) * burst
                val sy = rotY * baseScale + sin(node.scatterAngle) * burst
                val depth = (rotZ + 1.2f) / 2.2f

                projected.add(Triple(centerX + sx, centerY + sy, depth.coerceIn(0.15f, 1.25f)))
            }

            // ज़ूम बढ़ाने पर इंटरनेट/न्यूरल जाल (Constellation lines)
            val meshStrength = ((zoom - 1.05f) / 1.1f).coerceIn(0f, 1f) * (1f - dissolveProgress * 0.85f)
            if (meshStrength > 0.02f) {
                val maxDist = 52f * sqrt(zoom)
                val step = if (projected.size > 260) 2 else 1
                for (i in 0 until projected.size step step) {
                    val (x1, y1, d1) = projected[i]
                    var links = 0
                    for (j in i + 1 until projected.size step step) {
                        if (links >= 3) break
                        val (x2, y2, _) = projected[j]
                        val dist = hypot(x2 - x1, y2 - y1)
                        if (dist < maxDist) {
                            val lineAlpha = (1f - dist / maxDist) * 0.34f * meshStrength * d1
                            drawLine(
                                color = Color(0xFFFFB74D).copy(alpha = lineAlpha.coerceIn(0f, 0.45f)),
                                start = Offset(x1, y1),
                                end = Offset(x2, y2),
                                strokeWidth = 1.2f,
                                cap = StrokeCap.Round
                            )
                            links++
                        }
                    }
                }
            }

            // पार्टिकल नोड्स (चेहरे + कोर की बनावट)
            val nodeAlpha = (1f - dissolveProgress * 0.92f).coerceIn(0.05f, 1f)
            for (i in projected.indices) {
                val (px, py, depth) = projected[i]
                val node = nodes[i]
                val color = if (depth > 0.62f) Color(0xFFFFD54F) else Color(0xFFFF6D00)
                drawCircle(
                    color = color.copy(alpha = (depth * 0.9f * nodeAlpha).coerceIn(0.05f, 1f)),
                    radius = node.size * (0.7f + depth * 0.5f) * (1f + (zoom - 1f) * 0.2f),
                    center = Offset(px, py)
                )
            }
        }
    }
}

private fun buildAltronCoreNodes(): List<CoreNode> {
    val list = ArrayList<CoreNode>(420)
    var seed = 1337L
    fun nextRand(): Float {
        seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL
        return (seed.toFloat() / 0xFFFFFFFFL.toFloat())
    }

    // सिर और चेहरे का 3D पॉइंट-क्लाउड
    for (i in 0 until 210) {
        val u = nextRand() * 2f - 1f
        val theta = nextRand() * 2f * PI.toFloat()
        val r = sqrt((1f - u * u).coerceAtLeast(0f))
        val x = r * cos(theta) * 0.42f
        val y = u * 0.56f - 0.28f
        val z = r * sin(theta) * 0.42f
        list.add(
            CoreNode(
                baseX = x,
                baseY = y,
                baseZ = z,
                scatterAngle = theta,
                scatterRadius = 110f + nextRand() * 170f,
                size = 2.1f + nextRand() * 2.2f,
                phase = nextRand() * 6.28f
            )
        )
    }

    // कंधे और कोर ऑरा के पार्टिकल्स
    for (i in 0 until 210) {
        val t = nextRand() * 2f * PI.toFloat()
        val ringR = 0.72f + (nextRand() - 0.5f) * 0.24f
        val isShoulder = i % 2 == 0
        val x = if (isShoulder) cos(t) * 0.85f else cos(t) * ringR
        val y = if (isShoulder) 0.42f + sin(t) * 0.24f else sin(t) * ringR - 0.05f
        val z = (nextRand() - 0.5f) * 0.45f
        list.add(
            CoreNode(
                baseX = x,
                baseY = y,
                baseZ = z,
                scatterAngle = t,
                scatterRadius = 130f + nextRand() * 190f,
                size = 1.8f + nextRand() * 2.4f,
                phase = nextRand() * 6.28f
            )
        )
    }
    return list
}
