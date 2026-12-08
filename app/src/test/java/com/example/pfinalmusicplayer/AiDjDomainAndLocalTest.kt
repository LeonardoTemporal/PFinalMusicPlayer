package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.dj.AccionDj
import com.example.pfinalmusicplayer.dj.AdaptadorDjLocal
import com.example.pfinalmusicplayer.dj.AsistenteMusicalPort
import com.example.pfinalmusicplayer.dj.CancionResumen
import com.example.pfinalmusicplayer.dj.ConsultaDj
import com.example.pfinalmusicplayer.dj.CoordinadorAiDj
import com.example.pfinalmusicplayer.dj.ErrorDj
import com.example.pfinalmusicplayer.dj.ReproductorDjControl
import com.example.pfinalmusicplayer.dj.ResultadoDj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Pruebas del dominio de Velvet AI y motor local: dominio, puerto libre de proveedores y adaptador local
class AiDjDomainAndLocalTest {

    private class FakeControl : ReproductorDjControl {
        var playedIndex: Int? = null
        var paused = false
        var resumed = false
        var nextCount = 0
        var prevCount = 0
        var shuffle: Boolean? = null
        var repeat: Boolean? = null
        var speed: Float? = null
        var appliedPreset: StudioPreset? = null
        var appliedBass: Int? = null
        var onlineQuery: String? = null
        var mutated = false

        override fun reproducirIndice(indice: Int) {
            mutated = true
            playedIndex = indice
        }

        override fun pausar() {
            mutated = true
            paused = true
        }

        override fun reanudar() {
            mutated = true
            resumed = true
        }

        override fun siguiente() {
            mutated = true
            nextCount += 1
        }

        override fun anterior() {
            mutated = true
            prevCount += 1
        }

        override fun establecerAleatorio(activo: Boolean) {
            mutated = true
            shuffle = activo
        }

        override fun establecerRepetir(activo: Boolean) {
            mutated = true
            repeat = activo
        }

        override fun establecerVelocidad(velocidad: Float) {
            mutated = true
            speed = velocidad
        }

        override fun aplicarPerfilAcustico(perfil: StudioPreset) {
            mutated = true
            appliedPreset = perfil
        }

        override fun ajustarGraves(porciento: Int) {
            mutated = true
            appliedBass = porciento
        }

        override fun buscarYReproducirEnLinea(termino: String, reproducirInmediato: Boolean) {
            mutated = true
            onlineQuery = termino
        }
    }

    private val catalogo = listOf(
        CancionResumen(indice = 0, titulo = "At Ease", artista = "Velvet Studio", duracionMs = 180_000L),
        CancionResumen(indice = 1, titulo = "Drifting Away", artista = "LoFi Horizon", duracionMs = 210_000L),
        CancionResumen(indice = 2, titulo = "Quiet Fields", artista = "Luna Verde", duracionMs = 195_000L)
    )

    private fun consulta(
        mensaje: String,
        canciones: List<CancionResumen> = catalogo,
        indiceActual: Int = 0,
        graves: Int = 25
    ) = ConsultaDj(
        mensaje = mensaje,
        indiceActual = indiceActual,
        canciones = canciones,
        reproduciendo = true,
        aleatorioActivo = false,
        repetirActivo = false,
        velocidad = 1.0f,
        perfilAcustico = StudioPreset.FLAT,
        gravesPorciento = graves
    )

    private fun resolverArchivoDominio(nombre: String): File {
        val candidatos = listOf(
            File("src/main/java/com/example/pfinalmusicplayer/dj/$nombre"),
            File("app/src/main/java/com/example/pfinalmusicplayer/dj/$nombre")
        )
        return candidatos.firstOrNull { it.exists() }
            ?: error("No se encontró $nombre desde ${File(".").absolutePath}")
    }

