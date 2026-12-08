package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.visualizer.AudioSpectrumProcessor
import com.example.pfinalmusicplayer.visualizer.SpectrumEngine
import com.example.pfinalmusicplayer.visualizer.SpectrumSessionCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Pruebas del procesador de espectro de audio: espectro FFT, suavizado y respaldo seguro
class AudioSpectrumProcessorTest {

    private class FakeEngine : SpectrumEngine {
        var isRunning = false
        var released = false
        override fun setEnabled(enabled: Boolean) { isRunning = enabled }
        override fun release() { released = true }
    }

    // VIS-1
    @Test
    fun vis1_computesNormalizedLogBandsAndSubbandEnergiesFromFft() {
        val fft = ByteArray(128)
        // Bins graves altos (pares re, im en indices bajos)
        fft[2] = 90
        fft[3] = 60
        fft[4] = 80
        fft[5] = 50
        fft[6] = 65
        fft[7] = 40
        // Bins agudos debiles
        fft[100] = 3
        fft[101] = 2

        val result = AudioSpectrumProcessor.analyzeFft(fft)

        assertEquals(AudioSpectrumProcessor.BAR_COUNT, result.bars.size)
        assertTrue(result.bars.all { it.isFinite() && it in 0f..1f })
        assertTrue(result.bass.isFinite() && result.bass in 0f..1f)
        assertTrue(result.mid.isFinite() && result.mid in 0f..1f)
        assertTrue(result.treble.isFinite() && result.treble in 0f..1f)
        assertTrue("La energía de graves debe superar a la de agudos", result.bass > result.treble)
    }

    // VIS-2
    @Test
    fun vis2_smoothRisesFasterOnAttackThanDecaysOnRelease() {
        val start = List(AudioSpectrumProcessor.BAR_COUNT) { 0.5f }
        val peak = List(AudioSpectrumProcessor.BAR_COUNT) { 1.0f }
        val silence = List(AudioSpectrumProcessor.BAR_COUNT) { 0.0f }

        val afterAttack = AudioSpectrumProcessor.smooth(start, peak, attack = 0.5f, release = 0.15f)
        val afterDecay = AudioSpectrumProcessor.smooth(start, silence, attack = 0.5f, release = 0.15f)

        val attackDelta = afterAttack.first() - start.first()
        val decayDelta = start.first() - afterDecay.first()
        assertTrue("El ataque ($attackDelta) debe superar a la caída ($decayDelta)", attackDelta > decayDelta)

        val secondDecay = AudioSpectrumProcessor.smooth(afterDecay, silence, attack = 0.5f, release = 0.15f)
        assertTrue(secondDecay.first() in 0f..afterDecay.first())
    }

    // VIS-3
    @Test
    fun vis3_emptyOrTinyFftFramesReturnZeroedBandsSafely() {
        for (input in listOf(ByteArray(0), ByteArray(3))) {
            val res = AudioSpectrumProcessor.analyzeFft(input)
            assertEquals(AudioSpectrumProcessor.BAR_COUNT, res.bars.size)
            assertTrue(res.bars.all { it == 0f })
            assertEquals(0f, res.bass, 0.0001f)
            assertEquals(0f, res.mid, 0.0001f)
            assertEquals(0f, res.treble, 0.0001f)
        }
    }

    // VIS-4
    @Test
    fun vis4_deniedPermissionOrEngineFailureFallsBackWithoutCrashing() {
        var created = 0
        val deniedCoord = SpectrumSessionCoordinator { _, _ ->
            created += 1
            FakeEngine()
        }

        assertFalse(deniedCoord.start(sessionId = 4, hasPermission = false) { })
        assertFalse(deniedCoord.isLive)
        assertEquals(0, created)

        val failingCoord = SpectrumSessionCoordinator { _, _ ->
            throw SecurityException("Sin permiso real")
        }
        assertFalse(failingCoord.start(sessionId = 4, hasPermission = true) { })
        assertFalse(failingCoord.isLive)

        val working = FakeEngine()
        val liveCoord = SpectrumSessionCoordinator { _, _ -> working }
        assertTrue(liveCoord.start(sessionId = 7, hasPermission = true) { })
        assertTrue(liveCoord.isLive)
        assertTrue(working.isRunning)

        liveCoord.release()
        assertFalse(liveCoord.isLive)
        assertTrue(working.released)
    }
}
