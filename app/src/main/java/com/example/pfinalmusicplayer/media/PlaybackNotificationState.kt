package com.example.pfinalmusicplayer.media

import kotlin.random.Random

// Acciones de transporte aceptadas desde notificación, pantalla de bloqueo y audífonos
enum class MediaAction {
    PLAY_PAUSE,
    NEXT,
    PREVIOUS,
    STOP
}

// Estado acotado de la sesión multimedia listo para publicar en MediaSession y notificación
data class PlaybackSnapshot(
    val title: String,
    val artist: String,
    val positionMs: Long,
    val durationMs: Long,
    val speed: Float,
    val isPlaying: Boolean,
    val canSkipNext: Boolean,
    val canSkipPrevious: Boolean
)

// Contrato hacia el controlador de reproducción real o doble de pruebas
interface PlaybackCommandHandler {
    fun play()
    fun pause()
    fun next()
    fun previous()
    fun stop()
    fun seekTo(positionMs: Long)
}

// Funciones puras para construir el estado multimedia y resolver saltos circulares o aleatorios
object PlaybackStateReducer {

    fun buildSnapshot(
        title: String?,
        artist: String?,
        totalCount: Int,
        positionMs: Long,
        durationMs: Long,
        speed: Float,
        isPlaying: Boolean
    ): PlaybackSnapshot? {
        if (title == null || totalCount <= 0) return null
        val safeTitle = title.trim().ifEmpty { "Sin título" }
        val safeArtist = artist?.trim().orEmpty().ifEmpty { "Artista desconocido" }
        val canSkip = totalCount > 1
        return PlaybackSnapshot(
            title = safeTitle,
            artist = safeArtist,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            speed = speed.coerceIn(0.5f, 2.0f),
            isPlaying = isPlaying,
            canSkipNext = canSkip,
            canSkipPrevious = canSkip
        )
    }

    fun nextIndex(currentIndex: Int, totalCount: Int, shuffle: Boolean): Int {
        if (totalCount <= 0) return -1
        if (totalCount == 1) return 0
        val safeCurrent = currentIndex.coerceIn(0, totalCount - 1)
        if (shuffle) return indiceAleatorioDistinto(safeCurrent, totalCount)
        return (safeCurrent + 1) % totalCount
    }

    fun previousIndex(currentIndex: Int, totalCount: Int, shuffle: Boolean): Int {
        if (totalCount <= 0) return -1
        if (totalCount == 1) return 0
        val safeCurrent = currentIndex.coerceIn(0, totalCount - 1)
        if (shuffle) return indiceAleatorioDistinto(safeCurrent, totalCount)
        return if (safeCurrent > 0) safeCurrent - 1 else totalCount - 1
    }

    private fun indiceAleatorioDistinto(actual: Int, totalCount: Int): Int {
        var elegido = actual
        while (elegido == actual) {
            elegido = Random.nextInt(totalCount)
        }
        return elegido
    }
}

// Despacha comandos multimedia protegiendo la sesión ante excepciones o tiempos negativos
object MediaCommandDispatcher {

    fun dispatch(
        action: MediaAction,
        currentlyPlaying: Boolean,
        handler: PlaybackCommandHandler
    ): Boolean = SafeServiceStarter.runSafe {
        when (action) {
            MediaAction.PLAY_PAUSE -> if (currentlyPlaying) handler.pause() else handler.play()
            MediaAction.NEXT -> handler.next()
            MediaAction.PREVIOUS -> handler.previous()
            MediaAction.STOP -> handler.stop()
        }
    }

    fun dispatchSeek(positionMs: Long, handler: PlaybackCommandHandler): Boolean =
        SafeServiceStarter.runSafe {
            handler.seekTo(positionMs.coerceAtLeast(0L))
        }
}

// Puerto mínimo del servicio de reproducción para verificar en JVM el orden del contrato de primer plano
interface ServicioPrimerPlano {
    // Llama startForeground con la notificación real, o con una mínima si no hay pista activa
    fun publicarEnPrimerPlano(snapshot: PlaybackSnapshot?)
    fun detenerServicio()
    fun despachar(accion: MediaAction)
}

// Atiende cada arranque del servicio sin romper la promesa de primer plano de Android 8+:
// si el servicio se detiene sin haber llamado startForeground, el sistema cierra la app
object AtencionArranqueServicio {

    fun atender(
        accion: MediaAction?,
        snapshot: () -> PlaybackSnapshot?,
        servicio: ServicioPrimerPlano
    ) {
        when (accion) {
            MediaAction.STOP -> {
                servicio.despachar(MediaAction.STOP)
                servicio.detenerServicio()
            }
            MediaAction.PLAY_PAUSE, MediaAction.NEXT, MediaAction.PREVIOUS -> servicio.despachar(accion)
            null -> {
                // Un arranque sin acción llega por startForegroundService: primero cumplir, luego decidir
                val actual = snapshot()
                servicio.publicarEnPrimerPlano(actual)
                if (actual == null) servicio.detenerServicio()
            }
        }
    }
}

// Aísla errores de plataforma al iniciar servicios en primer plano o ejecutar acciones externas
object SafeServiceStarter {
    inline fun runSafe(block: () -> Unit): Boolean {
        return try {
            block()
            true
        } catch (_: Exception) {
            false
        }
    }
}