    // AIDJ-1
    @Test
    fun aidj1_playbackAndModeCommandsExecuteOfflineOnPlayer() {
        val ctrl = FakeControl()
        val dj = CoordinadorAiDj(AdaptadorDjLocal(), ctrl)

        assertTrue(dj.procesar(consulta("pausa")) is ResultadoDj.Exito)
        assertTrue(ctrl.paused)

        assertTrue(dj.procesar(consulta("reanuda")) is ResultadoDj.Exito)
        assertTrue(ctrl.resumed)

        assertTrue(dj.procesar(consulta("siguiente")) is ResultadoDj.Exito)
        assertEquals(1, ctrl.nextCount)

        assertTrue(dj.procesar(consulta("anterior")) is ResultadoDj.Exito)
        assertEquals(1, ctrl.prevCount)

        assertTrue(dj.procesar(consulta("activa aleatorio")) is ResultadoDj.Exito)
        assertEquals(true, ctrl.shuffle)

        assertTrue(dj.procesar(consulta("desactiva repetir")) is ResultadoDj.Exito)
        assertEquals(false, ctrl.repeat)

        assertTrue(dj.procesar(consulta("velocidad 1.25x")) is ResultadoDj.Exito)
        assertEquals(1.25f, ctrl.speed)
    }

    // AIDJ-1
    @Test
    fun aidj1_searchesTrackByTitleOrArtistIgnoringAccentsAndCase() {
        val ctrl = FakeControl()
        val dj = CoordinadorAiDj(AdaptadorDjLocal(), ctrl)

        val porTitulo = dj.procesar(consulta("pon drifting"))
        assertTrue(porTitulo is ResultadoDj.Exito)
        assertEquals(1, ctrl.playedIndex)
        assertTrue((porTitulo as ResultadoDj.Exito).textoRespuesta.contains("Drifting Away"))

        val porArtista = dj.procesar(consulta("reproduce lúna verdé"))
        assertTrue(porArtista is ResultadoDj.Exito)
        assertEquals(2, ctrl.playedIndex)
        assertTrue((porArtista as ResultadoDj.Exito).textoRespuesta.contains("Quiet Fields"))
    }

    // AIDJ-2
    @Test
    fun aidj2_appliesAcousticPresetsAndClampedBassBoost() {
        val ctrl = FakeControl()
        val dj = CoordinadorAiDj(AdaptadorDjLocal(), ctrl)

        assertTrue(dj.procesar(consulta("perfil rock")) is ResultadoDj.Exito)
        assertEquals(StudioPreset.ROCK, ctrl.appliedPreset)

        assertTrue(dj.procesar(consulta("modo nocturno")) is ResultadoDj.Exito)
        assertEquals(StudioPreset.NIGHT, ctrl.appliedPreset)

        assertTrue(dj.procesar(consulta("PON BÀJOS")) is ResultadoDj.Exito)
        assertEquals(StudioPreset.BASS, ctrl.appliedPreset)

        assertTrue(dj.procesar(consulta("graves al 80%")) is ResultadoDj.Exito)
        assertEquals(80, ctrl.appliedBass)

        assertTrue(dj.procesar(consulta("sube graves", graves = 90)) is ResultadoDj.Exito)
        assertEquals(100, ctrl.appliedBass)

        assertTrue(dj.procesar(consulta("baja graves", graves = 10)) is ResultadoDj.Exito)
        assertEquals(0, ctrl.appliedBass)
    }

    // AIDJ-3
    @Test
    fun aidj3_rejectsUnknownOrOutOfBoundsPortOutputsWithoutMutatingPlayer() {
        val salidasInvalidas = listOf(
            ResultadoDj.Exito("Borrado", AccionDj.AccionDesconocida("borrar_todo")),
            ResultadoDj.Exito("Pista", AccionDj.ReproducirPista(99)),
            ResultadoDj.Exito("Negativo", AccionDj.ReproducirPista(-1)),
            ResultadoDj.Exito("Turbo", AccionDj.CambiarVelocidad(3.0f)),
            ResultadoDj.Exito("Raro", AccionDj.AplicarPerfilAcustico(StudioPreset.CUSTOM)),
            ResultadoDj.Exito("Exceso", AccionDj.AjustarGraves(150)),
            ResultadoDj.Exito("   ", AccionDj.Pausar)
        )

        for (crudo in salidasInvalidas) {
            val ctrl = FakeControl()
            val puerto = AsistenteMusicalPort { crudo }
            val resultado = CoordinadorAiDj(puerto, ctrl).procesar(consulta("pausa"))

            assertFalse("No debe mutar ante respuesta inválida: $crudo", ctrl.mutated)
            assertTrue("Debe devolver Fallo: $crudo", resultado is ResultadoDj.Fallo)
            assertEquals(ErrorDj.SALIDA_INVALIDA, (resultado as ResultadoDj.Fallo).error)
        }
    }

