package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.dj.AccionDj
import com.example.pfinalmusicplayer.dj.AdaptadorDjRemoto
import com.example.pfinalmusicplayer.dj.AplicacionTurno
import com.example.pfinalmusicplayer.dj.CancionResumen
import com.example.pfinalmusicplayer.dj.ConfigDjRemoto
import com.example.pfinalmusicplayer.dj.ConsultaDj
import com.example.pfinalmusicplayer.dj.CoordinadorAiDj
import com.example.pfinalmusicplayer.dj.ParserRespuestaRemotaDj
import com.example.pfinalmusicplayer.dj.ReproductorDjControl
import com.example.pfinalmusicplayer.dj.RespuestaHttpDj
import com.example.pfinalmusicplayer.dj.ResultadoDj
import com.example.pfinalmusicplayer.dj.TransporteDj
import com.example.pfinalmusicplayer.dj.TurnoConversacionDj
import com.example.pfinalmusicplayer.dj.TurnoDj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Pruebas de ciclo cerrado de Velvet AI: planes parciales, informe de lo hecho,
// resultado real en el historial y mensajes bien formados hacia y desde el servicio remoto
class AiDjClosedLoopTest {

    // Doble del reproductor que registra cada cambio aplicado por el asistente
    private open class ControlRegistrado : ReproductorDjControl {
        var indiceReproducido: Int? = null
        var pausas = 0
        var graves: Int? = null
        var velocidades = 0

        override fun reproducirIndice(indice: Int) { indiceReproducido = indice }
        override fun pausar() { pausas += 1 }
        override fun reanudar() = Unit
        override fun siguiente() = Unit
        override fun anterior() = Unit
        override fun establecerAleatorio(activo: Boolean) = Unit
        override fun establecerRepetir(activo: Boolean) = Unit
        override fun establecerVelocidad(velocidad: Float) { velocidades += 1 }
        override fun aplicarPerfilAcustico(perfil: StudioPreset) = Unit
        override fun ajustarGraves(porciento: Int) { graves = porciento }
    }

    private val catalogo = listOf(
        CancionResumen(0, "At Ease", "Velvet Studio", 180_000L),
        CancionResumen(1, "Drifting Away", "LoFi Horizon", 210_000L)
    )

    private fun consulta(msg: String, canciones: List<CancionResumen> = catalogo) = ConsultaDj(
        mensaje = msg,
        indiceActual = 0,
        canciones = canciones,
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
        activo = true
    )

    // AIDJ-3
    @Test
    fun aidj3_validaCadaAccionYAplicaSoloLasValidas() {
        val crudo = ResultadoDj.Exito(
            "Mezcla lista",
            AccionDj.ReproducirPista(99),
            listOf(
                AccionDj.Pausar,
                AccionDj.AccionDesconocida("borrar_todo"),
                AccionDj.AjustarGraves(150),
                AccionDj.AjustarGraves(60)
            )
        )
        val control = ControlRegistrado()

        val resultado = CoordinadorAiDj({ crudo }, control).procesar(consulta("pausa y sube graves"))

        assertTrue("Con acciones válidas no se rechaza todo: $resultado", resultado is ResultadoDj.Exito)
        assertEquals(
            listOf(AccionDj.ReproducirPista(99), AccionDj.AccionDesconocida("borrar_todo"), AccionDj.AjustarGraves(150)),
            (resultado as ResultadoDj.Exito).accionesOmitidas
        )
        assertNull(control.indiceReproducido)
        assertEquals(1, control.pausas)
        assertEquals(60, control.graves)
    }

    // AIDJ-17
    @Test
    fun aidj17_planParcialDiceAlOyenteQueHizoYQueNoConOpcionDeReintentar() {
        val control = ControlRegistrado()
        val turno = TurnoDj(
            CoordinadorAiDj(
                {
                    ResultadoDj.Exito(
                        "Va Drifting Away",
                        AccionDj.ReproducirPista(1),
                        listOf(AccionDj.CambiarVelocidad(3.0f), AccionDj.Pausar)
                    )
                },
                control
            ),
            consulta("pon drifting al triple y pausa")
        )

        val aplicacion = turno.aplicarSiVigente(turno.interpretar())
        val aviso = requireNotNull(turno.avisoParaOyente()) { "Un plan incompleto debe explicarse" }

        assertEquals(AplicacionTurno.CON_FALLAS, aplicacion)
        assertTrue(aviso, aviso.contains("«Drifting Away»"))
        assertTrue(aviso, aviso.contains("pausar"))
        assertTrue(aviso, aviso.contains("velocidad"))
        assertTrue(aviso, aviso.contains("Reintentar"))
        assertEquals(1, control.indiceReproducido)
        assertEquals(1, control.pausas)
        assertEquals(0, control.velocidades)
    }

