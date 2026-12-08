package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.media.AtencionArranqueServicio
import com.example.pfinalmusicplayer.media.MediaAction
import com.example.pfinalmusicplayer.media.MediaCommandDispatcher
import com.example.pfinalmusicplayer.media.PlaybackCommandHandler
import com.example.pfinalmusicplayer.media.PlaybackSnapshot
import com.example.pfinalmusicplayer.media.PlaybackStateReducer
import com.example.pfinalmusicplayer.media.SafeServiceStarter
import com.example.pfinalmusicplayer.media.ServicioPrimerPlano
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Pruebas de estado de notificación y controles multimedia: estado de notificación, índices y despachador seguro
class PlaybackNotificationStateTest {

    private class FakeHandler : PlaybackCommandHandler {
        var playCalls = 0
        var pauseCalls = 0
        var nextCalls = 0
        var prevCalls = 0
        var stopCalls = 0
        var lastSeekMs: Long? = null

        override fun play() { playCalls += 1 }
        override fun pause() { pauseCalls += 1 }
        override fun next() { nextCalls += 1 }
        override fun previous() { prevCalls += 1 }
        override fun stop() { stopCalls += 1 }
        override fun seekTo(positionMs: Long) { lastSeekMs = positionMs }
    }

    // MED-1
    @Test
    fun med1_buildsClampedSnapshotOrReturnsNullWhenNoActiveTrack() {
        assertNull(PlaybackStateReducer.buildSnapshot(null, null, 3, 100L, 200L, 1.0f, true))
        assertNull(PlaybackStateReducer.buildSnapshot("Song", "Artist", 0, 100L, 200L, 1.0f, true))

        val snapSingle = PlaybackStateReducer.buildSnapshot(
            title = "  ",
            artist = "",
            totalCount = 1,
            positionMs = -250L,
            durationMs = -10L,
            speed = 4.0f,
            isPlaying = false
        )
        assertNotNull(snapSingle)
        assertEquals("Sin título", snapSingle!!.title)
        assertEquals("Artista desconocido", snapSingle.artist)
        assertEquals(0L, snapSingle.positionMs)
        assertEquals(0L, snapSingle.durationMs)
        assertEquals(2.0f, snapSingle.speed, 0.001f)
        assertFalse(snapSingle.canSkipNext)
        assertFalse(snapSingle.canSkipPrevious)

        val snapMulti = PlaybackStateReducer.buildSnapshot("Drifting Away", "LoFi", 4, 5_000L, 180_000L, 0.2f, true)
        assertNotNull(snapMulti)
        assertEquals(0.5f, snapMulti!!.speed, 0.001f)
        assertTrue(snapMulti.canSkipNext)
        assertTrue(snapMulti.canSkipPrevious)
    }

    // MED-2
    @Test
    fun med2_computesCircularAndDistinctShuffleIndicesWithoutOverflow() {
        assertEquals(-1, PlaybackStateReducer.nextIndex(0, 0, shuffle = false))
        assertEquals(0, PlaybackStateReducer.nextIndex(0, 1, shuffle = true))
        assertEquals(0, PlaybackStateReducer.previousIndex(0, 1, shuffle = true))

        assertEquals(0, PlaybackStateReducer.nextIndex(2, 3, shuffle = false))
        assertEquals(2, PlaybackStateReducer.previousIndex(0, 3, shuffle = false))

        repeat(20) {
            val shuffledNext = PlaybackStateReducer.nextIndex(1, 3, shuffle = true)
            assertTrue(shuffledNext in 0..2)
            assertNotEquals(1, shuffledNext)

            val shuffledPrev = PlaybackStateReducer.previousIndex(1, 3, shuffle = true)
            assertTrue(shuffledPrev in 0..2)
            assertNotEquals(1, shuffledPrev)
        }
    }

