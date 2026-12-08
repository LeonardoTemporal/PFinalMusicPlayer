package com.example.pfinalmusicplayer

import androidx.core.content.ContextCompat
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.min

// Disco de vinilo de estudio con brillo anisotrópico SweepGradient, micro-surcos y etiqueta dinámica
class VinylDiscView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    // Colores del juego de tokens y trazos en dp para verse igual en cualquier densidad (UI-3)
    private val densidad = resources.displayMetrics.density
    private fun dp(valor: Float) = valor * densidad
    private fun token(id: Int) = ContextCompat.getColor(context, id)
    private val brilloBase = token(R.color.velvet_highlight)
    private fun brillo(alfa: Int) = ColorUtils.setAlphaComponent(brilloBase, alfa)

    private var accentColor = token(R.color.velvet_accent)
    private var lastCx = 0f
    private var lastCy = 0f
    private var lastRadius = 0f

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = token(R.color.velvet_vinyl_body)
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(accentColor, 115)
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }

    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brillo(0x24)
        style = Paint.Style.STROKE
        strokeWidth = dp(0.6f)
    }

    private val fineGroovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = brillo(0x12)
        style = Paint.Style.STROKE
        strokeWidth = dp(0.4f)
    }

    private val labelRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = token(R.color.velvet_vinyl_groove)
        style = Paint.Style.FILL
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val spindleRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(token(R.color.velvet_text_dim), 0x99)
        style = Paint.Style.STROKE
        strokeWidth = dp(0.75f)
    }

    private val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = token(R.color.velvet_vinyl_spindle)
        style = Paint.Style.FILL
    }

    fun setLabelColor(color: Int) {
        accentColor = color
        borderPaint.color = ColorUtils.setAlphaComponent(color, 120)
        actualizarShaders()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val availW = w - paddingLeft - paddingRight
        val availH = h - paddingTop - paddingBottom
        lastCx = paddingLeft + availW / 2f
        lastCy = paddingTop + availH / 2f
        lastRadius = min(availW, availH) / 2f - dp(1.5f)
        actualizarShaders()
    }

    private fun actualizarShaders() {
        if (lastRadius <= 0f) return
        sweepPaint.shader = SweepGradient(
            lastCx,
            lastCy,
            intArrayOf(brillo(0x00), brillo(0x2C), brillo(0x06), brillo(0x00), brillo(0x24), brillo(0x00)),
            floatArrayOf(0f, 0.12f, 0.25f, 0.50f, 0.62f, 1.0f)
        )
        labelPaint.shader = RadialGradient(
            lastCx,
            lastCy,
            lastRadius * 0.34f,
            ColorUtils.blendARGB(accentColor, brilloBase, 0.22f),
            ColorUtils.blendARGB(accentColor, token(R.color.velvet_vinyl_shadow), 0.28f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = lastRadius
        if (radius <= 0f) return

        val cx = lastCx
        val cy = lastCy

        canvas.drawCircle(cx, cy, radius, bodyPaint)
        canvas.drawCircle(cx, cy, radius, sweepPaint)

        for (factor in floatArrayOf(0.93f, 0.87f, 0.81f, 0.75f, 0.69f, 0.63f, 0.57f, 0.51f, 0.45f)) {
            canvas.drawCircle(cx, cy, radius * factor, groovePaint)
        }
        for (factor in floatArrayOf(0.90f, 0.78f, 0.66f, 0.54f)) {
            canvas.drawCircle(cx, cy, radius * factor, fineGroovePaint)
        }

        canvas.drawCircle(cx, cy, radius, borderPaint)
        canvas.drawCircle(cx, cy, radius * 0.365f, labelRingPaint)
        canvas.drawCircle(cx, cy, radius * 0.325f, labelPaint)
        canvas.drawCircle(cx, cy, radius * 0.145f, spindleRimPaint)
        canvas.drawCircle(cx, cy, radius * 0.088f, holePaint)
    }
}
