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
import com.example.pfinalmusicplayer.dj.IndicadorModoDj
import com.example.pfinalmusicplayer.dj.ModoAsistenteDj
import com.example.pfinalmusicplayer.dj.PrefsConfigDjRemoto
import com.example.pfinalmusicplayer.dj.ReproductorDjControl
import com.example.pfinalmusicplayer.dj.ResultadoDj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Pruebas de respaldo local: respaldo local automático cuando la nube falla y cobertura del motor local en la demo
class AiDjLocalFallbackTest {

    private val biblioteca = listOf(
        CancionResumen(indice = 0, titulo = "At Ease", artista = "Hazelwood", duracionMs = 180_000L),
        CancionResumen(indice = 1, titulo = "Drifting Away", artista = "shandr", duracionMs = 210_000L),
        CancionResumen(indice = 2, titulo = "Enjoy", artista = "Pufino", duracionMs = 200_000L),
        CancionResumen(indice = 3, titulo = "Quiet Fields", artista = "Dagored", duracionMs = 195_000L)
    )

    private val local = AdaptadorDjLocal()

    private fun consulta(mensaje: String) = ConsultaDj(
        mensaje = mensaje,
        indiceActual = 0,
        canciones = biblioteca,
        reproduciendo = true,
        aleatorioActivo = false,
        repetirActivo = false,
        velocidad = 1.0f,
        perfilAcustico = StudioPreset.FLAT,
        gravesPorciento = 25
    )

    private fun exito(mensaje: String): ResultadoDj.Exito {
        val r = local.interpretar(consulta(mensaje))
        assertTrue("«$mensaje» debió reconocerse: $r", r is ResultadoDj.Exito)
        return r as ResultadoDj.Exito
    }

    private fun acciones(r: ResultadoDj.Exito): List<AccionDj> = listOf(r.accion) + r.accionesAdicionales

    private fun hibridoQueFalla(falla: () -> ResultadoDj) = AdaptadorDjHibrido(
        local = local,
        remoto = AsistenteMusicalPort { falla() },
        remotoActivo = { true },
        permitirRespaldoLocal = { true }
    )

    // AIDJ-24
    @Test
    fun aidj24_respaldoLocalActivoPorOmision() {
        assertTrue(ConfigDjRemoto().respaldoLocalPermitido)
        val conProvision = PrefsConfigDjRemoto.resolverConfigEfectiva(
            guardada = null,
            edicionManual = false,
            ultimaUrlAprovisionada = "",
            urlAprovisionada = "https://tunel-demo.trycloudflare.com",
            tokenAprovisionado = "tok-demo"
        )
        assertTrue(conProvision.activo)
        assertTrue(conProvision.respaldoLocalPermitido)
        val sinProvision = PrefsConfigDjRemoto.resolverConfigEfectiva(
            guardada = null,
            edicionManual = false,
            ultimaUrlAprovisionada = "",
            urlAprovisionada = "",
            tokenAprovisionado = ""
        )
        assertTrue(sinProvision.respaldoLocalPermitido)
    }

    // AIDJ-24
    @Test
    fun aidj24_elOyentePuedeDesactivarElRespaldo() {
        val url = "https://tunel-demo.trycloudflare.com"
        val guardada = ConfigDjRemoto(baseUrl = url, appToken = "tok", activo = true, respaldoLocalPermitido = false)
        val efectiva = PrefsConfigDjRemoto.resolverConfigEfectiva(
            guardada = guardada,
            edicionManual = false,
            ultimaUrlAprovisionada = url,
            urlAprovisionada = url,
            tokenAprovisionado = "tok"
        )
        assertFalse(efectiva.respaldoLocalPermitido)
    }

    // AIDJ-24
    @Test
    fun aidj24_cadaFallaDeLaNubeRespondeConElMotorLocalYLoAvisa() {
        val fallas: List<() -> ResultadoDj> = listOf(
            { ResultadoDj.Fallo(ErrorDj.LIMITE_EXCEDIDO, "429") },
            { ResultadoDj.Fallo(ErrorDj.NO_DISPONIBLE, "5xx o acceso rechazado") },
            { ResultadoDj.Fallo(ErrorDj.TIEMPO_AGOTADO, "tiempo agotado") },
            { ResultadoDj.Fallo(ErrorDj.SIN_RED, "sin red") },
            { ResultadoDj.Fallo(ErrorDj.SALIDA_INVALIDA, "json inválido") },
            { ResultadoDj.Exito("índice inválido", AccionDj.ReproducirPista(99)) },
            { throw IllegalStateException("caída inesperada") }
        )
        for (falla in fallas) {
            val r = hibridoQueFalla(falla).interpretar(consulta("pausa"))
            assertTrue("Debió responder el motor local: $r", r is ResultadoDj.Exito)
            r as ResultadoDj.Exito
            assertEquals(AccionDj.Pausar, r.accion)
            assertTrue(r.textoRespuesta, r.textoRespuesta.startsWith(AdaptadorDjHibrido.AVISO_RESPALDO_LOCAL))
        }
    }

