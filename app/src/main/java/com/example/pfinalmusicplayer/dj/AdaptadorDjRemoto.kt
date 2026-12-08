package com.example.pfinalmusicplayer.dj

import android.content.Context
import androidx.core.content.edit
import com.example.pfinalmusicplayer.BuildConfig
import com.example.pfinalmusicplayer.StudioPreset
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

data class ConfigDjRemoto(
    val baseUrl: String = "",
    val appToken: String = "",
    val activo: Boolean = false,
    // Activo por omisión: si la nube falla responde el motor local del teléfono (AIDJ-24)
    val respaldoLocalPermitido: Boolean = true
)

// Almacena overrides manuales o aplica automáticamente la configuración nube aprovisionada en BuildConfig
class PrefsConfigDjRemoto(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences(NOMBRE_ARCHIVO, Context.MODE_PRIVATE)

    fun load(): ConfigDjRemoto {
        val guardada = if (prefs.contains(KEY_MANUAL_OVERRIDE) || prefs.contains(KEY_URL)) {
            ConfigDjRemoto(
                baseUrl = prefs.getString(KEY_URL, "").orEmpty(),
                appToken = prefs.getString(KEY_TOKEN, "").orEmpty(),
                activo = prefs.getBoolean(KEY_ACTIVE, true),
                respaldoLocalPermitido = prefs.getBoolean(KEY_ALLOW_LOCAL_FALLBACK, true)
            )
        } else {
            null
        }
        val manual = prefs.getBoolean(KEY_MANUAL_OVERRIDE, false)
        val ultimaAuto = prefs.getString(KEY_LAST_PROVISIONED_URL, "").orEmpty()
        val resuelta = resolverConfigEfectiva(
            guardada = guardada,
            edicionManual = manual,
            ultimaUrlAprovisionada = ultimaAuto,
            urlAprovisionada = BuildConfig.VELVET_DJ_DEFAULT_URL,
            tokenAprovisionado = BuildConfig.VELVET_DJ_DEFAULT_TOKEN
        )
        if (BuildConfig.VELVET_DJ_DEFAULT_URL.isNotBlank() &&
            ultimaAuto != BuildConfig.VELVET_DJ_DEFAULT_URL &&
            !manual
        ) {
            prefs.edit {
                putString(KEY_URL, resuelta.baseUrl)
                putString(KEY_TOKEN, resuelta.appToken)
                putBoolean(KEY_ACTIVE, resuelta.activo)
                putString(KEY_LAST_PROVISIONED_URL, BuildConfig.VELVET_DJ_DEFAULT_URL)
            }
        }
        return resuelta
    }

    fun save(config: ConfigDjRemoto, comoEdicionManual: Boolean = true) {
        prefs.edit {
            putString(KEY_URL, config.baseUrl.trim())
            putString(KEY_TOKEN, config.appToken.trim())
            putBoolean(KEY_ACTIVE, config.activo)
            putBoolean(KEY_ALLOW_LOCAL_FALLBACK, config.respaldoLocalPermitido)
            putBoolean(KEY_MANUAL_OVERRIDE, comoEdicionManual)
        }
    }

    fun restablecerAProvisionada() {
        val urlDef = BuildConfig.VELVET_DJ_DEFAULT_URL.trim()
        val tokDef = BuildConfig.VELVET_DJ_DEFAULT_TOKEN.trim()
        prefs.edit {
            putString(KEY_URL, urlDef)
            putString(KEY_TOKEN, tokDef)
            putBoolean(KEY_ACTIVE, urlDef.startsWith("https://", ignoreCase = true) && tokDef.isNotBlank())
            putBoolean(KEY_ALLOW_LOCAL_FALLBACK, true)
            putBoolean(KEY_MANUAL_OVERRIDE, false)
            putString(KEY_LAST_PROVISIONED_URL, urlDef)
        }
    }

    fun hayProvisionIntegrada(): Boolean =
        BuildConfig.VELVET_DJ_DEFAULT_URL.trim().startsWith("https://", ignoreCase = true) &&
            BuildConfig.VELVET_DJ_DEFAULT_TOKEN.isNotBlank()

    companion object {
        // Archivo de preferencias excluido de respaldos y transferencias (res/xml, AIDJ-22)
        const val NOMBRE_ARCHIVO = "velvet_dj_remote"
        private const val KEY_URL = "base_url"
        private const val KEY_TOKEN = "app_token"
        private const val KEY_ACTIVE = "activo"
        // v2: el respaldo local pasó a estar activo por omisión (AIDJ-24); se ignora el valor guardado
        // bajo la política anterior de solo nube
        private const val KEY_ALLOW_LOCAL_FALLBACK = "allow_local_fallback_v2"
        private const val KEY_MANUAL_OVERRIDE = "manual_override"
        private const val KEY_LAST_PROVISIONED_URL = "last_provisioned_url"

        // Resuelve configuración efectiva entre valores aprovisionados de compilación y overrides locales
        fun resolverConfigEfectiva(
            guardada: ConfigDjRemoto?,
            edicionManual: Boolean,
            ultimaUrlAprovisionada: String,
            urlAprovisionada: String,
            tokenAprovisionado: String
        ): ConfigDjRemoto {
            val provUrl = urlAprovisionada.trim()
            val provTok = tokenAprovisionado.trim()
            val tieneProvision = provUrl.startsWith("https://", ignoreCase = true) && provTok.isNotBlank()
            val urlProvisionCambio = tieneProvision && ultimaUrlAprovisionada.isNotBlank() && ultimaUrlAprovisionada != provUrl

            if (tieneProvision && (!edicionManual || urlProvisionCambio || guardada == null || guardada.baseUrl.isBlank())) {
                return ConfigDjRemoto(
                    baseUrl = provUrl,
                    appToken = provTok,
                    activo = true,
                    respaldoLocalPermitido = guardada?.respaldoLocalPermitido ?: true
                )
            }
            return guardada ?: ConfigDjRemoto()
        }
    }
}