    // AIDJ-3
    @Test
    fun aidj3_domainAndPortFilesContainZeroExternalProviderReferences() {
        val prohibidos = listOf(
            "openrouter", "deepseek", "gemini", "fastapi", "cloudflare",
            "okhttp", "retrofit", "openverse", "jamendo", "hearthis", "coil", "shimmer"
        )
        val archivos = listOf(resolverArchivoDominio("AiDjDomain.kt"), resolverArchivoDominio("AdaptadorDjLocal.kt"))

        for (archivo in archivos) {
            val texto = archivo.readText().lowercase()
            for (termino in prohibidos) {
                assertFalse("El dominio ${archivo.name} no debe nombrar '$termino'", texto.contains(termino))
            }
        }
    }

    // AIDJ-4
    @Test
    fun aidj4_blankEmptyCatalogOrUnknownPromptsKeepPlaybackUntouchedWithExamples() {
        val entradas = listOf(
            consulta("   "),
            consulta("pon drifting", canciones = emptyList()),
            consulta("pon bohemian rhapsody"),
            consulta("cuanto pesa un elefante")
        )

        for (entrada in entradas) {
            val ctrl = FakeControl()
            val dj = CoordinadorAiDj(AdaptadorDjLocal(), ctrl)
            val res = dj.procesar(entrada)

            assertFalse("No debe mutar ante entrada '${entrada.mensaje}'", ctrl.mutated)
            assertTrue(res is ResultadoDj.Exito)
            val texto = (res as ResultadoDj.Exito).textoRespuesta.lowercase()
            assertTrue("Debe orientar al usuario en español", texto.contains("ejemplo") || texto.contains("prueba") || texto.contains("no hay canciones"))
        }
    }

    // AIDJ-10
    @Test
    fun aidj10_recommendsByGenreOrSimilarTrackAndTriggersOnlineSearchWhenSingleSong() {
        val bibliotecaConUnSoloTema = listOf(
            CancionResumen(
                indice = 0,
                titulo = "One More Time",
                artista = "Daft Punk",
                duracionMs = 30_000L,
                genero = "Electronic"
            )
        )
        val ctrlUnSolo = FakeControl()
        val djUnSolo = CoordinadorAiDj(AdaptadorDjLocal(), ctrlUnSolo)
        val recGeneroActual = djUnSolo.procesar(consulta("recomiéndame una canción de ese género", canciones = bibliotecaConUnSoloTema, indiceActual = 0))
        assertTrue(recGeneroActual is ResultadoDj.Exito)
        val accionActual = (recGeneroActual as ResultadoDj.Exito).accion
        assertTrue("Con una sola pista debe buscar catálogo en línea", accionActual is AccionDj.BuscarEnCatalogoEnLinea)
        assertTrue((ctrlUnSolo.onlineQuery ?: "").isNotBlank())

        val bibliotecaVariada = listOf(
            CancionResumen(0, "One More Time", "Daft Punk", 30_000L, genero = "Electronic"),
            CancionResumen(1, "Bohemian Rhapsody", "Queen", 350_000L, genero = "Rock"),
            CancionResumen(2, "Instant Crush", "Daft Punk", 320_000L, genero = "Electronic")
        )
        val ctrlVariada = FakeControl()
        val djVariada = CoordinadorAiDj(AdaptadorDjLocal(), ctrlVariada)
        val recMismoGenero = djVariada.procesar(consulta("recomienda otra parecida de ese género", canciones = bibliotecaVariada, indiceActual = 0))
        assertTrue(recMismoGenero is ResultadoDj.Exito)
        assertEquals(2, ctrlVariada.playedIndex)

        val ctrlCharla = FakeControl()
        val saludo = CoordinadorAiDj(AdaptadorDjLocal(), ctrlCharla).procesar(consulta("hola, qué perfil me recomiendas para estudiar?"))
        assertTrue(saludo is ResultadoDj.Exito)
        assertFalse(ctrlCharla.mutated)
        assertTrue((saludo as ResultadoDj.Exito).textoRespuesta.isNotBlank())
    }
}
