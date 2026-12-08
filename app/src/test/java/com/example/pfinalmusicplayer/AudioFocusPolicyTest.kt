package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.media.CoordinadorFocoAudio
import com.example.pfinalmusicplayer.media.EventoAudio
import com.example.pfinalmusicplayer.media.PoliticaFocoAudio
import com.example.pfinalmusicplayer.media.ReproductorFoco
import com.example.pfinalmusicplayer.media.SistemaAudio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Pruebas de política de foco de audio: foco de audio, avisos breves y audífonos
class AudioFocusPolicyTest {

    // Doble del sistema de audio: concede o niega el foco y registra el receptor de audífonos
    private class SistemaFalso(var concede: Boolean = true) : SistemaAudio {
        var solicitudes = 0
        var liberaciones = 0
        var escuchandoAudifonos = false

        override fun solicitarFoco(): Boolean {
            solicitudes += 1
            return concede
        }
        override fun liberarFoco() { liberaciones += 1 }
        override fun escucharAudifonos(activo: Boolean) { escuchandoAudifonos = activo }
    }

    // Doble del reproductor único: registra pausas, reanudaciones y el último volumen aplicado
    private class ReproductorFalso(var sonando: Boolean = false) : ReproductorFoco {
        var pausas = 0
        var reanudaciones = 0
        var volumen = 1f

        override fun estaSonando(): Boolean = sonando
        override fun pausarPorSistema() { pausas += 1; sonando = false }
        override fun reanudarPorSistema() { reanudaciones += 1; sonando = true }
        override fun aplicarVolumen(volumen: Float) { this.volumen = volumen }
    }

    private fun sonandoConFoco(): Triple<SistemaFalso, ReproductorFalso, CoordinadorFocoAudio> {
        val sistema = SistemaFalso()
        val reproductor = ReproductorFalso()
        val coordinador = CoordinadorFocoAudio(sistema, reproductor)
        assertTrue(coordinador.antesDeSonar())
        reproductor.sonando = true
        return Triple(sistema, reproductor, coordinador)
    }

    // MED-6
    @Test
    fun med6_perdidaPermanenteMientrasSuena_pausaYNoReanudaAlRecuperar() {
        val (sistema, reproductor, coordinador) = sonandoConFoco()

        coordinador.alEvento(EventoAudio.PERDIDA_PERMANENTE)
        coordinador.alEvento(EventoAudio.RECUPERADO)

        assertEquals(1, reproductor.pausas)
        assertEquals(0, reproductor.reanudaciones)
        assertEquals(1, sistema.liberaciones)
    }

    // MED-6
    @Test
    fun med6_perdidaPermanenteSinReproduccion_noPausaNiReanuda() {
        val reproductor = ReproductorFalso(sonando = false)
        val coordinador = CoordinadorFocoAudio(SistemaFalso(), reproductor)

        coordinador.alEvento(EventoAudio.PERDIDA_PERMANENTE)
        coordinador.alEvento(EventoAudio.RECUPERADO)

        assertEquals(0, reproductor.pausas)
        assertEquals(0, reproductor.reanudaciones)
    }

    // MED-7
    @Test
    fun med7_perdidaTemporalMientrasSuena_pausaYReanudaAlRecuperar() {
        val (sistema, reproductor, coordinador) = sonandoConFoco()

        coordinador.alEvento(EventoAudio.PERDIDA_TEMPORAL)
        assertEquals(1, reproductor.pausas)
        assertEquals("Debe conservar el foco mientras espera recuperarlo", 0, sistema.liberaciones)

        coordinador.alEvento(EventoAudio.RECUPERADO)
        assertEquals(1, reproductor.reanudaciones)
        assertTrue(reproductor.sonando)
    }

    // MED-7
    @Test
    fun med7_pausaDelOyenteDuranteLaInterrupcion_noReanudaAlRecuperar() {
        val (_, reproductor, coordinador) = sonandoConFoco()

        coordinador.alEvento(EventoAudio.PERDIDA_TEMPORAL)
        coordinador.pausaDelOyente()
        coordinador.alEvento(EventoAudio.RECUPERADO)

        assertEquals(0, reproductor.reanudaciones)
    }

