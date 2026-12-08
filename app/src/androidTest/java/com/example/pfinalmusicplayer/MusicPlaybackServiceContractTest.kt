package com.example.pfinalmusicplayer

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.pfinalmusicplayer.media.MusicPlaybackService
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

// Prueba instrumentada de contrato del servicio multimedia: el servicio de reproducción
// cumple la promesa de primer plano de Android 8+ aunque no exista una pista activa
@RunWith(AndroidJUnit4::class)
class MusicPlaybackServiceContractTest {

    // MED-4: si el servicio se detiene sin llamar startForeground, Android cierra el proceso
    // y la instrumentación falla con "Process crashed" antes de llegar a la aserción
    @Test
    fun med4_arranqueEnPrimerPlanoSinPistaActiva_noCierraLaAppNiDejaNotificacion() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.runOnMainSync { MyMediaPlayer.songList = arrayListOf() }

        ContextCompat.startForegroundService(
            context,
            Intent(context, MusicPlaybackService::class.java)
        )
        Thread.sleep(ESPERA_ARRANQUE_MS)

        val notificaciones = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(
            "Sin pista activa no debe quedar la notificación de reproducción",
            notificaciones.activeNotifications.isEmpty()
        )
    }

    private companion object {
        const val ESPERA_ARRANQUE_MS = 4000L
    }
}
