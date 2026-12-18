package com.example.model

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

class JarvisOrbView(context: Context) : View(context) {

    private var angle = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 6000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            angle = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        animator.start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) * 0.28f

        canvas.drawColor(Color.BLACK)

        // লাল (Red) রিং
        drawArcRing(canvas, cx, cy, radius * 1.45f, angle * 1.2f, Color.rgb(255, 45, 75), 10f, 220f)
        // নীল (Blue) রিং
        drawArcRing(canvas, cx, cy, radius * 1.22f, -angle * 1.6f, Color.rgb(0, 180, 255), 8f, 250f)
        // সবুজ (Green) রিং
        drawArcRing(canvas, cx, cy, radius * 0.98f, angle * 2.1f, Color.rgb(0, 255, 130), 6f, 200f)

        // ঘূর্ণায়মান গ্লোব
        drawRotatingGlobe(canvas, cx, cy, radius * 0.85f)

        // মাঝের গ্লো
        glowPaint.shader = RadialGradient(
            cx, cy, radius * 0.45f,
            intArrayOf(Color.WHITE, Color.argb(180, 0, 200, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 0.45f, glowPaint)
    }

    private fun drawArcRing(
        canvas: Canvas, cx: Float, cy: Float, r: Float,
        startAngle: Float, color: Int, strokeW: Float, sweep: Float
    ) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = strokeW
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = color
        paint.setShadowLayer(24f, 0f, 0f, color)
        val rect = RectF(cx - r, cy - r, cx + r, cy + r)
        canvas.drawArc(rect, startAngle, sweep, false, paint)
        canvas.drawArc(rect, startAngle + sweep + 25f, 45f, false, paint)
    }

    private fun drawRotatingGlobe(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        val radAngle = Math.toRadians(angle.toDouble())

        for (i in -2..2) {
            val latY = cy + (i * r * 0.3f)
            val latR = sqrt(max(0f, r * r - (i * r * 0.3f).pow(2)))
            paint.color = if (i % 2 == 0) Color.argb(150, 0, 200, 255) else Color.argb(150, 0, 255, 130)
            paint.setShadowLayer(10f, 0f, 0f, paint.color)
            canvas.drawOval(RectF(cx - latR, latY - latR * 0.18f, cx + latR, latY + latR * 0.18f), paint)
        }

        for (j in 0 until 6) {
            val theta = radAngle + (j * Math.PI / 6.0)
            val w = abs(cos(theta)).toFloat() * r
            paint.color = when (j % 3) {
                0 -> Color.argb(170, 255, 50, 80)
                1 -> Color.argb(170, 0, 180, 255)
                else -> Color.argb(170, 0, 255, 130)
            }
            paint.setShadowLayer(10f, 0f, 0f, paint.color)
            canvas.drawOval(RectF(cx - w, cy - r, cx + w, cy + r), paint)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator.cancel()
    }
}
