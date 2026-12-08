package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.dj.AccionDj
import com.example.pfinalmusicplayer.dj.AdaptadorDjHibrido
import com.example.pfinalmusicplayer.dj.AdaptadorDjLocal
import com.example.pfinalmusicplayer.dj.AdaptadorDjRemoto
import com.example.pfinalmusicplayer.dj.AplicacionTurno
import com.example.pfinalmusicplayer.dj.AsistenteMusicalPort
import com.example.pfinalmusicplayer.dj.CancionResumen
import com.example.pfinalmusicplayer.dj.ConfigDjRemoto
import com.example.pfinalmusicplayer.dj.ConsultaDj
import com.example.pfinalmusicplayer.dj.CoordinadorAiDj
import com.example.pfinalmusicplayer.dj.ErrorDj
import com.example.pfinalmusicplayer.dj.ReproductorDjControl
import com.example.pfinalmusicplayer.dj.RespuestaHttpDj
import com.example.pfinalmusicplayer.dj.ResultadoDj
import com.example.pfinalmusicplayer.dj.TransporteDj
import com.example.pfinalmusicplayer.dj.TurnoDj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Pruebas de fiabilidad y tiempos límite de Velvet AI: límite total de 8 s, avisos claros sin respaldo
// automático, cancelación al cerrar el panel y ninguna espera infinita ante fallos inesperados
class AiDjReliabilityTest {

    // Doble del reproductor que registra cualquier cambio que el asistente intente aplicar
    private open class ControlRegistrado : ReproductorDjControl {
        var indiceReproducido: Int? = null
        var pausas = 0
        var cambios = 0

        override fun reproducirIndice(indice: Int) { indiceReproducido = indice; cambios += 1 }
        override fun pausar() { pausas += 1; cambios += 1 }
        override fun reanudar() { cambios += 1 }
        override fun siguiente() { cambios += 1 }
        override fun anterior() { cambios += 1 }
        override fun establecerAleatorio(activo: Boolean) { cambios += 1 }
        override fun establecerRepetir(activo: Boolean) { cambios += 1 }
        override fun establecerVelocidad(velocidad: Float) { cambios += 1 }
        override fun aplicarPerfilAcustico(perfil: StudioPreset) { cambios += 1 }
        override fun ajustarGraves(porciento: Int) { cambios += 1 }
        override fun buscarYReproducirEnLinea(termino: String, reproducirInmediato: Boolean) { cambios += 1 }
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

    private val configValida = ConfigDjRemoto(
        baseUrl = "https://velvet.example.test",
        appToken = "token-de-prueba",
        activo = true,
        respaldoLocalPermitido = false
    )

    // Palabras técnicas que el oyente nunca debe leer en un aviso
    private val jerga = listOf("HTTP", "JSON", "token", "proxy", "servidor", "túnel", "429", "503", "timeout", "socket", "Exception")

    private fun milisDesde(inicioNs: Long) = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicioNs)

    // AIDJ-6
    @Test
    fun aidj6_limiteTotalDeOchoSegundosCortaUnaRespuestaQueNuncaLlega() {
        assertEquals(8_000L, AdaptadorDjRemoto.LIMITE_TOTAL_MS)

        val servidorCallado = CountDownLatch(1)
        val remoto = AdaptadorDjRemoto(
            configProvider = { configValida },
            transporte = TransporteDj { _, _, _, _ ->
                servidorCallado.await()
                RespuestaHttpDj(200, """{"reply":"tarde"}""")
            },
            limiteTotalMs = 150L
        )

        val inicio = System.nanoTime()
        val resultado = remoto.interpretar(consulta("pon algo tranquilo"))
        val transcurrido = milisDesde(inicio)
        servidorCallado.countDown()

        assertTrue("Debe ser un fallo por tiempo: $resultado", resultado is ResultadoDj.Fallo)
        assertEquals(ErrorDj.TIEMPO_AGOTADO, (resultado as ResultadoDj.Fallo).error)
        assertTrue("Debe cortar en el límite total y no esperar al servidor: $transcurrido ms", transcurrido < 1_500L)
    }

    // AIDJ-6
    @Test
    fun aidj6_elTransporteRecibeElLimiteTotalYUnaRespuestaATiempoSeEjecutaValidada() {
        var limiteRecibido = -1L
        var urlRecibida = ""
        val remoto = AdaptadorDjRemoto(
            configProvider = { configValida },
            transporte = TransporteDj { url, _, _, limiteMs ->
                urlRecibida = url
                limiteRecibido = limiteMs
                RespuestaHttpDj(200, """{"reply":"Va Drifting Away","action":"reproducir_pista","track_index":1}""")
            }
        )
        val control = ControlRegistrado()

        val resultado = CoordinadorAiDj(remoto, control).procesar(consulta("pon drifting"))

        assertTrue(resultado is ResultadoDj.Exito)
        assertEquals(1, control.indiceReproducido)
        assertEquals(AdaptadorDjRemoto.LIMITE_TOTAL_MS, limiteRecibido)
        assertEquals("https://velvet.example.test/v1/dj", urlRecibida)
    }