// Analizador puro de JSON estructurado devuelto por /v1/dj (multi-acción, pistas curadas y sugerencias)
object ParserRespuestaRemotaDj {

    fun parsear(rawJson: String): ResultadoDj {
        val campos = LectorJsonPlano(rawJson).leerRaizObjeto()
            ?: return ResultadoDj.Fallo(ErrorDj.SALIDA_INVALIDA, AvisosDj.RESPUESTA_ININTELIGIBLE)

        val reply = (campos["reply"] as? String)?.trim().orEmpty()
        if (reply.isEmpty()) {
            return ResultadoDj.Fallo(ErrorDj.SALIDA_INVALIDA, AvisosDj.RESPUESTA_ININTELIGIBLE)
        }

        val pistasCatalogo = parsearPistasCatalogo(campos["catalog_tracks"])
        val listaAcciones = mutableListOf<AccionDj>()

        val rawActions = campos["actions"] as? List<*>
        if (rawActions != null) {
            for (item in rawActions.take(4)) {
                val obj = item as? Map<*, *> ?: continue
                val actionName = ((obj["action"] as? String) ?: "solo_responder").trim().lowercase(Locale.ROOT)
                if (actionName == "solo_responder") continue
                listaAcciones += mapearAccion(actionName, obj, pistasCatalogo)
            }
        }

        if (listaAcciones.isEmpty()) {
            val actionName = ((campos["action"] as? String) ?: "solo_responder").trim().lowercase(Locale.ROOT)
            listaAcciones += mapearAccion(actionName, campos, pistasCatalogo)
        }

        val accionPrincipal = listaAcciones.firstOrNull() ?: AccionDj.SoloResponder
        val adicionales = listaAcciones.drop(1).distinct()

        val sugerencias = (campos["suggestions"] as? List<*>)
            ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            ?.take(3)
            ?: emptyList()

        return ResultadoDj.Exito(
            textoRespuesta = reply,
            accion = accionPrincipal,
            accionesAdicionales = adicionales,
            sugerencias = sugerencias
        )
    }