    // AIDJ-17
    @Test
    fun aidj17_unTurnoCompletoNoAgregaAvisos() {
        val turno = TurnoDj(
            CoordinadorAiDj({ ResultadoDj.Exito("Va", AccionDj.ReproducirPista(1)) }, ControlRegistrado()),
            consulta("pon drifting")
        )

        assertEquals(AplicacionTurno.APLICADO, turno.aplicarSiVigente(turno.interpretar()))
        assertNull(turno.avisoParaOyente())
    }

    // AIDJ-18
    @Test
    fun aidj18_elHistorialEnviadoIncluyeElResultadoRealDelTurnoAnterior() {
        val cuerpos = mutableListOf<String>()
        val respuestas = ArrayDeque(
            listOf(
                """{"reply":"Pongo Drifting Away y acelero","actions":[{"action":"reproducir_pista","track_index":1},{"action":"velocidad","speed":3.0},{"action":"pausar"}]}""",
                """{"reply":"Listo"}"""
            )
        )
        val remoto = AdaptadorDjRemoto(
            configProvider = { configValida },
            transporte = TransporteDj { _, _, cuerpo, _ ->
                cuerpos += cuerpo
                RespuestaHttpDj(200, respuestas.removeFirst())
            }
        )
        val control = object : ControlRegistrado() {
            override fun pausar() = throw IllegalStateException("reproductor sin preparar")
        }
        val coordinador = CoordinadorAiDj(remoto, control)

        val primero = TurnoDj(coordinador, consulta("pon drifting rápido y pausa"))
        primero.aplicarSiVigente(primero.interpretar())
        val notaAsistente = requireNotNull(primero.turnoParaHistorial())

        val historialPrevio = listOf(TurnoConversacionDj(true, "pon drifting rápido y pausa"), notaAsistente)
        TurnoDj(coordinador, consulta("¿qué hiciste?").copy(historial = historialPrevio)).interpretar()

        val historial = (JsonEstricto(cuerpos[1]).leer() as Map<*, *>)["history"] as List<*>
        val turnoAsistente = historial[1] as Map<*, *>
        val contenido = turnoAsistente["content"] as String
        assertEquals("assistant", turnoAsistente["role"])
        assertTrue(contenido, contenido.contains("hecho: reproducir «Drifting Away»"))
        assertTrue(contenido, contenido.contains("omitido: cambiar la velocidad a 3x"))
        assertTrue(contenido, contenido.contains("falló: pausar"))
    }

    // AIDJ-18
    @Test
    fun aidj18_unTurnoSinRespuestaQuedaRegistradoComoNoCompletado() {
        val turno = TurnoDj(
            CoordinadorAiDj({ throw IllegalStateException("caída") }, ControlRegistrado()),
            consulta("pon drifting")
        )
        turno.aplicarSiVigente(turno.interpretar())

        val nota = requireNotNull(turno.turnoParaHistorial())

        assertEquals(false, nota.rolUsuario)
        assertTrue(nota.texto, nota.texto.contains("no se completó"))
    }

    // AIDJ-19
    @Test
    fun aidj19_laConsultaEnviadaEsJsonBienFormadoConCaracteresDificiles() {
        val dificil = "Ella dijo \"hola\" \\ C:\\musica\n\ttab \u0001\u001F fin 🎵 ñandú"
        var cuerpo = ""
        val remoto = AdaptadorDjRemoto(
            configProvider = { configValida },
            transporte = TransporteDj { _, _, enviado, _ ->
                cuerpo = enviado
                RespuestaHttpDj(200, """{"reply":"ok"}""")
            }
        )
        val canciones = listOf(CancionResumen(0, dificil, "Artista \"X\"\u0007", 1000L, genero = "lo-fi\r\n"))
        val historial = listOf(TurnoConversacionDj(true, dificil), TurnoConversacionDj(false, "Respuesta\u0000rara"))

        remoto.interpretar(consulta(dificil, canciones).copy(historial = historial))

        val raiz = JsonEstricto(cuerpo).leer() as Map<*, *>
        assertEquals(dificil, raiz["message"])
        val pista = (raiz["tracks"] as List<*>)[0] as Map<*, *>
        assertEquals(dificil, pista["title"])
        assertEquals("Artista \"X\"\u0007", pista["artist"])
        assertEquals("lo-fi\r\n", pista["genre"])
        val turnos = raiz["history"] as List<*>
        assertEquals(dificil, (turnos[0] as Map<*, *>)["content"])
        assertEquals("Respuesta\u0000rara", (turnos[1] as Map<*, *>)["content"])
    }