    // AIDJ-24
    @Test
    fun aidj24_sinNubeConfiguradaTambienAvisaQueEsRespaldoLocal() {
        val hibrido = AdaptadorDjHibrido(
            local = local,
            remoto = null,
            remotoActivo = { false },
            permitirRespaldoLocal = { true }
        )
        val r = hibrido.interpretar(consulta("pausa"))
        assertTrue(r is ResultadoDj.Exito)
        r as ResultadoDj.Exito
        assertEquals(AccionDj.Pausar, r.accion)
        assertTrue(r.textoRespuesta, r.textoRespuesta.startsWith(AdaptadorDjHibrido.AVISO_RESPALDO_LOCAL))
    }

    // AIDJ-24
    @Test
    fun aidj24_unaConsultaCanceladaNoActivaElRespaldo() {
        var localInvocado = false
        val hibrido = AdaptadorDjHibrido(
            local = AsistenteMusicalPort {
                localInvocado = true
                ResultadoDj.Exito("Local", AccionDj.Pausar)
            },
            remoto = AsistenteMusicalPort { ResultadoDj.Fallo(ErrorDj.CANCELADA, "cancelada") },
            remotoActivo = { true },
            permitirRespaldoLocal = { true }
        )
        val r = hibrido.interpretar(consulta("pausa"))
        assertTrue(r is ResultadoDj.Fallo && r.error == ErrorDj.CANCELADA)
        assertFalse(localInvocado)
    }

    // AIDJ-25
    @Test
    fun aidj25_motorLocalCubreLasFuncionesDelEstudio() {
        assertEquals(AccionDj.MostrarLetraSincronizada, exito("muestra la letra").accion)
        assertEquals(AccionDj.GestionarCaratulaHd(restaurarOriginal = false), exito("pon la carátula en HD").accion)
        assertEquals(AccionDj.GestionarCaratulaHd(restaurarOriginal = true), exito("restaura la portada original").accion)
        assertEquals(AccionDj.AlternarEspectro(fftVivo = true), exito("activa el espectro en vivo").accion)
        assertEquals(AccionDj.AlternarEspectro(fftVivo = false), exito("cambia a la onda suave").accion)
        assertEquals(AccionDj.AlternarFavoritoActual(activo = true), exito("agrega esta canción a favoritos").accion)
        assertEquals(AccionDj.AlternarFavoritoActual(activo = false), exito("quita esta canción de favoritos").accion)
    }

    // AIDJ-25
    @Test
    fun aidj25_motorLocalBuscaUnTerminoEnElCatalogoEnLinea() {
        assertEquals(
            AccionDj.BuscarEnCatalogoEnLinea("lofi", true),
            exito("busca lofi en el catálogo en línea").accion
        )
    }

    // AIDJ-25
    @Test
    fun aidj25_motorLocalDiceQueEstaSonando() {
        val r = exito("¿Qué está sonando?")
        assertEquals(AccionDj.SoloResponder, r.accion)
        assertTrue(r.textoRespuesta, r.textoRespuesta.contains("At Ease"))
    }

    // AIDJ-26
    @Test
    fun aidj26_ordenCompuestaEjecutaTodasLasPartesEnOrden() {
        val r = exito("pausa y sube los graves")
        val a = acciones(r)
        assertEquals(2, a.size)
        assertEquals(AccionDj.Pausar, a[0])
        assertTrue(a[1] is AccionDj.AjustarGraves)

        assertEquals(
            listOf(AccionDj.AplicarPerfilAcustico(StudioPreset.NIGHT), AccionDj.MostrarLetraSincronizada),
            acciones(exito("activa el modo noche y luego muestra la letra"))
        )
    }

    // AIDJ-26
    @Test
    fun aidj26_siUnaParteNoSeReconoceSeInterpretaLaFraseCompleta() {
        assertEquals(listOf<AccionDj>(AccionDj.Pausar), acciones(exito("pausa y pon la canción de los planetas")))
        assertEquals(1, acciones(exito("recomiéndame rock y pop")).size)
    }

