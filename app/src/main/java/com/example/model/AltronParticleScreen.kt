package com.example.model

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class GalaxyDust(
    val baseAngle: Float,
    val radiusRatio: Float,
    val tiltJitter: Float,
    val radiusPx: Float,
    val speed: Float,
    val alpha: Float,
    val color: Color,
    val isMicro: Boolean,
    val quadrantIndex: Int,
    val scatterAngle: Float,
    val scatterDistRatio: Float
)

private data class FogParticle(
    val baseAngle: Float,
    val radiusRatio: Float,
    val tiltJitter: Float,
    val speed: Float,
    val sizeRatio: Float,
    val alpha: Float,
    val color: Color,
    val quadrantIndex: Int
)

@Composable
fun AltronGalaxyFogScreen(
    statusText: String = "ALTRON READY",
    voiceLevel: Float = 0f,
    onMicClick: () -> Unit = {},
    onRestClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var timeSec by remember { mutableFloatStateOf(0f) }
    var smoothVoice by remember { mutableFloatStateOf(0f) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var manualYaw by remember { mutableFloatStateOf(0f) }
    var manualPitch by remember { mutableFloatStateOf(0f) }
    var burstTrigger by remember { mutableIntStateOf(0) }

    val entryAssemble = remember { Animatable(0f) }
    val burstProgress = remember { Animatable(0f) }

    val dust = remember {
        var seed = 202604
        fun rand(): Float {
            seed = (seed * 1103515245 + 12345) and 0x7FFFFFFF
            return (seed % 10000) / 10000f
        }

        val list = ArrayList<GalaxyDust>(2030)

        for (i in 0 until 650) {
            val rRatio = 0.03f + rand().let { it * it * 0.97f }
            val arm = i % 4
            val spiralAngle = arm * (PI.toFloat() / 2f) + rRatio * 5.2f + (rand() - 0.5f) * 0.62f
            val color = when {
                i % 8 == 0 -> Color(0xFF93C5FD)
                i % 5 == 0 -> Color(0xFFC4B5FD)
                i % 7 == 0 -> Color(0xFF67E8F9)
                i % 4 == 0 -> Color(0xFFFDE68A)
                else -> Color(0xFFF1F5F9)
            }
            list.add(
                GalaxyDust(
                    baseAngle = spiralAngle,
                    radiusRatio = rRatio,
                    tiltJitter = (rand() - 0.5f) * 0.14f,
                    radiusPx = 0.75f + rand() * 1.4f,
                    speed = 0.095f + (1f - rRatio) * 0.085f,
                    alpha = 0.36f + rand() * 0.52f,
                    color = color,
                    isMicro = false,
                    quadrantIndex = arm,
                    scatterAngle = rand() * 2f * PI.toFloat(),
                    scatterDistRatio = 0.25f + rand() * 0.75f
                )
            )
        }

        for (i in 0 until 300) {
            val rRatio = 0.02f + rand() * 0.98f
            val arm = i % 4
            val spiralAngle = arm * (PI.toFloat() / 2f) + rRatio * 5.2f + (rand() - 0.5f) * 0.95f
            list.add(
                GalaxyDust(
                    baseAngle = spiralAngle,
                    radiusRatio = rRatio,
                    tiltJitter = (rand() - 0.5f) * 0.22f,
                    radiusPx = 0.42f + rand() * 0.65f,
                    speed = 0.10f + (1f - rRatio) * 0.08f,
                    alpha = 0.20f + rand() * 0.34f,
                    color = if (i % 3 == 0) Color(0xFFA78BFA) else Color(0xFFBAE6FD),
                    isMicro = true,
                    quadrantIndex = arm,
                    scatterAngle = rand() * 2f * PI.toFloat(),
                    scatterDistRatio = 0.30f + rand() * 0.85f
                )
            )
        }

        for (i in 0 until 350) {
            val rRatio = 0.01f + rand().let { it * it * 0.68f }
            val arm = i % 4
            val spiralAngle = arm * (PI.toFloat() / 2f) + rRatio * 6.0f + (rand() - 0.5f) * 0.50f
            list.add(
                GalaxyDust(
                    baseAngle = spiralAngle,
                    radiusRatio = rRatio,
                    tiltJitter = (rand() - 0.5f) * 0.12f,
                    radiusPx = 0.60f + rand() * 1.15f,
                    speed = 0.12f + (1f - rRatio) * 0.11f,
                    alpha = 0.30f + rand() * 0.48f,
                    color = if (i % 2 == 0) Color(0xFFFDE68A) else Color(0xFFDDD6FE),
                    isMicro = false,
                    quadrantIndex = arm,
                    scatterAngle = rand() * 2f * PI.toFloat(),
                    scatterDistRatio = 0.18f + rand() * 0.60f
                )
            )
        }

        for (i in 0 until 280) {
            val rRatio = 0.10f + rand() * 0.92f
            val quad = i % 4
            val gapOffset = quad * (PI.toFloat() / 2f) + (PI.toFloat() / 4f)
            val angle = gapOffset + rRatio * 4.8f + (rand() - 0.5f) * 0.72f
            val color = when (quad) {
                0 -> Color(0xFF818CF8)
                1 -> Color(0xFF38BDF8)
                2 -> Color(0xFFC084FC)
                else -> Color(0xFFE2E8F0)
            }
            list.add(
                GalaxyDust(
                    baseAngle = angle,
                    radiusRatio = rRatio,
                    tiltJitter = (rand() - 0.5f) * 0.24f,
                    radiusPx = 0.48f + rand() * 1.0f,
                    speed = 0.09f + (1f - rRatio) * 0.08f,
                    alpha = 0.20f + rand() * 0.38f,
                    color = color,
                    isMicro = true,
                    quadrantIndex = quad,
                    scatterAngle = rand() * 2f * PI.toFloat(),
                    scatterDistRatio = 0.20f + rand() * 0.70f
                )
            )
        }

        for (i in 0 until 450) {
            val rRatio = 0.005f + rand().let { it * it * 0.34f }
            val quad = i % 4
            val angle = i * 2.39996f + rand() * 0.35f
            val color = when {
                i % 6 == 0 -> Color(0xFF67E8F9)
                i % 3 == 0 -> Color(0xFFFDE68A)
                i % 2 == 0 -> Color(0xFFE9D5FF)
                else -> Color(0xFFFFFFFF)
            }
            list.add(
                GalaxyDust(
                    baseAngle = angle,
                    radiusRatio = rRatio,
                    tiltJitter = (rand() - 0.5f) * 0.16f,
                    radiusPx = 0.55f + rand() * 1.25f,
                    speed = 0.16f + (1f - rRatio) * 0.14f,
                    alpha = 0.42f + rand() * 0.52f,
                    color = color,
                    isMicro = false,
                    quadrantIndex = quad,
                    scatterAngle = rand() * 2f * PI.toFloat(),
                    scatterDistRatio = 0.15f + rand() * 0.55f
                )
            )
        }
        list
    }

    val fogParticles = remember {
        var seed = 88421
        fun rand(): Float {
            seed = (seed * 1103515245 + 12345) and 0x7FFFFFFF
            return (seed % 10000) / 10000f
        }

        val list = ArrayList<FogParticle>(136)

        for (i in 0 until 84) {
            val rRatio = 0.08f + rand() * 0.80f
            val arm = i % 4
            val angle = arm * (PI.toFloat() / 2f) + rRatio * 5.2f + (rand() - 0.5f) * 0.45f
            val color = when (i % 4) {
                0 -> Color(0xFF4C1D95)
                1 -> Color(0xFF1D4ED8)
                2 -> Color(0xFF6D28D9)
                else -> Color(0xFF0E7490)
            }
            list.add(
                FogParticle(
                    baseAngle = angle,
                    radiusRatio = rRatio,
                    tiltJitter = (rand() - 0.5f) * 0.10f,
                    speed = 0.095f + (1f - rRatio) * 0.085f,
                    sizeRatio = 0.16f + rand() * 0.22f,
                    alpha = 0.07f + rand() * 0.09f,
                    color = color,
                    quadrantIndex = arm
                )
            )
        }

        for (i in 0 until 36) {
            val rRatio = 0.18f + rand() * 0.74f
            val quad = i % 4
            val gapAngle = quad * (PI.toFloat() / 2f) + (PI.toFloat() / 4f) + rRatio * 4.8f
            val color = when (i % 3) {
                0 -> Color(0xFF312E81)
                1 -> Color(0xFF1E3A8A)
                else -> Color(0xFF581C87)
            }
            list.add(
                FogParticle(
                    baseAngle = gapAngle,
                    radiusRatio = rRatio,
                    tiltJitter = (rand() - 0.5f) * 0.16f,
                    speed = 0.09f + (1f - rRatio) * 0.08f,
                    sizeRatio = 0.22f + rand() * 0.26f,
                    alpha = 0.06f + rand() * 0.07f,
                    color = color,
                    quadrantIndex = quad
                )
            )
        }

        for (i in 0 until 16) {
            val rRatio = 0.04f + rand() * 0.26f
            val quad = i % 4
            val angle = i * 0.39f
            val color = if (i % 2 == 0) Color(0xFF6D28D9) else Color(0xFF0891B2)
            list.add(
                FogParticle(
                    baseAngle = angle,
                    radiusRatio = rRatio,
                    tiltJitter = (rand() - 0.5f) * 0.08f,
                    speed = 0.15f + (1f - rRatio) * 0.10f,
                    sizeRatio = 0.14f + rand() * 0.12f,
                    alpha = 0.09f + rand() * 0.08f,
                    color = color,
                    quadrantIndex = quad
                )
            )
        }
        list
    }

    LaunchedEffect(Unit) {
        entryAssemble.snapTo(0f)
        entryAssemble.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1900, easing = FastOutSlowInEasing)
        )
    }

    LaunchedEffect(burstTrigger) {
        if (burstTrigger > 0) {
            burstProgress.snapTo(0f)
            burstProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
            )
            burstProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 1050, easing = FastOutSlowInEasing)
            )
        }
    }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    timeSec += dt
                    val targetVoice = voiceLevel.coerceIn(0f, 1f)
                    smoothVoice += (targetVoice - smoothVoice) * (dt * 6f).coerceIn(0f, 1f)
                }
                lastNanos = nanos
            }
        }
    }
        Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    manualYaw += dragAmount.x * 0.012f
                    manualPitch = (manualPitch + dragAmount.y * 0.35f).coerceIn(-65f, 65f)
                }
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ ->
                    zoomScale = (zoomScale * zoom).coerceIn(0.75f, 6.0f)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        burstTrigger += 1
                    }
                )
            }
    ) {
        val scatter = burstProgress.value
        val entry = entryAssemble.value
        val pitchTilt = (0.62f + (manualPitch / 65f) * 0.32f).coerceIn(0.24f, 0.96f)

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    rotationZ = manualYaw * 18f
                }
        ) {
            val center = Offset(size.width * 0.5f, size.height * 0.48f)
            val maxR = minOf(size.width, size.height) * 0.50f
            val voiceLift = 1f + smoothVoice * 0.16f + scatter * 0.18f + (1f - entry) * 0.12f

            fogParticles.forEach { fp ->
                val quadAngle = fp.quadrantIndex * (PI.toFloat() / 2f) + (PI.toFloat() / 4f)
                val targetAngle = fp.baseAngle + timeSec * (fp.speed + scatter * 0.22f) + manualYaw
                val angle = quadAngle + (targetAngle - quadAngle) * entry

                val startDist = maxR * 1.45f
                val targetDist = maxR * (fp.radiusRatio + scatter * 0.24f)
                val dist = startDist + (targetDist - startDist) * entry

                val pos = Offset(
                    x = center.x + cos(angle) * dist,
                    y = center.y + sin(angle) * dist * (pitchTilt + fp.tiltJitter)
                )
                val r = (maxR * fp.sizeRatio * voiceLift).coerceAtLeast(1f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            fp.color.copy(
                                alpha = (fp.alpha * (0.45f + 0.55f * entry) * (1f - scatter * 0.25f))
                                    .coerceIn(0.02f, 0.26f)
                            ),
                            Color.Transparent
                        ),
                        center = pos,
                        radius = r
                    ),
                    radius = r,
                    center = pos
                )
            }

            val positions = ArrayList<Offset>(dust.size)
            for (idx in dust.indices) {
                val d = dust[idx]
                val stagger = ((idx % 40) / 40f) * 0.28f
                val pEntry = ((entry - stagger) / (1f - stagger)).coerceIn(0f, 1f)
                val smoothEntry = pEntry * pEntry * (3f - 2f * pEntry)

                val dirAngle = d.quadrantIndex * (PI.toFloat() / 2f) + (PI.toFloat() / 4f)
                val startDist = maxR * (1.35f + d.scatterDistRatio * 0.45f)

                val spinBoost = scatter * (1.2f - d.radiusRatio * 0.5f)
                val finalAngle = d.baseAngle + timeSec * d.speed + spinBoost + manualYaw
                val finalDist = maxR * (d.radiusRatio + (d.scatterDistRatio * 0.62f) * scatter)

                val angle = dirAngle + (finalAngle - dirAngle) * smoothEntry
                val dist = startDist + (finalDist - startDist) * smoothEntry

                val yFactor = pitchTilt + d.tiltJitter + (d.scatterDistRatio * 0.12f * scatter)
                val scatterAngleOffset = d.scatterAngle * scatter * 0.35f

                positions.add(
                    Offset(
                        x = center.x + cos(angle + scatterAngleOffset) * dist,
                        y = center.y + sin(angle + scatterAngleOffset) * dist * yFactor
                    )
                )
            }

            val webBoost = ((zoomScale - 1f) / 3.5f).coerceIn(0f, 1f)
            val maxLinkDist = (46f + scatter * 28f) / zoomScale.coerceAtLeast(1f)
            val maxLinkDistSq = maxLinkDist * maxLinkDist
            val step = if (zoomScale > 2.2f) 3 else 5
            val linkAlphaBase = (0.05f + webBoost * 0.18f + scatter * 0.08f).coerceIn(0f, 0.32f)

            var i = 0
            while (i < positions.size) {
                val p1 = positions[i]
                var links = 0
                var j = i + step
                while (j < positions.size && links < 2) {
                    val p2 = positions[j]
                    val dx = p1.x - p2.x
                    val dy = p1.y - p2.y
                    val dSq = dx * dx + dy * dy
                    if (dSq in 4f..maxLinkDistSq) {
                        val strength = 1f - (dSq / maxLinkDistSq)
                        drawLine(
                            color = dust[i].color.copy(alpha = (linkAlphaBase * strength).coerceIn(0f, 0.32f)),
                            start = p1,
                            end = p2,
                            strokeWidth = (0.55f + webBoost * 0.55f) / zoomScale.coerceAtLeast(1f)
                        )
                        links++
                    }
                    j += step
                }
                i += step
            }

            for (idx in dust.indices) {
                val d = dust[idx]
                val glowBoost = 1f + scatter * 0.22f + smoothVoice * 0.18f
                drawCircle(
                    color = d.color.copy(alpha = (d.alpha * glowBoost).coerceIn(0f, 0.96f)),
                    radius = (d.radiusPx * (1f + scatter * 0.35f)) / (1f + (zoomScale - 1f) * 0.16f),
                    center = positions[idx]
                )
            }

            val coreR = (maxR * (0.31f + scatter * 0.10f) * voiceLift).coerceAtLeast(1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x88FEF3C7),
                        Color(0x4838BDF8),
                        Color(0x28A78BFA),
                        Color.Transparent
                    ),
                    center = center,
                    radius = coreR
                ),
                radius = coreR,
                center = center
            )

            val ringR = (maxR * (0.28f + smoothVoice * 0.05f)).coerceAtLeast(1f)
            drawCircle(
                color = Color(0x3867E8F9),
                radius = ringR,
                center = center,
                style = Stroke(width = 1.2f)
            )
        }

        Text(
            text = statusText,
            color = Color(0xFFE2E8F0),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 56.dp)
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Button(
                onClick = onMicClick,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 4.dp),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF334155),
                    contentColor = Color.White
                )
            ) {
                Text("MIC", fontWeight = FontWeight.Bold)
            }

            Button(
                onClick = onRestClick,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 4.dp),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF18181B),
                    contentColor = Color.White
                )
            ) {
                Text("REST", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun AltronParticleScreen(
    statusText: String = "ALTRON READY",
    isListening: Boolean = false,
    voiceLevel: Float = 0f,
    onMicClick: () -> Unit = {},
    onRestClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val effectiveVoice = if (isListening && voiceLevel <= 0.01f) 0.42f else voiceLevel

    AltronGalaxyFogScreen(
        statusText = statusText,
        voiceLevel = effectiveVoice,
        onMicClick = onMicClick,
        onRestClick = onRestClick,
        modifier = modifier
    )
}
