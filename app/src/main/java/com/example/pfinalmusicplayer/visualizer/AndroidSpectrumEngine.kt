package com.example.pfinalmusicplayer.visualizer

import android.media.audiofx.Visualizer

// Adaptador nativo de captura espectral FFT sobre el audioSessionId activo de MediaPlayer
class AndroidSpectrumEngine(
    sessionId: Int,
    private val onFrame: (ByteArray) -> Unit
) : SpectrumEngine {

    private val visualizer = Visualizer(sessionId).apply {
        val range = Visualizer.getCaptureSizeRange()
        val chosen = listOf(256, 128).firstOrNull { it in range[0]..range[1] } ?: range[0]
        captureSize = chosen
        setDataCaptureListener(
            object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(
                    visualizer: Visualizer?,
                    waveform: ByteArray?,
                    samplingRate: Int
                ) = Unit

                override fun onFftDataCapture(
                    visualizer: Visualizer?,
                    fft: ByteArray?,
                    samplingRate: Int
                ) {
                    if (fft != null) {
                        onFrame(fft)
                    }
                }
            },
            Visualizer.getMaxCaptureRate() / 2,
            false,
            true
        )
    }

    override fun setEnabled(enabled: Boolean) {
        visualizer.enabled = enabled
    }

    override fun release() {
        try {
            visualizer.enabled = false
        } catch (_: Exception) {
        }
        visualizer.release()
    }
}