    // MED-3
    @Test
    fun med3_dispatchesMediaCommandsAndClampsNegativeSeek() {
        val handler = FakeHandler()

        assertTrue(MediaCommandDispatcher.dispatch(MediaAction.PLAY_PAUSE, currentlyPlaying = false, handler))
        assertEquals(1, handler.playCalls)

        assertTrue(MediaCommandDispatcher.dispatch(MediaAction.PLAY_PAUSE, currentlyPlaying = true, handler))
        assertEquals(1, handler.pauseCalls)

        assertTrue(MediaCommandDispatcher.dispatch(MediaAction.NEXT, currentlyPlaying = true, handler))
        assertTrue(MediaCommandDispatcher.dispatch(MediaAction.PREVIOUS, currentlyPlaying = true, handler))
        assertTrue(MediaCommandDispatcher.dispatch(MediaAction.STOP, currentlyPlaying = true, handler))
        assertEquals(1, handler.nextCalls)
        assertEquals(1, handler.prevCalls)
        assertEquals(1, handler.stopCalls)

        assertTrue(MediaCommandDispatcher.dispatchSeek(-500L, handler))
        assertEquals(0L, handler.lastSeekMs)

        assertTrue(MediaCommandDispatcher.dispatchSeek(42_000L, handler))
        assertEquals(42_000L, handler.lastSeekMs)
    }

    // MED-4
    @Test
    fun med4_handlesHandlerExceptionsAndForegroundServiceDenialsWithoutCrashing() {
        val crashingHandler = object : PlaybackCommandHandler {
            override fun play() = throw IllegalStateException("MediaPlayer no preparado")
            override fun pause() = throw SecurityException("Sin foco")
            override fun next() = throw RuntimeException("Error")
            override fun previous() = throw RuntimeException("Error")
            override fun stop() = throw RuntimeException("Error")
            override fun seekTo(positionMs: Long) = throw IllegalStateException("Sin preparar")
        }

        assertFalse(MediaCommandDispatcher.dispatch(MediaAction.PLAY_PAUSE, currentlyPlaying = false, crashingHandler))
        assertFalse(MediaCommandDispatcher.dispatchSeek(1000L, crashingHandler))

        val ok = SafeServiceStarter.runSafe { throw SecurityException("Segundo plano bloqueado") }
        assertFalse(ok)
        assertTrue(SafeServiceStarter.runSafe { Unit })
    }
    // Doble del servicio que registra el orden de llamadas del contrato de primer plano
    private class ServicioRegistrado : ServicioPrimerPlano {
        val llamadas = mutableListOf<String>()
        override fun publicarEnPrimerPlano(snapshot: PlaybackSnapshot?) {
            llamadas += "primerPlano:" + (snapshot?.title ?: "minimo")
        }
        override fun detenerServicio() { llamadas += "detener" }
        override fun despachar(accion: MediaAction) { llamadas += "despachar:" + accion.name }
    }

    // MED-4: un arranque sin pista activa cumple primero el primer plano y solo después se detiene
    @Test
    fun med4_arranqueSinPistaActiva_publicaPrimerPlanoAntesDeDetener() {
        val servicio = ServicioRegistrado()

        AtencionArranqueServicio.atender(null, { null }, servicio)

        assertEquals(listOf("primerPlano:minimo", "detener"), servicio.llamadas)
    }

    // MED-4: con pista activa publica la notificación real y el servicio sigue vivo
    @Test
    fun med4_arranqueConPistaActiva_publicaNotificacionSinDetener() {
        val servicio = ServicioRegistrado()
        val snapshot = PlaybackStateReducer.buildSnapshot("Song", "Artist", 2, 0L, 1000L, 1.0f, true)

        AtencionArranqueServicio.atender(null, { snapshot }, servicio)

        assertEquals(listOf("primerPlano:Song"), servicio.llamadas)
    }

    // MED-4: las acciones de transporte solo despachan y STOP se despacha antes de detener
    @Test
    fun med4_accionesDeTransporteDespachanYStopDetieneDespues() {
        val transporte = ServicioRegistrado()
        AtencionArranqueServicio.atender(MediaAction.NEXT, { error("no debe consultarse") }, transporte)
        assertEquals(listOf("despachar:NEXT"), transporte.llamadas)

        val detencion = ServicioRegistrado()
        AtencionArranqueServicio.atender(MediaAction.STOP, { error("no debe consultarse") }, detencion)
        assertEquals(listOf("despachar:STOP", "detener"), detencion.llamadas)
    }
}
