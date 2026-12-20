package com.example.model

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
    val isMicro: Boolean
)

private data class FogParticle(
    val baseAngle: Float,
    val radiusRatio: Float,
    val tiltJitter: Float,
    val speed: Float,
    val sizeRatio: Float,
    val alpha: Float,
    val color: Color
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

    val dust = remember {
        var seed = 202604
        fun rand(): Float {
            seed = (seed * 1103515245 + 12345) and 0x7FFFFFFF
            return (seed % 10000) / 10000f
        }

        val list = ArrayList<GalaxyDust>(950)

        // 650 spiral arm stars & glowing dust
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
                    radiusPx = 0.65f + rand() * 1.25f,
                    speed = 0.095f + (1f - rRatio) * 0.085f,
                    alpha = 0.30f + rand() * 0.50f,
                    color = color,
                    isMicro = false
                )
            )
        }

        // 300 ultra-fine micro dust particles
        for (i in 0 until 300) {
            val rRatio = 0.02f + rand() * 0.98f
            val arm = i % 4
            val spiralAngle = arm * (PI.toFloat() / 2f) + rRatio * 5.2f + (rand() - 0.5f) * 0.95f
            list.add(
                GalaxyDust(
                    baseAngle = spiralAngle,
                    radiusRatio = rRatio,
                    tiltJitter = (rand() - 0.5f) * 0.22f,
                    radiusPx = 0.35f + rand() * 0.55f,
                    speed = 0.10f + (1f - rRatio) * 0.08f,
                    alpha = 0.16f + rand() * 0.28f,
                    color = if (i % 3 == 0) Color(0xFFA78BFA) else Color(0xFFBAE6FD),
                    isMicro = true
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

        List(72) { i ->
            val rRatio = 0.10f + rand() * 0.78f
            val arm = i % 4
            val angle = arm * (PI.toFloat() / 2f) + rRatio * 5.2f + (rand() - 0.5f) * 0.45f
            val color = when (i % 4) {
                0 -> Color(0xFF4C1D95)
                1 -> Color(0xFF1D4ED8)
                2 -> Color(0xFF6D28D9)
                else -> Color(0xFF0E7490)
            }
            FogParticle(
                baseAngle = angle,
                radiusRatio = rRatio,
                tiltJitter = (rand() - 0.5f) * 0.10f,
                speed = 0.095f + (1f - rRatio) * 0.085f,
                sizeRatio = 0.14f + rand() * 0.20f,
                alpha = 0.06f + rand() * 0.08f,
                color = color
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
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.48f)
            val maxR = minOf(size.width, size.height) * 0.49f
            val voiceLift = 1f + smoothVoice * 0.08f
            val tiltY = 0.62f

            fogParticles.forEach { fp ->
                val a = fp.baseAngle + timeSec * fp.speed
                val dist = maxR * fp.radiusRatio
                val pos = Offset(
                    x = center.x + cos(a) * dist,
                    y = center.y + sin(a) * dist * (tiltY + fp.tiltJitter)
                )
                val r = (maxR * fp.sizeRatio * voiceLift).coerceAtLeast(1f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            fp.color.copy(alpha = fp.alpha),
                            Color.Transparent
                        ),
                        center = pos,
                        radius = r
                    ),
                    radius = r,
                    center = pos
                )
            }

            dust.forEach { d ->
                val a = d.baseAngle + timeSec * d.speed
                val dist = maxR * d.radiusRatio
                val pos = Offset(
                    x = center.x + cos(a) * dist,
                    y = center.y + sin(a) * dist * (tiltY + d.tiltJitter)
                )
                drawCircle(
                    color = d.color.copy(alpha = d.alpha.coerceIn(0f, 0.85f)),
                    radius = d.radiusPx,
                    center = pos
                )
            }

            val coreR = (maxR * 0.24f * voiceLift).coerceAtLeast(1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x52FEF3C7),
                        Color(0x24A78BFA),
                        Color.Transparent
                    ),
                    center = center,
                    radius = coreR
                ),
                radius = coreR,
                center = center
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
    val effectiveVoice = if (isListening && voiceLevel <= 0.01f) 0.35f else voiceLevel

    AltronGalaxyFogScreen(
        statusText = statusText,
        voiceLevel = effectiveVoice,
        onMicClick = onMicClick,
        onRestClick = onRestClick,
        modifier = modifier
    )
}
