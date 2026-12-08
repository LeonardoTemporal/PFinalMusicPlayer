package com.example.pfinalmusicplayer.visualizer

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln

// Resultado espectral normalizado (0.0..1.0) para barras FFT y energía por subbandas
data class BandEnergies(
    val bars: List<Float>,
    val bass: Float,
    val mid: Float,
    val treble: Float
)

// Contrato hacia el motor nativo de captura espectral (aislado de Android en pruebas JVM)
interface SpectrumEngine {
    fun setEnabled(enabled: Boolean)
    fun release()
}

// Procesador matemático FFT puro en Kotlin: distribuye bins en 24 bandas logarítmicas y suaviza el movimiento
object AudioSpectrumProcessor {

    const val BAR_COUNT = 24
    private val LOG_DENOMINATOR = ln(1.0 + 128.0)

    fun empty(barCount: Int = BAR_COUNT): BandEnergies {
        val count = barCount.coerceAtLeast(1)
        return BandEnergies(List(count) { 0f }, 0f, 0f, 0f)
    }

    // Convierte bytes FFT crudos (pares real/imaginario) en 24 barras logarítmicas y energías bass/mid/treble
    fun analyzeFft(fft: ByteArray, barCount: Int = BAR_COUNT): BandEnergies {
        val count = barCount.coerceAtLeast(1)
        if (fft.size < 4) return empty(count)

        val numBins = fft.size / 2
        val magnitudes = DoubleArray(numBins)
        magnitudes[0] = abs(fft[0].toInt()).toDouble()
        for (k in 1 until numBins) {
            val re = fft[2 * k].toDouble()
            val im = fft[2 * k + 1].toDouble()
            magnitudes[k] = hypot(re, im)
        }

        val maxBin = (numBins - 1).coerceAtLeast(1)
        val bars = List(count) { band ->
            val t0 = band.toDouble() / count
            val t1 = (band + 1).toDouble() / count
            val lo = (1 + ((maxBin - 1) * t0 * t0).toInt()).coerceIn(0, maxBin)
            val hi = (1 + ((maxBin - 1) * t1 * t1).toInt()).coerceIn(lo, maxBin)
            var peak = 0.0
            for (b in lo..hi) {
                if (magnitudes[b] > peak) peak = magnitudes[b]
            }
            val norm = (ln(1.0 + peak) / LOG_DENOMINATOR).toFloat()
            if (norm.isFinite()) norm.coerceIn(0f, 1f) else 0f
        }

        val bass = promedioSeguro(bars.take(6))
        val mid = promedioSeguro(bars.drop(6).take(10))
        val treble = promedioSeguro(bars.drop(16))
        return BandEnergies(bars, bass, mid, treble)
    }

    // Suaviza la transición con ataque rápido al subir y caída progresiva al bajar
    fun smooth(
        previous: List<Float>,
        target: List<Float>,
        attack: Float = 0.45f,
        release: Float = 0.16f
    ): List<Float> {
        val count = target.size
        return List(count) { idx ->
            val prev = previous.getOrElse(idx) { 0f }.takeIf { it.isFinite() } ?: 0f
            val goal = target[idx].takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
            val factor = if (goal >= prev) attack else release
            val next = prev + (goal - prev) * factor.coerceIn(0f, 1f)
            if (next.isFinite()) next.coerceIn(0f, 1f) else 0f
        }
    }

    private fun promedioSeguro(segment: List<Float>): Float {
        if (segment.isEmpty()) return 0f
        var acc = 0f
        for (value in segment) {
            if (value.isFinite()) acc += value
        }
        val avg = acc / segment.size
        return if (avg.isFinite()) avg.coerceIn(0f, 1f) else 0f
    }
}

// Coordina el ciclo de vida del motor FFT ligado a una sola sesión y con respaldo seguro
class SpectrumSessionCoordinator(
    private val engineFactory: (sessionId: Int, onFrame: (ByteArray) -> Unit) -> SpectrumEngine
) {
    private var engine: SpectrumEngine? = null

    var activeSessionId: Int = -1
        private set

    var isLive: Boolean = false
        private set

    fun start(sessionId: Int, hasPermission: Boolean, onFrame: (ByteArray) -> Unit): Boolean {
        if (!hasPermission || sessionId <= 0) {
            release()
            return false
        }
        if (sessionId == activeSessionId && engine != null) {
            isLive = try {
                engine?.setEnabled(true)
                true
            } catch (_: Exception) {
                false
            }
            if (!isLive) release()
            return isLive
        }

        release()
        engine = try {
            engineFactory(sessionId, onFrame).apply { setEnabled(true) }
        } catch (_: Exception) {
            null
        }
        isLive = engine != null
        activeSessionId = if (isLive) sessionId else -1
        return isLive
    }

    fun stop() {
        try {
            engine?.setEnabled(false)
        } catch (_: Exception) {
        }
        isLive = false
    }

    fun release() {
        stop()
        try {
            engine?.release()
        } catch (_: Exception) {
        }
        engine = null
        activeSessionId = -1
        isLive = false
    }
}