    // AIDJ-1: «para» como preposición no pausa la música ni desactiva modos
    @Test
    fun aidj1_paraComoPreposicionNoPausaLaMusica() {
        val r = local.interpretar(consulta("ecualiza para audífonos"))
        assertFalse("No debe pausar: $r", r is ResultadoDj.Exito && r.accion == AccionDj.Pausar)
        assertEquals(AccionDj.Pausar, exito("para la música").accion)
        assertEquals(AccionDj.AlternarAleatorio(true), exito("pon el aleatorio para la fiesta").accion)
    }

    // AIDJ-1: pista pedida como «título de artista» o solo por artista
    @Test
    fun aidj1_pistaPorTituloYArtista() {
        assertEquals(AccionDj.ReproducirPista(1), exito("pon Drifting Away de shandr").accion)
        assertEquals(AccionDj.ReproducirPista(2), exito("reproduce algo de Pufino").accion)
    }

    // AIDJ-1
    @Test
    fun aidj1_activaLaRepeticion() {
        assertEquals(AccionDj.AlternarRepetir(true), exito("activa la repetición").accion)
    }

    // AIDJ-2
    @Test
    fun aidj2_ecualizaParaVoces() {
        assertEquals(AccionDj.AplicarPerfilAcustico(StudioPreset.VOCAL), exito("ecualiza para voces").accion)
    }

    // AIDJ-10
    @Test
    fun aidj10_recomiendaMusicaRelajante() {
        assertEquals(
            AccionDj.BuscarEnCatalogoEnLinea("lofi chill beats", true),
            exito("recomiéndame música relajante").accion
        )
    }

    // ---------- Casos límite adicionales del motor local ----------

    private fun exitoCon(mensaje: String, canciones: List<CancionResumen>): ResultadoDj.Exito {
        val r = local.interpretar(consulta(mensaje).copy(canciones = canciones))
        assertTrue("«$mensaje» debió reconocerse: $r", r is ResultadoDj.Exito)
        return r as ResultadoDj.Exito
    }

    private object ControlSinEfectos : ReproductorDjControl {
        override fun reproducirIndice(indice: Int) {}
        override fun pausar() {}
        override fun reanudar() {}
        override fun siguiente() {}
        override fun anterior() {}
        override fun establecerAleatorio(activo: Boolean) {}
        override fun establecerRepetir(activo: Boolean) {}
        override fun establecerVelocidad(velocidad: Float) {}
        override fun aplicarPerfilAcustico(perfil: StudioPreset) {}
        override fun ajustarGraves(porciento: Int) {}
    }

    // AIDJ-17: el aviso de lo omitido sobrevive a la doble validación (híbrido y coordinador)
    @Test
    fun aidj17_planParcialDeLaNubeConservaLasAccionesOmitidas() {
        val hibrido = AdaptadorDjHibrido(
            local = local,
            remoto = AsistenteMusicalPort {
                ResultadoDj.Exito("Pauso y pongo la pista 99.", AccionDj.Pausar, listOf(AccionDj.ReproducirPista(99)))
            },
            remotoActivo = { true },
            permitirRespaldoLocal = { true }
        )
        val r = CoordinadorAiDj(hibrido, ControlSinEfectos).interpretar(consulta("pausa y pon la 99"))
        assertTrue(r is ResultadoDj.Exito)
        r as ResultadoDj.Exito
        assertEquals(AccionDj.Pausar, r.accion)
        assertEquals(listOf<AccionDj>(AccionDj.ReproducirPista(99)), r.accionesOmitidas)
    }

    // AIDJ-24: el panel indica cuándo responde el respaldo local
    @Test
    fun aidj24_indicadorMuestraRespaldoLocalCuandoLaNubeNoResponde() {
        val nube = ConfigDjRemoto(baseUrl = "https://tunel.trycloudflare.com", appToken = "tok", activo = true)
        assertEquals(ModoAsistenteDj.NUBE, IndicadorModoDj.resolver(nube, ultimaRespuestaFueLocal = false))
        assertEquals(ModoAsistenteDj.RESPALDO_LOCAL, IndicadorModoDj.resolver(nube, ultimaRespuestaFueLocal = true))
        assertEquals(
            ModoAsistenteDj.RESPALDO_LOCAL,
            IndicadorModoDj.resolver(nube.copy(baseUrl = "http://inseguro.example"), ultimaRespuestaFueLocal = false)
        )
        assertEquals(
            ModoAsistenteDj.SIN_ASISTENTE,
            IndicadorModoDj.resolver(ConfigDjRemoto(respaldoLocalPermitido = false), ultimaRespuestaFueLocal = false)
        )
        assertTrue(IndicadorModoDj.esRespuestaLocal("${AdaptadorDjHibrido.AVISO_RESPALDO_LOCAL} Música en pausa."))
        assertFalse(IndicadorModoDj.esRespuestaLocal("Música en pausa."))
    }

