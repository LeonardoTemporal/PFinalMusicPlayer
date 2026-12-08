package com.example.pfinalmusicplayer

import androidx.core.content.ContextCompat
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.provider.Settings
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.graphics.ColorUtils
import com.example.pfinalmusicplayer.visualizer.AudioSpectrumProcessor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

// Visualizador de 24 barras con degradado vertical dinámico, FFT con picos y arrastre táctil para saltar en la pista
class AudioWaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var onSeekFraction: ((Float) -> Unit)? = null

    private val barCount = AudioSpectrumProcessor.BAR_COUNT
    private val barHeights = FloatArray(barCount) { idleHeightAt(it) }
    private val peakHeights = FloatArray(barCount) { idleHeightAt(it) }
    private val liveTargetBars = FloatArray(barCount)
    private val barRect = RectF()
    private val peakRect = RectF()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    // Colores del juego de tokens (UI-3)
    private var accentColor = ContextCompat.getColor(context, R.color.velvet_accent)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.velvet_text)
        style = Paint.Style.FILL
        alpha = 200
    }

    private var isPlayingState = false
    private var liveMode = false
    private var phase = 0f
    private var downX = 0f
    private var dragging = false
    private var lastHapticBar = -1

    private val frameRunnable = object : Runnable {
        override fun run() {
            phase += 0.14f
            var needsAnotherFrame = isPlayingState

            for (i in 0 until barCount) {
                val target = if (!isPlayingState) {
                    idleHeightAt(i)
                } else if (liveMode) {
                    (0.14f + liveTargetBars[i] * 0.84f).coerceIn(0.14f, 0.98f)
                } else {
                    val primaryWave = sin(phase + i * 0.55f)
                    val secondaryWave = sin(phase * 1.65f - i * 0.35f)
                    val envelope = 0.25f + 0.75f * sin((i + 1).toFloat() / (barCount + 1) * PI.toFloat())
                    (0.22f + (0.34f + 0.22f * primaryWave + 0.16f * secondaryWave) * envelope)
                        .coerceIn(0.14f, 0.98f)
                }

                val factor = if (liveMode) {
                    if (target >= barHeights[i]) 0.45f else 0.16f
                } else {
                    0.24f
                }
                barHeights[i] += (target - barHeights[i]) * factor

                if (barHeights[i] >= peakHeights[i]) {
                    peakHeights[i] = barHeights[i]
                } else {
                    peakHeights[i] = (peakHeights[i] - 0.014f).coerceAtLeast(barHeights[i])
                }

                if (!isPlayingState && abs(barHeights[i] - target) > 0.012f) {
                    needsAnotherFrame = true
                }
            }

            invalidate()
            if (needsAnotherFrame && isAttachedToWindow && !reduceMotionEnabled()) {
                postOnAnimation(this)
            }
        }
    }

    fun setPlaying(playing: Boolean) {
        if (isPlayingState == playing) return
        isPlayingState = playing
        removeCallbacks(frameRunnable)
        if (!playing) {
            liveTargetBars.fill(0f)
        }
        if (reduceMotionEnabled()) {
            for (i in 0 until barCount) {
                barHeights[i] = if (playing) 0.28f + 0.45f * sin((i + 1).toFloat() / (barCount + 1) * PI.toFloat()) else idleHeightAt(i)
                peakHeights[i] = barHeights[i]
            }
            invalidate()
            return
        }
        postOnAnimation(frameRunnable)
    }

    fun setLiveMode(live: Boolean) {
        if (liveMode == live) return
        liveMode = live
        if (!live) {
            liveTargetBars.fill(0f)
        }
        invalidate()
    }

    fun updateSpectrum(bars: List<Float>) {
        if (!liveMode || bars.isEmpty()) return
        for (i in 0 until minOf(barCount, bars.size)) {
            val v = bars[i]
            liveTargetBars[i] = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f
        }
    }

    fun setAccentColor(color: Int) {
        accentColor = color
        glowPaint.color = color
        actualizarGradiente()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        actualizarGradiente()
    }

    private fun actualizarGradiente() {
        if (height <= 0) return
        val top = ColorUtils.blendARGB(accentColor, ContextCompat.getColor(context, R.color.velvet_highlight), 0.34f)
        val bottom = ColorUtils.blendARGB(accentColor, ContextCompat.getColor(context, R.color.velvet_bg), 0.22f)
        barPaint.shader = LinearGradient(
            0f,
            paddingTop.toFloat(),
            0f,
            (height - paddingBottom).toFloat(),
            intArrayOf(top, accentColor, bottom),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val seekCallback = onSeekFraction
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                dragging = false
                lastHapticBar = -1
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (seekCallback != null && (dragging || abs(event.x - downX) > touchSlop)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val availW = (width - paddingLeft - paddingRight).coerceAtLeast(1).toFloat()
                    val fraction = ((event.x - paddingLeft) / availW).coerceIn(0f, 1f)
                    val barIdx = (fraction * barCount).toInt().coerceIn(0, barCount - 1)
                    if (barIdx != lastHapticBar) {
                        lastHapticBar = barIdx
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    seekCallback(fraction)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    dragging = false
                    return true
                }
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                dragging = false
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(frameRunnable)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val availW = (width - paddingLeft - paddingRight).toFloat()
        val availH = (height - paddingTop - paddingBottom).toFloat()
        if (availW <= 0f || availH <= 0f) return

        val slotW = availW / barCount
        val barW = (slotW * 0.54f).coerceAtLeast(4f)
        val radius = barW / 2f
        val centerY = paddingTop + availH / 2f

        for (i in 0 until barCount) {
            val h = (availH * barHeights[i]).coerceAtLeast(barW)
            val left = paddingLeft + i * slotW + (slotW - barW) / 2f
            val top = centerY - h / 2f

            if (isPlayingState) {
                barRect.set(left - 1.5f, (top - 2f).coerceAtLeast(paddingTop.toFloat()), left + barW + 1.5f, centerY + h / 2f + 2f)
                glowPaint.alpha = (28 + (barHeights[i] * 34f).toInt()).coerceIn(22, 68)
                canvas.drawRoundRect(barRect, radius + 1.5f, radius + 1.5f, glowPaint)
            }

            barRect.set(left, top, left + barW, top + h)
            barPaint.alpha = if (isPlayingState) (175 + (barHeights[i] * 80).toInt()).coerceIn(150, 255) else 125
            canvas.drawRoundRect(barRect, radius, radius, barPaint)

            if (liveMode && isPlayingState) {
                val peakH = (availH * peakHeights[i]).coerceAtLeast(barW)
                val capH = (barW * 0.35f).coerceAtLeast(3f)
                val peakTop = (centerY - peakH / 2f - capH).coerceAtLeast(paddingTop.toFloat())
                peakRect.set(left, peakTop, left + barW, peakTop + capH)
                canvas.drawRoundRect(peakRect, capH / 2f, capH / 2f, peakPaint)
            }
        }
    }

    private fun idleHeightAt(index: Int): Float =
        0.14f + 0.08f * sin((index + 1).toFloat() / (barCount + 1) * PI.toFloat())

    private fun reduceMotionEnabled(): Boolean {
        return try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }
}
