package com.example.pfinalmusicplayer.visualizer

import com.example.pfinalmusicplayer.R
import androidx.core.content.ContextCompat
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import androidx.annotation.RequiresApi
import kotlin.math.max

// Fondo de aurora GPU (AGSL RuntimeShader en Android 13+) o halo radial en lienzo para versiones previas
class AuroraShaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val shaderRenderer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AgslAuroraRenderer()
    } else null

    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallbackMatrix = Matrix()
    private var fallbackShader: RadialGradient? = null
    // Color del juego de tokens hasta que la portada defina el acento (UI-3)
    private var accentColor = ContextCompat.getColor(context, R.color.velvet_accent)
    private var isPlayingState = false
    private var timeSec = 0f
    private var bassEnergy = 0f
    private var midEnergy = 0f
    private var trebleEnergy = 0f
    private var lastFrameMs = 0L

    private val frameRunnable = object : Runnable {
        override fun run() {
            val now = android.os.SystemClock.uptimeMillis()
            val dt = ((now - lastFrameMs).coerceIn(8L, 50L)) / 1000f
            lastFrameMs = now
            if (isPlayingState) {
                timeSec += dt
            } else {
                bassEnergy *= 0.86f
                midEnergy *= 0.86f
                trebleEnergy *= 0.86f
            }
            invalidate()
            val keepRunning = isPlayingState || bassEnergy > 0.015f || trebleEnergy > 0.015f
            if (keepRunning && isAttachedToWindow && !reduceMotionEnabled()) {
                postOnAnimation(this)
            }
        }
    }

    fun setAccentColor(color: Int) {
        accentColor = color
        actualizarShaderRespaldo()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        actualizarShaderRespaldo()
    }

    private fun actualizarShaderRespaldo() {
        if (shaderRenderer != null || width <= 0 || height <= 0) return
        val baseRadius = max(width, height) * 0.5f
        val shader = RadialGradient(
            width * 0.5f,
            height * 0.34f,
            baseRadius,
            accentColor,
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        fallbackShader = shader
        fallbackPaint.shader = shader
    }

    fun setPlaying(playing: Boolean) {
        if (isPlayingState == playing) return
        isPlayingState = playing
        removeCallbacks(frameRunnable)
        if (!reduceMotionEnabled()) {
            lastFrameMs = android.os.SystemClock.uptimeMillis()
            postOnAnimation(frameRunnable)
        } else {
            invalidate()
        }
    }

    // Actualiza la modulación de graves, medios y agudos desde tramas espectrales suavizadas
    fun updateEnergies(bass: Float, mid: Float, treble: Float) {
        bassEnergy = (bassEnergy * 0.65f + bass.coerceIn(0f, 1f) * 0.35f)
        midEnergy = (midEnergy * 0.65f + mid.coerceIn(0f, 1f) * 0.35f)
        trebleEnergy = (trebleEnergy * 0.65f + treble.coerceIn(0f, 1f) * 0.35f)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(frameRunnable)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val renderer = shaderRenderer
        if (renderer != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            renderer.draw(
                canvas = canvas,
                width = width.toFloat(),
                height = height.toFloat(),
                time = timeSec,
                bass = bassEnergy,
                mid = midEnergy,
                treble = trebleEnergy,
                accentColor = accentColor
            )
            return
        }

        // Respaldo suave para Android 7.0 a Android 12 reutilizando el shader preasignado sin alojar en onDraw
        val shader = fallbackShader ?: return
        val pulseScale = (0.84f + bassEnergy * 0.36f)
        fallbackMatrix.setScale(pulseScale, pulseScale, width * 0.5f, height * 0.34f)
        shader.setLocalMatrix(fallbackMatrix)
        fallbackPaint.alpha = (36 + (bassEnergy * 78f).toInt()).coerceIn(28, 120)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fallbackPaint)
    }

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

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class AgslAuroraRenderer {
        private val shader = RuntimeShader(AGSL_SOURCE)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = this@AgslAuroraRenderer.shader
        }

        fun draw(
            canvas: Canvas,
            width: Float,
            height: Float,
            time: Float,
            bass: Float,
            mid: Float,
            treble: Float,
            accentColor: Int
        ) {
            shader.setFloatUniform("uResolution", width, height)
            shader.setFloatUniform("uTime", time)
            shader.setFloatUniform("uBass", bass)
            shader.setFloatUniform("uMid", mid)
            shader.setFloatUniform("uTreble", treble)
            shader.setFloatUniform(
                "uAccent",
                Color.red(accentColor) / 255f,
                Color.green(accentColor) / 255f,
                Color.blue(accentColor) / 255f
            )
            canvas.drawRect(0f, 0f, width, height, paint)
        }

        private companion object {
            const val AGSL_SOURCE = """
                uniform float2 uResolution;
                uniform float uTime;
                uniform float uBass;
                uniform float uMid;
                uniform float uTreble;
                uniform float3 uAccent;

                half4 main(float2 fragCoord) {
                    float2 uv = fragCoord / uResolution;
                    float wave1 = sin(uv.x * 4.8 + uTime * 0.80) * (0.06 + uBass * 0.09);
                    float wave2 = cos(uv.x * 7.2 - uTime * 1.10) * (0.045 + uTreble * 0.08);
                    float wave3 = sin(uv.x * 3.1 + uTime * 0.45) * (0.05 + uMid * 0.07);
                    float band1 = exp(-pow((uv.y - (0.28 + wave1)) * 5.0, 2.0));
                    float band2 = exp(-pow((uv.y - (0.42 + wave2)) * 6.2, 2.0));
                    float band3 = exp(-pow((uv.y - (0.18 + wave3)) * 5.6, 2.0));
                    float vignette = clamp(1.0 - distance(uv, float2(0.5, 0.36)) * 0.65, 0.35, 1.0);
                    float glow = clamp((band1 * (0.20 + uBass * 0.34) + band2 * (0.13 + uMid * 0.24 + uTreble * 0.22) + band3 * 0.14) * vignette, 0.0, 0.48);
                    float3 coolAccent = mix(uAccent, float3(0.38, 0.86, 0.98), clamp(band2 * 0.68, 0.0, 0.72));
                    float3 warmHighlight = mix(coolAccent, float3(0.76, 0.56, 0.98), clamp(band3 * 0.42, 0.0, 0.45));
                    return half4(warmHighlight * glow, glow);
                }
            """
        }
    }
}