    // AIDJ-25: pedir la colección de favoritos no marca la canción actual
    @Test
    fun aidj25_favoritosSoloCambiaConReferenciaALaCancionActual() {
        for (frase in listOf("pon mis favoritas", "pon la lista de favoritos", "ponme una de mis favoritas", "quita mis favoritos")) {
            val r = local.interpretar(consulta(frase))
            assertFalse("«$frase» no debe tocar Favoritos: $r", r is ResultadoDj.Exito && r.accion is AccionDj.AlternarFavoritoActual)
        }
        assertEquals(AccionDj.AlternarFavoritoActual(activo = true), exito("agrega a mis favoritos").accion)
        assertEquals(AccionDj.AlternarFavoritoActual(activo = true), exito("pon esta canción en favoritos").accion)
        assertEquals(AccionDj.AlternarFavoritoActual(activo = false), exito("quita esta canción de mis favoritos").accion)
    }

    // AIDJ-25: cerrar o apagar no abre la función
    @Test
    fun aidj25_desactivarEspectroOLetraNoLosActiva() {
        assertEquals(AccionDj.AlternarEspectro(fftVivo = false), exito("desactiva el espectro").accion)
        val letra = local.interpretar(consulta("quita la letra"))
        assertFalse("No debe abrir la letra: $letra", letra is ResultadoDj.Exito && letra.accion == AccionDj.MostrarLetraSincronizada)
    }

    // AIDJ-25: una pista cuyo título contiene «letra» se reproduce en vez de abrir la letra
    @Test
    fun aidj25_tituloConPalabraDeFuncionSeReproduce() {
        val conTitulo = biblioteca + CancionResumen(indice = 4, titulo = "La Letra Perdida", artista = "Coro Norte", duracionMs = 200_000L)
        assertEquals(AccionDj.ReproducirPista(4), exitoCon("pon La Letra Perdida", conTitulo).accion)
    }

    // AIDJ-25: el término del catálogo sale sin relleno
    @Test
    fun aidj25_terminoDelCatalogoSinRelleno() {
        assertEquals(AccionDj.BuscarEnCatalogoEnLinea("lofi", true), exito("dame lofi del catálogo").accion)
        assertEquals(AccionDj.BuscarEnCatalogoEnLinea("lofi", true), exito("busca música lofi en línea").accion)
    }

    // AIDJ-26: la coma también separa partes de una orden compuesta
    @Test
    fun aidj26_comaSeparaOrdenesCompuestas() {
        val a = acciones(exito("pausa, sube los graves"))
        assertEquals(AccionDj.Pausar, a.first())
        assertTrue(a.last() is AccionDj.AjustarGraves)
        assertEquals(AccionDj.CambiarVelocidad(1.25f), exito("pon la velocidad a 1,25").accion)
    }

    // AIDJ-1: puntuación y muletillas no impiden pausar
    @Test
    fun aidj1_pausaConPuntuacionYMuletillas() {
        assertEquals(AccionDj.Pausar, exito("Pausa.").accion)
        assertEquals(AccionDj.Pausar, exito("oye, para la música").accion)
        assertEquals(AccionDj.Pausar, exito("por favor para la música").accion)
    }

    // AIDJ-1: «la de <artista>» busca por artista, no por el artículo
    @Test
    fun aidj1_articuloComoTituloBuscaSoloPorArtista() {
        val conArticulos = biblioteca + listOf(
            CancionResumen(indice = 4, titulo = "La Bamba", artista = "Ritchie Valens", duracionMs = 120_000L),
            CancionResumen(indice = 5, titulo = "Hotel California", artista = "Eagles", duracionMs = 390_000L)
        )
        val r = local.interpretar(consulta("pon la de Bad Bunny").copy(canciones = conArticulos))
        assertFalse("No debe tocar otra pista: $r", r is ResultadoDj.Exito && r.accion is AccionDj.ReproducirPista)
        assertEquals(AccionDj.ReproducirPista(5), exitoCon("pon la de Eagles", conArticulos).accion)
    }

    // AIDJ-1: «otra vez» reinicia la pista actual en vez de saltar a la siguiente
    @Test
    fun aidj1_otraVezReiniciaLaPista() {
        assertEquals(AccionDj.SaltarPosicion(posicionMs = 0L), exito("ponla otra vez").accion)
        assertEquals(AccionDj.Siguiente, exito("pon otra").accion)
    }
}
