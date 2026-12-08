package com.example.pfinalmusicplayer.dj

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

// Lector de voz en español del asistente con atenuación temporal de la música durante el habla
class VelvetVoiceSpeaker(
    context: Context,
    private val onDuckChange: (Boolean) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var ready = false
    private var tts: TextToSpeech? = null

    init {
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status != TextToSpeech.SUCCESS) {
                    ready = false
                    return@TextToSpeech
                }
                ready = configurarIdiomaEspanol()
                registrarProgreso()
            }
        } catch (_: Exception) {
            ready = false
        }
    }

    fun isAvailable(): Boolean = ready

    // Atenúa la música mientras lee la respuesta y restaura el volumen al terminar o fallar
    fun speak(texto: String): Boolean {
        val engine = tts ?: return false
        if (!ready || texto.isBlank()) return false
        onDuckChange(true)
        val utteranceId = UUID.randomUUID().toString()
        val status = try {
            engine.speak(texto, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        } catch (_: Exception) {
            TextToSpeech.ERROR
        }
        if (status == TextToSpeech.ERROR) {
            onDuckChange(false)
            return false
        }
        return true
    }

    fun stop() {
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        mainHandler.post { onDuckChange(false) }
    }

    fun shutdown() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        ready = false
    }

    private fun configurarIdiomaEspanol(): Boolean {
        val engine = tts ?: return false
        val locales = listOf(Locale.forLanguageTag("es-MX"), Locale.forLanguageTag("es-ES"))
        for (locale in locales) {
            val res = engine.setLanguage(locale)
            if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) {
                return true
            }
        }
        return false
    }

    private fun registrarProgreso() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                mainHandler.post { onDuckChange(false) }
            }

            @Deprecated("Requerido por versiones anteriores de TextToSpeech")
            override fun onError(utteranceId: String?) {
                mainHandler.post { onDuckChange(false) }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                mainHandler.post { onDuckChange(false) }
            }
        })
    }
}