    // AIDJ-7
    @Test
    fun aidj7_fallosRemotosSinRespaldoActivadoAvisanLaCausaYConservanLaReproduccion() {
        val servidorCallado = CountDownLatch(1)
        val casos = linkedMapOf(
            "muchas peticiones" to TransporteDj { _, _, _, _ -> RespuestaHttpDj(429, "") },
            "no está disponible" to TransporteDj { _, _, _, _ -> RespuestaHttpDj(503, "") },
            "tardó" to TransporteDj { _, _, _, _ -> servidorCallado.await(); RespuestaHttpDj(200, "") },
            "conexión" to TransporteDj { _, _, _, _ -> throw IOException("Unable to resolve host") },
            "no pude entender" to TransporteDj { _, _, _, _ -> RespuestaHttpDj(200, "no-es-json") }
        )

        for ((causa, transporte) in casos) {
            val control = ControlRegistrado()
            val hibrido = AdaptadorDjHibrido(
                local = AdaptadorDjLocal(),
                remoto = AdaptadorDjRemoto({ configValida }, transporte, limiteTotalMs = 150L),
                remotoActivo = { true },
                permitirRespaldoLocal = { false }
            )

            val resultado = CoordinadorAiDj(hibrido, control).procesar(consulta("pon drifting"))

            assertTrue("[$causa] debe ser un aviso, no una respuesta local: $resultado", resultado is ResultadoDj.Fallo)
            val aviso = (resultado as ResultadoDj.Fallo).mensajeUsuario
            assertTrue("[$causa] el aviso debe nombrar la causa: $aviso", aviso.contains(causa, ignoreCase = true))
            assertTrue("[$causa] el aviso debe ofrecer reintentar: $aviso", aviso.contains("Reintentar"))
            jerga.forEach { palabra ->
                assertFalse("[$causa] aviso con jerga '$palabra': $aviso", aviso.contains(palabra, ignoreCase = true))
            }
            assertEquals("[$causa] la reproducción no debe cambiar", 0, control.cambios)
        }
        servidorCallado.countDown()
    }

    // AIDJ-14
    @Test
    fun aidj14_cerrarElPanelConConsultaEnCursoNoAplicaNingunaAccion() {
        val control = ControlRegistrado()
        lateinit var turno: TurnoDj
        val puerto = AsistenteMusicalPort {
            // El oyente cierra el panel mientras la respuesta viaja
            turno.cancelar()
            ResultadoDj.Exito("Listo", AccionDj.ReproducirPista(1), listOf(AccionDj.Pausar))
        }
        turno = TurnoDj(CoordinadorAiDj(puerto, control), consulta("pon drifting y pausa"))

        val resultado = turno.interpretar()

        assertTrue(resultado is ResultadoDj.Exito)
        assertEquals(AplicacionTurno.CANCELADO, turno.aplicarSiVigente(resultado))
        assertNull(control.indiceReproducido)
        assertEquals(0, control.cambios)
    }

    // AIDJ-14
    @Test
    fun aidj14_unTurnoVigenteSoloCambiaLaReproduccionAlAplicarse() {
        val control = ControlRegistrado()
        val turno = TurnoDj(
            CoordinadorAiDj({ ResultadoDj.Exito("Listo", AccionDj.ReproducirPista(1)) }, control),
            consulta("pon drifting")
        )

        val resultado = turno.interpretar()
        assertEquals("Interpretar no debe tocar la reproducción", 0, control.cambios)

        assertEquals(AplicacionTurno.APLICADO, turno.aplicarSiVigente(resultado))
        assertEquals(1, control.indiceReproducido)
    }

    // AIDJ-15
    @Test
    fun aidj15_unFalloInesperadoDevuelveAvisoConReintentoEnLugarDeQuedarseEsperando() {
        val control = ControlRegistrado()
        val turno = TurnoDj(
            CoordinadorAiDj({ throw IllegalStateException("estado corrupto") }, control),
            consulta("pon drifting")
        )

        val resultado = turno.interpretar()

        assertTrue(resultado is ResultadoDj.Fallo)
        val aviso = (resultado as ResultadoDj.Fallo).mensajeUsuario
        assertTrue(aviso.contains("Reintentar"))
        assertFalse(aviso.contains("estado corrupto"))
        assertEquals(AplicacionTurno.NADA_QUE_APLICAR, turno.aplicarSiVigente(resultado))
        assertEquals(0, control.cambios)
    }

    // AIDJ-15
    @Test
    fun aidj15_unaAccionQueFallaAlAplicarseNoCierraLaAppYSeInforma() {
        val controlRoto = object : ControlRegistrado() {
            override fun reproducirIndice(indice: Int) = throw IllegalStateException("reproductor sin preparar")
        }
        val turno = TurnoDj(
            CoordinadorAiDj(
                { ResultadoDj.Exito("Listo", AccionDj.ReproducirPista(1), listOf(AccionDj.Pausar)) },
                controlRoto
            ),
            consulta("pon drifting y pausa")
        )

        val aplicacion = turno.aplicarSiVigente(turno.interpretar())

        assertEquals(AplicacionTurno.CON_FALLAS, aplicacion)
        assertEquals("Las demás acciones siguen aplicándose", 1, controlRoto.pausas)
    }
}
