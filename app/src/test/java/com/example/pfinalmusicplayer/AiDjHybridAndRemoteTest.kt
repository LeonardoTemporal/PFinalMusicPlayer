package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.dj.AccionDj
import com.example.pfinalmusicplayer.dj.AdaptadorDjHibrido
import com.example.pfinalmusicplayer.dj.AdaptadorDjLocal
import com.example.pfinalmusicplayer.dj.AsistenteMusicalPort
import com.example.pfinalmusicplayer.dj.CancionResumen
import com.example.pfinalmusicplayer.dj.ConfigDjRemoto
import com.example.pfinalmusicplayer.dj.ConsultaDj
import com.example.pfinalmusicplayer.dj.CoordinadorAiDj
import com.example.pfinalmusicplayer.dj.ErrorDj
import com.example.pfinalmusicplayer.dj.ParserRespuestaRemotaDj
import com.example.pfinalmusicplayer.dj.PistaCatalogoSugerida
import com.example.pfinalmusicplayer.dj.PrefsConfigDjRemoto
import com.example.pfinalmusicplayer.dj.ReproductorDjControl
import com.example.pfinalmusicplayer.dj.ResultadoDj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Pruebas de integración híbrida y cliente remoto (AIDJ-6, AIDJ-12): adaptador remoto estructurado
class AiDjHybridAndRemoteTest {

    private class FakeControl : ReproductorDjControl {
        var playedIndex: Int? = null
        var preset: StudioPreset? = null
        var bass: Int? = null
        var onlineQuery: String? = null
        var customBandsDb: List<Int>? = null
        var spectrumLive: Boolean? = null
        var suggestedCount: Int = 0

        override fun reproducirIndice(indice: Int) { playedIndex = indice }
        override fun pausar() = Unit
        override fun reanudar() = Unit
        override fun siguiente() = Unit
        override fun anterior() = Unit
        override fun establecerAleatorio(activo: Boolean) = Unit
        override fun establecerRepetir(activo: Boolean) = Unit
        override fun establecerVelocidad(velocidad: Float) = Unit
        override fun aplicarPerfilAcustico(perfil: StudioPreset) { preset = perfil }
        override fun ajustarGraves(porciento: Int) { bass = porciento }
        override fun aplicarBandasEq(gananciasDb: List<Int>) { customBandsDb = gananciasDb }
        override fun alternarEspectro(fftVivo: Boolean) { spectrumLive = fftVivo }
        override fun buscarYReproducirEnLinea(termino: String, reproducirInmediato: Boolean) { onlineQuery = termino }
        override fun reproducirPistasSugeridas(
            termino: String,
            pistas: List<PistaCatalogoSugerida>,
            reproducirInmediato: Boolean
        ) {
            onlineQuery = termino
            suggestedCount = pistas.size
        }
    }

    private val catalogo = listOf(
        CancionResumen(0, "At Ease", "Velvet Studio", 180_000L),
        CancionResumen(1, "Drifting Away", "LoFi Horizon", 210_000L)
    )

    private fun consulta(msg: String) = ConsultaDj(
        mensaje = msg,
        indiceActual = 0,
        canciones = catalogo,
        reproduciendo = true,
        aleatorioActivo = false,
        repetirActivo = false,
        velocidad = 1.0f,
        perfilAcustico = StudioPreset.FLAT,
        gravesPorciento = 20
    )

    // AIDJ-6
    @Test
    fun aidj6_parsesStructuredRemoteJsonAndExecutesValidRemoteAction() {
        val rockJson = """{"reply":"Activaré el perfil Rock para tu pista.","action":"perfil_acustico","preset":"ROCK"}"""
        val rockParsed = ParserRespuestaRemotaDj.parsear(rockJson)
        assertTrue(rockParsed is ResultadoDj.Exito)
        assertEquals(AccionDj.AplicarPerfilAcustico(StudioPreset.ROCK), (rockParsed as ResultadoDj.Exito).accion)

        val playJson = """{"reply":"Poniendo \"Drifting Away\".","action":"reproducir_pista","track_index":1}"""
        val playParsed = ParserRespuestaRemotaDj.parsear(playJson)
        assertTrue(playParsed is ResultadoDj.Exito)
        assertEquals(AccionDj.ReproducirPista(1), (playParsed as ResultadoDj.Exito).accion)

        val ctrl = FakeControl()
        val hibrido = AdaptadorDjHibrido(
            local = AdaptadorDjLocal(),
            remoto = AsistenteMusicalPort { rockParsed },
            remotoActivo = { true }
        )
        val res = CoordinadorAiDj(hibrido, ctrl).procesar(consulta("pon rock espacial"))
        assertTrue(res is ResultadoDj.Exito)
        assertEquals(StudioPreset.ROCK, ctrl.preset)
    }