    // AIDJ-19
    @Test
    fun aidj19_laRespuestaConservaComillasBarrasSaltosYEmoji() {
        val cuerpo = """{"reply":"Va \"Drifting\" \\ listo\n\u00f1and\u00fa \ud83c\udfb5 y 🎧","suggestions":["Sube \"graves\""]}"""

        val resultado = ParserRespuestaRemotaDj.parsear(cuerpo)

        assertTrue("$resultado", resultado is ResultadoDj.Exito)
        val exito = resultado as ResultadoDj.Exito
        assertEquals("Va \"Drifting\" \\ listo\nñandú 🎵 y 🎧", exito.textoRespuesta)
        assertEquals(listOf("Sube \"graves\""), exito.sugerencias)
    }

    // Lector JSON estricto solo para pruebas: falla ante caracteres de control sin escapar o sintaxis inválida
    // AIDJ-19: los campos largos se recortan a los límites del servidor, que si no rechaza la consulta completa
    @Test
    fun aidj19_camposLargosSeRecortanAlLimiteDelServidor() {
        var cuerpo = ""
        val remoto = AdaptadorDjRemoto(
            configProvider = { configValida },
            transporte = TransporteDj { _, _, enviado, _ ->
                cuerpo = enviado
                RespuestaHttpDj(200, """{"reply":"Listo"}""")
            }
        )
        val pistaLarga = CancionResumen(0, "t".repeat(200), "a".repeat(200), 1_000L, genero = "g".repeat(100))
        remoto.interpretar(consulta("m".repeat(600), canciones = listOf(pistaLarga)))

        val json = JsonEstricto(cuerpo).leer() as Map<*, *>
        val pista = (json["tracks"] as List<*>)[0] as Map<*, *>
        assertEquals(500, (json["message"] as String).length)
        assertEquals(160, (pista["title"] as String).length)
        assertEquals(160, (pista["artist"] as String).length)
        assertEquals(80, (pista["genre"] as String).length)
    }

    private class JsonEstricto(private val t: String) {
        private var i = 0

        fun leer(): Any? {
            val v = valor()
            espacios()
            require(i == t.length) { "Contenido sobrante en la posición $i" }
            return v
        }

        private fun espacios() {
            while (i < t.length && t[i] in " \t\n\r") i++
        }

        private fun valor(): Any? {
            espacios()
            require(i < t.length) { "Fin inesperado" }
            val c = t[i]
            return when {
                c == '{' -> objeto()
                c == '[' -> arreglo()
                c == '"' -> cadena()
                t.startsWith("true", i) -> { i += 4; true }
                t.startsWith("false", i) -> { i += 5; false }
                t.startsWith("null", i) -> { i += 4; null }
                c == '-' || c.isDigit() -> numero()
                else -> throw IllegalArgumentException("Carácter inesperado '$c' en $i")
            }
        }

        private fun objeto(): Map<String, Any?> {
            i++
            val mapa = linkedMapOf<String, Any?>()
            espacios()
            if (t[i] == '}') { i++; return mapa }
            while (true) {
                espacios()
                require(t[i] == '"') { "Clave esperada en $i" }
                val clave = cadena()
                espacios()
                require(t[i] == ':') { "':' esperado en $i" }
                i++
                mapa[clave] = valor()
                espacios()
                when (t[i]) {
                    ',' -> i++
                    '}' -> { i++; return mapa }
                    else -> throw IllegalArgumentException("',' o '}' esperado en $i")
                }
            }
        }

        private fun arreglo(): List<Any?> {
            i++
            val lista = mutableListOf<Any?>()
            espacios()
            if (t[i] == ']') { i++; return lista }
            while (true) {
                lista += valor()
                espacios()
                when (t[i]) {
                    ',' -> i++
                    ']' -> { i++; return lista }
                    else -> throw IllegalArgumentException("',' o ']' esperado en $i")
                }
            }
        }

        private fun cadena(): String {
            i++
            val sb = StringBuilder()
            while (true) {
                require(i < t.length) { "Cadena sin cerrar" }
                val c = t[i++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        when (val e = t[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                sb.append(t.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> throw IllegalArgumentException("Escape inválido \\$e")
                        }
                    }
                    c < ' ' -> throw IllegalArgumentException("Carácter de control sin escapar (${c.code}) en ${i - 1}")
                    else -> sb.append(c)
                }
            }
        }

        private fun numero(): Number {
            val inicio = i
            if (t[i] == '-') i++
            while (i < t.length && (t[i].isDigit() || t[i] in ".eE+-")) i++
            return t.substring(inicio, i).toDouble()
        }
    }
}
