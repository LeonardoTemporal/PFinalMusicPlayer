package com.example.pfinalmusicplayer.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

// Adaptador Android del foco de audio y de la desconexión de audífonos; las reglas viven en PoliticaFocoAudio
class AudioFocusController(
    context: Context,
    private val alEvento: (EventoAudio) -> Unit
) : SistemaAudio {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val listener = AudioManager.OnAudioFocusChangeListener { cambio ->
        traducir(cambio)?.let(alEvento)
    }
    private var solicitud: AudioFocusRequest? = null
    private var escuchando = false

    // Recibe el aviso del sistema cuando el audio pasaría de audífonos a la bocina del teléfono
    private val receptorAudifonos = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                alEvento(EventoAudio.AUDIFONOS_FUERA)
            }
        }
    }

    override fun solicitarFoco(): Boolean {
        val resultado = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // En Android 8+ el sistema atenúa solo ante avisos breves y no llama al listener
            val peticion = solicitud ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setOnAudioFocusChangeListener(listener, handler)
                .build()
                .also { solicitud = it }
            audioManager.requestAudioFocus(peticion)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        return resultado == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    override fun liberarFoco() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            solicitud?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(listener)
        }
    }

    override fun escucharAudifonos(activo: Boolean) {
        if (activo == escuchando) return
        if (activo) {
            // Difusión protegida: solo el sistema puede enviarla, así que exportar no permite suplantarla
            ContextCompat.registerReceiver(
                appContext,
                receptorAudifonos,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_EXPORTED
            )
        } else {
            try {
                appContext.unregisterReceiver(receptorAudifonos)
            } catch (_: IllegalArgumentException) {
                // Ya estaba desregistrado
            }
        }
        escuchando = activo
    }

    private fun traducir(cambio: Int): EventoAudio? = when (cambio) {
        AudioManager.AUDIOFOCUS_LOSS -> EventoAudio.PERDIDA_PERMANENTE
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> EventoAudio.PERDIDA_TEMPORAL
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> EventoAudio.AVISO_BREVE
        AudioManager.AUDIOFOCUS_GAIN -> EventoAudio.RECUPERADO
        else -> null
    }
}