    // AIDJ-12: el respaldo local solo actúa cuando el oyente lo activó expresamente
    @Test
    fun aidj12_manualLocalFallbackResolvesRemoteFailureOrInvalidOutputInSameTurn() {
        val jsonCorrupto = ParserRespuestaRemotaDj.parsear("no-es-json")
        assertTrue(jsonCorrupto is ResultadoDj.Fallo)

        val fallosRemotos = listOf(
            AsistenteMusicalPort { ResultadoDj.Fallo(ErrorDj.LIMITE_EXCEDIDO, "429") },
            AsistenteMusicalPort { ResultadoDj.Fallo(ErrorDj.NO_DISPONIBLE, "503") },
            AsistenteMusicalPort { ResultadoDj.Exito("Bad", AccionDj.ReproducirPista(99)) },
            AsistenteMusicalPort { ResultadoDj.Exito("Bad", AccionDj.AccionDesconocida("wipe")) },
            AsistenteMusicalPort { throw RuntimeException("Timeout de socket") }
        )

        for (remoto in fallosRemotos) {
            val ctrl = FakeControl()
            val hibrido = AdaptadorDjHibrido(
                local = AdaptadorDjLocal(),
                remoto = remoto,
                remotoActivo = { true },
                permitirRespaldoLocal = { true }
            )
            val res = CoordinadorAiDj(hibrido, ctrl).procesar(consulta("pon drifting"))
            assertTrue("Debe resolver localmente tras fallo remoto", res is ResultadoDj.Exito)
            val texto = (res as ResultadoDj.Exito).textoRespuesta
            assertTrue("Debe avisar respaldo local: $texto", texto.startsWith("(Respaldo local)"))
            assertEquals(1, ctrl.playedIndex)
        }
    }

    // AIDJ-11
    @Test
    fun aidj11_parsesRemoteCatalogSearchActionAndValidatesBounds() {
        val validJson = """{"reply":"Buscando electrónica parecida en el catálogo.","action":"buscar_catalogo","query":"Daft Punk electronic","active":true}"""
        val parsed = ParserRespuestaRemotaDj.parsear(validJson)
        assertTrue(parsed is ResultadoDj.Exito)
        assertEquals(
            AccionDj.BuscarEnCatalogoEnLinea("Daft Punk electronic", true),
            (parsed as ResultadoDj.Exito).accion
        )

        val ctrl = FakeControl()
        val hibrido = AdaptadorDjHibrido(
            local = AdaptadorDjLocal(),
            remoto = AsistenteMusicalPort { parsed },
            remotoActivo = { true }
        )
        val res = CoordinadorAiDj(hibrido, ctrl).procesar(consulta("recomiéndame electrónica"))
        assertTrue(res is ResultadoDj.Exito)
        assertEquals("Daft Punk electronic", ctrl.onlineQuery)

        val blankQuery = ParserRespuestaRemotaDj.parsear("""{"reply":"Inválida","action":"buscar_catalogo","query":"   "}""")
        assertTrue(blankQuery is ResultadoDj.Exito)
        assertEquals(AccionDj.SoloResponder, (blankQuery as ResultadoDj.Exito).accion)
    }

    // AIDJ-12
    @Test
    fun aidj12_enforcesCloudOnlyProvisioningAndMultiActionExecution() {
        val autoCfg = PrefsConfigDjRemoto.resolverConfigEfectiva(
            guardada = null,
            edicionManual = false,
            ultimaUrlAprovisionada = "",
            urlAprovisionada = "https://tunel-demo.trycloudflare.com",
            tokenAprovisionado = "tok-demo-123"
        )
        assertTrue(autoCfg.activo)
        // El respaldo local está activo por omisión (AIDJ-24)
        assertTrue(autoCfg.respaldoLocalPermitido)
        assertEquals("https://tunel-demo.trycloudflare.com", autoCfg.baseUrl)
        assertEquals("tok-demo-123", autoCfg.appToken)

        var localInvocado = false
        val soloNube = AdaptadorDjHibrido(
            local = AsistenteMusicalPort {
                localInvocado = true
                ResultadoDj.Exito("Local", AccionDj.Pausar)
            },
            remoto = AsistenteMusicalPort { ResultadoDj.Fallo(ErrorDj.NO_DISPONIBLE, "Sin enlace remoto") },
            remotoActivo = { true },
            permitirRespaldoLocal = { false }
        )
        val fallo = soloNube.interpretar(consulta("pon drifting"))
        assertTrue(fallo is ResultadoDj.Fallo)
        assertFalse("En modo nube exclusivo jamás debe caer al motor local", localInvocado)

        val multiJson = """
            {
              "reply": "Reproduzco **Midnight Drive** con curva en V y espectro vivo.",
              "actions": [
                {"action": "buscar_catalogo", "query": "synthwave", "active": true},
                {"action": "ecualizador_bandas", "bands_db": [5, 2, -1, 3, 6]},
                {"action": "modo_espectro", "active": true}
              ],
              "suggestions": ["Sube graves al 80%", "Muestra la letra"],
              "catalog_tracks": [
                {
                  "id": "cc-1",
                  "title": "Midnight Drive",
                  "artist": "Herr Doktor",
                  "genre": "Synthwave",
                  "duration_ms": 220000,
                  "stream_url": "https://cdn.example.com/midnight.mp3",
                  "artwork_url": "https://cdn.example.com/midnight.jpg",
                  "license": "CC BY-SA 3.0"
                }
              ]
            }
        """.trimIndent()
        val parsed = ParserRespuestaRemotaDj.parsear(multiJson)
        assertTrue(parsed is ResultadoDj.Exito)
        val exito = parsed as ResultadoDj.Exito
        assertEquals(2, exito.sugerencias.size)

        val ctrl = FakeControl()
        val resMulti = CoordinadorAiDj({ exito }, ctrl).procesar(consulta("pon synthwave con eq"))
        assertTrue(resMulti is ResultadoDj.Exito)
        assertEquals("synthwave", ctrl.onlineQuery)
        assertEquals(1, ctrl.suggestedCount)
        assertEquals(listOf(5, 2, -1, 3, 6), ctrl.customBandsDb)
        assertEquals(true, ctrl.spectrumLive)
    }
}