    private fun parsearPistasCatalogo(raw: Any?): List<PistaCatalogoSugerida> {
        val lista = raw as? List<*> ?: return emptyList()
        return lista.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val titulo = (obj["title"] as? String)?.trim().orEmpty()
            val urlAudio = (obj["stream_url"] as? String)?.trim().orEmpty()
            if (titulo.isEmpty() || !urlAudio.startsWith("https://", ignoreCase = true)) {
                return@mapNotNull null
            }
            val art = (obj["artwork_url"] as? String)?.trim().orEmpty()
                .takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()
            PistaCatalogoSugerida(
                idRemoto = (obj["id"] as? String)?.trim().orEmpty(),
                titulo = titulo,
                artista = (obj["artist"] as? String)?.trim().orEmpty().ifEmpty { "Artista Creative Commons" },
                album = (obj["album"] as? String)?.trim().orEmpty(),
                genero = (obj["genre"] as? String)?.trim().orEmpty().ifEmpty { "Creative Commons" },
                duracionMs = enteroLargo(obj["duration_ms"], 180_000L).coerceAtLeast(1_000L),
                urlAudio = urlAudio,
                urlCaratula = art,
                licencia = (obj["license"] as? String)?.trim().orEmpty().ifEmpty { "CC" }
            )
        }
    }

    private fun mapearAccion(
        actionName: String,
        campos: Map<*, *>,
        pistasCatalogo: List<PistaCatalogoSugerida>
    ): AccionDj = when (actionName) {
        "reproducir_pista" -> AccionDj.ReproducirPista(entero(campos["track_index"], -1))
        "pausar" -> AccionDj.Pausar
        "reanudar" -> AccionDj.Reanudar
        "siguiente" -> AccionDj.Siguiente
        "anterior" -> AccionDj.Anterior
        "aleatorio" -> AccionDj.AlternarAleatorio(booleano(campos["active"], true))
        "repetir" -> AccionDj.AlternarRepetir(booleano(campos["active"], true))
        "velocidad" -> AccionDj.CambiarVelocidad(decimal(campos["speed"], 1.0f))
        "perfil_acustico" -> {
            val rawPreset = (campos["preset"] as? String)?.trim().orEmpty().uppercase(Locale.ROOT)
            val preset = StudioPreset.entries.firstOrNull { it.name == rawPreset && it != StudioPreset.CUSTOM }
            if (preset != null) AccionDj.AplicarPerfilAcustico(preset) else AccionDj.AccionDesconocida("preset:$rawPreset")
        }
        "graves" -> AccionDj.AjustarGraves(entero(campos["bass_percent"], -1))
        "ecualizador_bandas" -> {
            val rawBands = (campos["bands_db"] as? List<*>)
                ?.mapNotNull { (it as? Number)?.toInt() }
                .orEmpty()
            AccionDj.AjustarBandasEq(rawBands)
        }
        "saltar_posicion" -> {
            val posSec = (campos["position_sec"] as? Number)?.toLong()
            val deltaSec = (campos["delta_sec"] as? Number)?.toLong()
            AccionDj.SaltarPosicion(
                posicionMs = posSec?.times(1000L),
                deltaMs = deltaSec?.times(1000L)
            )
        }
        "mostrar_letra" -> AccionDj.MostrarLetraSincronizada
        "caratula_hd" -> AccionDj.GestionarCaratulaHd(booleano(campos["active"], false))
        "modo_espectro" -> AccionDj.AlternarEspectro(booleano(campos["active"], true))
        "favorito" -> AccionDj.AlternarFavoritoActual(booleano(campos["active"], true))
        "buscar_catalogo" -> {
            val termino = (campos["query"] as? String)?.trim().orEmpty()
            if (termino.isNotEmpty() && termino.length <= 120) {
                AccionDj.BuscarEnCatalogoEnLinea(
                    termino = termino,
                    reproducirInmediato = booleano(campos["active"], true),
                    pistasPrebuscadas = pistasCatalogo
                )
            } else {
                AccionDj.SoloResponder
            }
        }
        "solo_responder" -> AccionDj.SoloResponder
        else -> AccionDj.AccionDesconocida(actionName)
    }

    private fun entero(raw: Any?, fallback: Int): Int = when (raw) {
        is Number -> raw.toInt()
        is String -> raw.toIntOrNull() ?: fallback
        else -> fallback
    }

    private fun enteroLargo(raw: Any?, fallback: Long): Long = when (raw) {
        is Number -> raw.toLong()
        is String -> raw.toLongOrNull() ?: fallback
        else -> fallback
    }

    private fun decimal(raw: Any?, fallback: Float): Float = when (raw) {
        is Number -> raw.toFloat()
        is String -> raw.toFloatOrNull() ?: fallback
        else -> fallback
    }

    private fun booleano(raw: Any?, fallback: Boolean): Boolean = when (raw) {
        is Boolean -> raw
        is String -> raw.lowercase(Locale.ROOT).toBooleanStrictOrNull() ?: fallback
        else -> fallback
    }

    private class LectorJsonPlano(private val text: String) {
        private var idx = 0

        fun leerRaizObjeto(): Map<String, Any?>? {
            saltarEspacios()
            return leerObjeto()
        }

        private fun saltarEspacios() {
            while (idx < text.length && text[idx].isWhitespace()) idx += 1
        }

        private fun leerValor(): Any? {
            saltarEspacios()
            if (idx >= text.length) return null
            return when (text[idx]) {
                '{' -> leerObjeto()
                '[' -> leerArreglo()
                '"' -> leerCadena()
                't' -> if (text.startsWith("true", idx)) { idx += 4; true } else null
                'f' -> if (text.startsWith("false", idx)) { idx += 5; false } else null
                'n' -> if (text.startsWith("null", idx)) { idx += 4; null } else null
                else -> leerNumero()
            }
        }

        private fun leerObjeto(): Map<String, Any?>? {
            if (idx >= text.length || text[idx] != '{') return null
            idx += 1
            val mapa = linkedMapOf<String, Any?>()
            while (idx < text.length) {
                saltarEspacios()
                if (idx >= text.length) return null
                if (text[idx] == '}') {
                    idx += 1
                    return mapa
                }
                val clave = leerCadena() ?: return null
                saltarEspacios()
                if (idx >= text.length || text[idx] != ':') return null
                idx += 1
                val valor = leerValor()
                mapa[clave] = valor
                saltarEspacios()
                when {
                    idx < text.length && text[idx] == ',' -> idx += 1
                    idx < text.length && text[idx] == '}' -> Unit
                    else -> return null
                }
            }
            return null
        }

        private fun leerArreglo(): List<Any?>? {
            if (idx >= text.length || text[idx] != '[') return null
            idx += 1
            val lista = mutableListOf<Any?>()
            while (idx < text.length) {
                saltarEspacios()
                if (idx >= text.length) return null
                if (text[idx] == ']') {
                    idx += 1
                    return lista
                }
                lista += leerValor()
                saltarEspacios()
                when {
                    idx < text.length && text[idx] == ',' -> idx += 1
                    idx < text.length && text[idx] == ']' -> Unit
                    else -> return null
                }
            }
            return null
        }

        private fun leerCadena(): String? {
            if (idx >= text.length || text[idx] != '"') return null
            idx += 1
            val sb = StringBuilder()
            while (idx < text.length) {
                val ch = text[idx]
                if (ch == '"') {
                    idx += 1
                    return sb.toString()
                }
                if (ch == '\\' && idx + 1 < text.length) {
                    idx += 1
                    when (val esc = text[idx]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> if (idx + 4 < text.length) {
                            val hex = text.substring(idx + 1, idx + 5).toIntOrNull(16)
                            if (hex != null) {
                                sb.append(hex.toChar())
                                idx += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
                idx += 1
            }
            return null
        }

        private fun leerNumero(): Number? {
            val inicio = idx
            while (idx < text.length && text[idx] in "-+0123456789.eE") idx += 1
            if (idx == inicio) return null
            val token = text.substring(inicio, idx)
            return token.toLongOrNull() ?: token.toDoubleOrNull()
        }
    }
}

// Adaptador HTTP remoto hacia el microservicio temporal aislado (/v1/dj y /health)
// Respuesta HTTP mínima del servicio remoto del asistente
data class RespuestaHttpDj(val codigo: Int, val cuerpo: String)

// Transporte HTTP del asistente remoto; el adaptador impone el límite total por encima de él
fun interface TransporteDj {
    fun enviar(url: String, token: String, cuerpoJson: String, limiteMs: Long): RespuestaHttpDj
}

// Transporte real por HTTPS: un vigilante corta la conexión si el servidor no termina a tiempo
object TransporteHttpsDj : TransporteDj {

    private const val MARGEN_VIGILANTE_MS = 300L
    private val vigilante = Executors.newSingleThreadScheduledExecutor { tarea ->
        Thread(tarea, "velvet-dj-vigilante").apply { isDaemon = true }
    }

    override fun enviar(url: String, token: String, cuerpoJson: String, limiteMs: Long): RespuestaHttpDj {
        val limite = limiteMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = limite
            readTimeout = limite
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-App-Token", token)
        }
        val corte = vigilante.schedule({ conn.disconnect() }, limiteMs + MARGEN_VIGILANTE_MS, TimeUnit.MILLISECONDS)
        try {
            conn.outputStream.use { it.write(cuerpoJson.toByteArray(Charsets.UTF_8)) }
            val codigo = conn.responseCode
            val cuerpo = if (codigo in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else ""
            return RespuestaHttpDj(codigo, cuerpo)
        } finally {
            corte.cancel(false)
            conn.disconnect()
        }
    }
}

class AdaptadorDjRemoto(
    private val configProvider: () -> ConfigDjRemoto,
    private val transporte: TransporteDj = TransporteHttpsDj,
    private val limiteTotalMs: Long = LIMITE_TOTAL_MS
) : AsistenteMusicalPort {

    // Consulta al servicio remoto con un límite total desde el envío (AIDJ-6) y avisos claros ante fallos (AIDJ-7)
    override fun interpretar(consulta: ConsultaDj): ResultadoDj {
        val cfg = configProvider()
        val base = cfg.baseUrl.trim().trimEnd('/')
        if (!base.startsWith("https://", ignoreCase = true) || cfg.appToken.isBlank()) {
            return ResultadoDj.Fallo(
                ErrorDj.NO_DISPONIBLE,
                "Falta URL HTTPS o token válido para conectar con Velvet AI en la nube."
            )
        }

        val inicio = System.nanoTime()
        val payload = serializarConsulta(consulta)
        val tarea = HILOS_HTTP.submit(Callable {
            transporte.enviar("$base/v1/dj", cfg.appToken.trim(), payload, limiteTotalMs)
        })
        val respuesta = try {
            tarea.get(limiteTotalMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            tarea.cancel(true)
            return ResultadoDj.Fallo(ErrorDj.TIEMPO_AGOTADO, AvisosDj.TIEMPO_AGOTADO)
        } catch (_: InterruptedException) {
            // El oyente cerró el panel: se abandona la consulta (AIDJ-14)
            tarea.cancel(true)
            Thread.currentThread().interrupt()
            return ResultadoDj.Fallo(ErrorDj.CANCELADA, AvisosDj.CANCELADA)
        } catch (e: ExecutionException) {
            val vencido = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio) >= limiteTotalMs
            return when {
                vencido || e.cause is SocketTimeoutException ->
                    ResultadoDj.Fallo(ErrorDj.TIEMPO_AGOTADO, AvisosDj.TIEMPO_AGOTADO)
                e.cause is IOException -> ResultadoDj.Fallo(ErrorDj.SIN_RED, AvisosDj.SIN_CONEXION)
                else -> ResultadoDj.Fallo(ErrorDj.NO_DISPONIBLE, AvisosDj.NO_DISPONIBLE)
            }
        }

        return when {
            respuesta.codigo == 429 -> ResultadoDj.Fallo(ErrorDj.LIMITE_EXCEDIDO, AvisosDj.MUCHAS_PETICIONES)
            respuesta.codigo == 401 -> ResultadoDj.Fallo(ErrorDj.NO_DISPONIBLE, AvisosDj.ACCESO_RECHAZADO)
            respuesta.codigo !in 200..299 -> ResultadoDj.Fallo(ErrorDj.NO_DISPONIBLE, AvisosDj.NO_DISPONIBLE)
            else -> ParserRespuestaRemotaDj.parsear(respuesta.cuerpo)
        }
    }

    fun verificarSalud(baseUrl: String): Boolean {
        val base = baseUrl.trim().trimEnd('/')
        if (!base.startsWith("https://", ignoreCase = true)) return false
        val conn = (URL("$base/health").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = HEALTH_TIMEOUT_MS
            readTimeout = HEALTH_TIMEOUT_MS
        }
        return try {
            if (conn.responseCode != 200) return false
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            body.contains("\"status\"") && body.contains("\"ok\"")
        } catch (_: Exception) {
            false
        } finally {
            conn.disconnect()
        }
    }

    // Los textos se recortan a los límites del servidor; uno solo más largo haría rechazar toda la consulta (AIDJ-19)
    private fun serializarConsulta(c: ConsultaDj): String {
        val tracksJson = c.canciones.take(80).joinToString(",") { track ->
            """{"index":${track.indice},"title":"${escapar(track.titulo.take(MAX_TITULO))}","artist":"${escapar(track.artista.take(MAX_ARTISTA))}","genre":"${escapar(track.genero.take(MAX_GENERO))}","duration_ms":${track.duracionMs.coerceAtLeast(0L)},"is_remote":${track.esRemota}}"""
        }
        val bandsJson = if (c.gananciasBandasDb.size == 5) {
            c.gananciasBandasDb.joinToString(",", "[", "]")
        } else {
            "[0,0,0,0,0]"
        }
        val historyJson = c.historial.takeLast(8).joinToString(",", "[", "]") { turno ->
            val role = if (turno.rolUsuario) "user" else "assistant"
            """{"role":"$role","content":"${escapar(turno.texto.take(400))}"}"""
        }
        return """{"message":"${escapar(c.mensaje.take(MAX_MENSAJE))}","current_index":${c.indiceActual},"playing":${c.reproduciendo},"shuffle":${c.aleatorioActivo},"repeat":${c.repetirActivo},"speed":${c.velocidad},"preset":"${c.perfilAcustico.name}","bass_percent":${c.gravesPorciento},"position_ms":${c.posicionActualMs.coerceAtLeast(0L)},"duration_ms":${c.duracionActualMs.coerceAtLeast(0L)},"band_gains_db":$bandsJson,"has_custom_cover":${c.tieneCaratulaPersonalizada},"tracks":[$tracksJson],"history":$historyJson}"""
    }

    private fun escapar(s: String): String = buildString(s.length + 8) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                // Todo otro carácter de control se escapa para que el JSON siempre sea válido (AIDJ-19)
                else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
    }

    companion object {
        // Límite total de una consulta, de punta a punta (AIDJ-6)
        const val LIMITE_TOTAL_MS = 8_000L

        // Límites del contrato del servidor (DjRequest y TrackSummary)
        private const val MAX_MENSAJE = 500
        private const val MAX_TITULO = 160
        private const val MAX_ARTISTA = 160
        private const val MAX_GENERO = 80
        private const val HEALTH_TIMEOUT_MS = 4500

        private val HILOS_HTTP = Executors.newCachedThreadPool { tarea ->
            Thread(tarea, "velvet-dj-http").apply { isDaemon = true }
        }
    }
}