    // MED-7
    @Test
    fun med7_perdidaTemporalSinReproduccion_noReanudaAlRecuperar() {
        val reproductor = ReproductorFalso(sonando = false)
        val coordinador = CoordinadorFocoAudio(SistemaFalso(), reproductor)

        coordinador.alEvento(EventoAudio.PERDIDA_TEMPORAL)
        coordinador.alEvento(EventoAudio.RECUPERADO)

        assertEquals(0, reproductor.pausas)
        assertEquals(0, reproductor.reanudaciones)
    }

    // MED-8
    @Test
    fun med8_avisoBreve_atenuaSinPausarYRestauraAlTerminar() {
        val (_, reproductor, coordinador) = sonandoConFoco()

        coordinador.alEvento(EventoAudio.AVISO_BREVE)
        assertEquals(0, reproductor.pausas)
        assertEquals(PoliticaFocoAudio.VOLUMEN_AVISO, reproductor.volumen, 0.001f)

        coordinador.alEvento(EventoAudio.RECUPERADO)
        assertEquals(1f, reproductor.volumen, 0.001f)
        assertEquals(0, reproductor.reanudaciones)
    }

    // MED-8
    @Test
    fun med8_avisoBreveYVozDeVelvetAi_noSeAnulanEntreSi() {
        val (_, reproductor, coordinador) = sonandoConFoco()

        coordinador.vozHablando(true)
        coordinador.alEvento(EventoAudio.AVISO_BREVE)
        assertEquals(PoliticaFocoAudio.VOLUMEN_VOZ, reproductor.volumen, 0.001f)

        coordinador.vozHablando(false)
        assertEquals("El aviso sigue sonando", PoliticaFocoAudio.VOLUMEN_AVISO, reproductor.volumen, 0.001f)

        coordinador.vozHablando(true)
        coordinador.alEvento(EventoAudio.RECUPERADO)
        assertEquals("La voz sigue hablando", PoliticaFocoAudio.VOLUMEN_VOZ, reproductor.volumen, 0.001f)

        coordinador.vozHablando(false)
        assertEquals(1f, reproductor.volumen, 0.001f)
    }

    // MED-9
    @Test
    fun med9_audifonosFueraMientrasSuena_pausaSinReanudarAlReconectar() {
        val (sistema, reproductor, coordinador) = sonandoConFoco()
        assertTrue(sistema.escuchandoAudifonos)

        coordinador.alEvento(EventoAudio.AUDIFONOS_FUERA)
        coordinador.alEvento(EventoAudio.RECUPERADO)

        assertEquals(1, reproductor.pausas)
        assertEquals(0, reproductor.reanudaciones)
        assertFalse(sistema.escuchandoAudifonos)
    }

    // MED-9
    @Test
    fun med9_audifonosFueraEnPausa_noHaceNada() {
        val (sistema, reproductor, coordinador) = sonandoConFoco()
        coordinador.pausaDelOyente()
        reproductor.sonando = false

        coordinador.alEvento(EventoAudio.AUDIFONOS_FUERA)

        assertEquals(0, reproductor.pausas)
        assertFalse(sistema.escuchandoAudifonos)
    }

    // MED-10
    @Test
    fun med10_focoNegado_laPistaNoSuenaYNoEscuchaAudifonos() {
        val sistema = SistemaFalso(concede = false)
        val coordinador = CoordinadorFocoAudio(sistema, ReproductorFalso())

        assertFalse(coordinador.antesDeSonar())
        assertFalse(sistema.escuchandoAudifonos)
    }

    // MED-10
    @Test
    fun med10_focoConcedido_permiteSonarConVolumenCompleto() {
        val sistema = SistemaFalso(concede = true)
        val reproductor = ReproductorFalso()
        reproductor.volumen = 0f
        val coordinador = CoordinadorFocoAudio(sistema, reproductor)

        assertTrue(coordinador.antesDeSonar())
        assertEquals(1f, reproductor.volumen, 0.001f)
        assertTrue(sistema.escuchandoAudifonos)
    }
}
