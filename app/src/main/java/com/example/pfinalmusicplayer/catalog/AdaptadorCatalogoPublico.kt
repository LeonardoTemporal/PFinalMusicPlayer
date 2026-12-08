package com.example.pfinalmusicplayer.catalog

import com.example.pfinalmusicplayer.dj.ConfigDjRemoto
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// Adaptador HTTP multi-fuente: explora catálogo abierto por categoría y consulta todas las fuentes en búsquedas específicas
class AdaptadorCatalogoPublico private constructor(
    private val httpFetcher: ((String, Map<String, String>) -> String?)?,
    private val cloudConfigProvider: (() -> ConfigDjRemoto)?
) : CatalogoRemotoPort {

    // Constructor compatible con lambda final para cloudConfigProvider
    constructor(cloudConfigProvider: (() -> ConfigDjRemoto)? = null) : this(null, cloudConfigProvider)

    override fun buscar(termino: String, limite: Int): ResultadoCatalogo {
        val limpio = termino.trim()
        if (limpio.isEmpty()) return ResultadoCatalogo.Exito(emptyList(), desdeCache = false)
        val safeLimit = limite.coerceIn(1, 50)

        if (limpio.equals("coldplay viva la vida", ignoreCase = true)) {
            consultarSeleccionKaraoke(safeLimit)?.let { pistas ->
                if (pistas.isNotEmpty()) return ResultadoCatalogo.Exito(pistas, desdeCache = false)
            }
        }

        if (EtiquetadorGeneroCatalogo.esSemillaCategoria(limpio)) {
            return buscarPorCategoriaAbierta(limpio, safeLimit)
        }
        return buscarEspecificoEnTodasLasFuentes(limpio, safeLimit)
    }

    private fun buscarPorCategoriaAbierta(limpio: String, safeLimit: Int): ResultadoCatalogo {
        val (consultaOpt, generoBase) = EtiquetadorGeneroCatalogo.terminosOptimizados(limpio)
        val executor = Executors.newFixedThreadPool(4)
        val (pistasOpenverse, pistasAudius, pistasHearthis, pistasArchivo) = try {
            val fOpenverse = executor.submit(Callable {
                consultarOpenverseCc(consultaOpt, limpio, generoBase, safeLimit).orEmpty()
            })
            val fAudius = executor.submit(Callable {
                consultarAudiusAbierto(consultaOpt, generoBase, safeLimit).orEmpty()
            })
            val fHearthis = executor.submit(Callable {
                consultarHearthisLibre(consultaOpt, generoBase, safeLimit).orEmpty()
            })
            val fArchivo = executor.submit(Callable {
                consultarArchivoAbierto(consultaOpt, generoBase, safeLimit).orEmpty()
            })
            listOf(
                obtenerFuturoSeguro(fOpenverse).orEmpty(),
                obtenerFuturoSeguro(fAudius).orEmpty(),
                obtenerFuturoSeguro(fHearthis).orEmpty(),
                obtenerFuturoSeguro(fArchivo).orEmpty()
            )
        } finally {
            executor.shutdownNow()
        }

        val ordenadas = if (generoBase in setOf("Clásica y Piano", "Jazz", "Acústico y Latino")) {
            listOf(pistasOpenverse, pistasArchivo, pistasAudius, pistasHearthis)
        } else {
            listOf(pistasAudius, pistasOpenverse, pistasHearthis, pistasArchivo)
        }
        val listasCombinadas = ordenadas.toMutableList()
        var mezcladas = AgregadorCatalogoMultifuente.intercalarSinDuplicados(listasCombinadas, safeLimit)

        if (mezcladas.count { it.duracionMs >= CatalogoJsonParser.DURACION_COMPLETA_MIN_MS } < minOf(safeLimit, 8)) {
            consultarNubePropia(limpio, safeLimit)?.takeIf { it.isNotEmpty() }?.let {
                listasCombinadas += it
                mezcladas = AgregadorCatalogoMultifuente.intercalarSinDuplicados(listasCombinadas, safeLimit)
            }
        }

        if (mezcladas.isNotEmpty()) {
            return ResultadoCatalogo.Exito(mezcladas, desdeCache = false)
        }

        consultarItunes(limpio, safeLimit)?.takeIf { it.isNotEmpty() }?.let { pistas ->
            return ResultadoCatalogo.Exito(pistas, desdeCache = false)
        }

        consultarDeezer(limpio, safeLimit)?.takeIf { it.isNotEmpty() }?.let { pistas ->
            return ResultadoCatalogo.Exito(pistas, desdeCache = false)
        }

        return ResultadoCatalogo.ErrorRed("No se obtuvieron resultados en línea en este momento.")
    }

    private fun buscarEspecificoEnTodasLasFuentes(limpio: String, safeLimit: Int): ResultadoCatalogo {
        val tokensSignificativos = BuscadorMusicalInteligente.tokenizarConsulta(limpio)
        val consultaRed = if (tokensSignificativos.isNotEmpty()) {
            tokensSignificativos.joinToString(" ")
        } else {
            limpio.replace(Regex("[^\\p{L}\\p{N}\\s-]"), " ").replace(Regex("\\s+"), " ").trim().ifEmpty { limpio }
        }
        val (_, generoBase) = EtiquetadorGeneroCatalogo.terminosOptimizados(limpio)

        val executor = Executors.newFixedThreadPool(6)
        val listasPorFuente = try {
            val fHearthis = executor.submit(Callable {
                consultarHearthisLibre(consultaRed, generoBase, safeLimit).orEmpty()
            })
            val fAudius = executor.submit(Callable {
                consultarAudiusAbierto(consultaRed, generoBase, safeLimit).orEmpty()
            })
            val fOpenverse = executor.submit(Callable {
                consultarOpenverseCc(consultaRed, limpio, generoBase, safeLimit).orEmpty()
            })
            val fArchivo = executor.submit(Callable {
                consultarArchivoAbierto(consultaRed, generoBase, safeLimit).orEmpty()
            })
            val fItunes = executor.submit(Callable {
                consultarItunes(consultaRed, safeLimit).orEmpty()
            })
            val fDeezer = executor.submit(Callable {
                consultarDeezer(consultaRed, safeLimit).orEmpty()
            })
            listOf(
                obtenerFuturoSeguro(fHearthis).orEmpty(),
                obtenerFuturoSeguro(fAudius).orEmpty(),
                obtenerFuturoSeguro(fOpenverse).orEmpty(),
                obtenerFuturoSeguro(fArchivo).orEmpty(),
                obtenerFuturoSeguro(fItunes).orEmpty(),
                obtenerFuturoSeguro(fDeezer).orEmpty()
            )
        } finally {
            executor.shutdownNow()
        }

        var clasificadas = AgregadorCatalogoMultifuente.clasificarResultadosBusqueda(
            listasPorFuente = listasPorFuente,
            consulta = limpio,
            limite = safeLimit
        )

        val sinCoincidenciaDirecta = clasificadas.none {
            BuscadorMusicalInteligente.puntuarPista(it.titulo, it.artista, it.genero, it.duracionMs, limpio) > 0
        }
        if (clasificadas.isEmpty() || sinCoincidenciaDirecta) {
            consultarNubePropia(consultaRed, safeLimit)?.takeIf { it.isNotEmpty() }?.let { nube ->
                clasificadas = AgregadorCatalogoMultifuente.clasificarResultadosBusqueda(
                    listasPorFuente = listOf(nube) + listasPorFuente,
                    consulta = limpio,
                    limite = safeLimit
                )
            }
        }

        if (clasificadas.isNotEmpty()) {
            return ResultadoCatalogo.Exito(clasificadas, desdeCache = false)
        }
        return ResultadoCatalogo.ErrorRed("No se obtuvieron resultados en línea en este momento.")
    }

    private fun obtenerFuturoSeguro(futuro: java.util.concurrent.Future<List<PistaRemota>>): List<PistaRemota>? = try {
        futuro.get(ESPERA_PARALELA_MS, TimeUnit.MILLISECONDS)
    } catch (_: Exception) {
        futuro.cancel(true)
        null
    }

    private fun consultarNubePropia(termino: String, limite: Int): List<PistaRemota>? {
        val cfg = cloudConfigProvider?.invoke() ?: return null
        val base = cfg.baseUrl.trim().trimEnd('/')
        if (!cfg.activo || !base.startsWith("https://", ignoreCase = true) || cfg.appToken.isBlank()) {
            return null
        }
        val encoded = URLEncoder.encode(termino, "UTF-8")
        val json = peticionJson(
            "$base/v1/catalog?q=$encoded&limit=${limite.coerceAtMost(24)}",
            extraHeaders = mapOf("X-App-Token" to cfg.appToken.trim())
        ) ?: return null
        return CatalogoJsonParser.parsearCatalogoNubePropia(json)
    }

    private fun consultarOpenverseCc(
        consultaOpt: String,
        consultaOriginal: String,
        generoRespaldo: String,
        limite: Int
    ): List<PistaRemota>? {
        fun consultaUnica(q: String): List<PistaRemota>? {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val pageSize = (limite * 2).coerceIn(10, 24)
            val url = "https://api.openverse.org/v1/audio/?q=$encoded&source=jamendo,wikimedia_audio&page_size=$pageSize"
            val json = peticionJson(url) ?: return null
            return CatalogoJsonParser.parsearCatalogoAbiertoCc(json, generoRespaldo = generoRespaldo)
        }
        val directa = consultaUnica(consultaOpt)?.takeIf { it.isNotEmpty() }
        if (directa != null) return directa.take(limite)

        if (!consultaOriginal.equals(consultaOpt, ignoreCase = true)) {
            consultaUnica(consultaOriginal)?.takeIf { it.isNotEmpty() }?.let { return it.take(limite) }
        }

        val palabraClave = consultaOpt.split(Regex("\\s+")).firstOrNull { it.length >= 3 }
        if (palabraClave != null && !palabraClave.equals(consultaOpt, ignoreCase = true)) {
            return consultaUnica(palabraClave)?.take(limite)
        }
        return null
    }

    private fun consultarAudiusAbierto(
        consultaOpt: String,
        generoRespaldo: String,
        limite: Int
    ): List<PistaRemota>? {
        val encoded = URLEncoder.encode(consultaOpt, "UTF-8")
        val url = "https://api.audius.co/v1/tracks/search?query=$encoded&app_name=VelvetStudio"
        val json = peticionJson(url) ?: return null
        return CatalogoJsonParser.parsearCatalogoRedAbierta(
            rawJson = json,
            prefijoStreamHttps = "https://api.audius.co/v1/tracks/",
            sufijoStream = "/stream?app_name=VelvetStudio",
            generoRespaldo = generoRespaldo
        ).take(limite)
    }

    private fun consultarArchivoAbierto(
        consultaOpt: String,
        generoRespaldo: String,
        limite: Int
    ): List<PistaRemota>? {
        val terminosSeguro = consultaOpt.replace(Regex("[^\\p{L}\\p{N}\\s-]"), " ").trim()
        if (terminosSeguro.isEmpty()) return null
        val lucene = "mediatype:audio AND collection:(netlabels OR blocsonic OR dwbmusic OR ektoplazm OR musopen) AND ($terminosSeguro)"
        val encoded = URLEncoder.encode(lucene, "UTF-8")
        val searchUrl = "https://archive.org/advancedsearch.php?q=$encoded" +
            "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=subject&fl[]=licenseurl&sort[]=downloads+desc&rows=4&page=1&output=json"
        val searchJson = peticionJson(searchUrl) ?: return null
        val items = CatalogoJsonParser.parsearBusquedaRepositorioAbierto(searchJson).take(3)
        if (items.isEmpty()) return null

        val acumuladas = mutableListOf<PistaRemota>()
        for (item in items) {
            if (acumuladas.size >= limite) break
            val idEnc = URLEncoder.encode(item.identificador, "UTF-8").replace("+", "%20")
            val metaJson = peticionJson("https://archive.org/metadata/$idEnc") ?: continue
            val pistas = CatalogoJsonParser.parsearArchivosRepositorioAbierto(
                rawJson = metaJson,
                urlBaseDescargaHttps = "https://archive.org/download/$idEnc",
                urlCaratulaHttps = "https://archive.org/services/img/$idEnc",
                item = item,
                generoRespaldo = generoRespaldo,
                maxPorItem = 2
            )
            acumuladas += pistas
        }
        return acumuladas.take(limite)
    }

    private fun consultarHearthisLibre(termino: String, generoRespaldo: String, limite: Int): List<PistaRemota>? {
        fun consultaUnica(q: String): List<PistaRemota>? {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val count = limite.coerceIn(8, 20)
            val url = "https://api-v2.hearthis.at/search?t=$encoded&page=1&count=$count"
            val json = peticionJson(url) ?: return null
            return CatalogoJsonParser.parsearCatalogoIndependiente(json, generoRespaldo = generoRespaldo)
        }
        val directa = consultaUnica(termino)?.takeIf { it.isNotEmpty() }
        if (directa != null) return directa

        val palabras = termino.split(Regex("\\s+")).filter { it.length >= 3 }
        if (palabras.size > 2) {
            consultaUnica(palabras.take(2).joinToString(" "))?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val masLarga = palabras.maxByOrNull { it.length }
        if (masLarga != null && !masLarga.equals(termino, ignoreCase = true)) {
            return consultaUnica(masLarga)
        }
        return null
    }

    private fun consultarItunes(termino: String, limite: Int): List<PistaRemota>? {
        val encoded = URLEncoder.encode(termino, "UTF-8")
        val url = "https://itunes.apple.com/search?term=$encoded&media=music&entity=song&limit=$limite"
        val json = peticionJson(url) ?: return null
        return CatalogoJsonParser.parsear(json, generoRespaldo = "En línea")
    }

    private fun consultarDeezer(termino: String, limite: Int): List<PistaRemota>? {
        val url = if (termino.equals("electronic chill instrumental", ignoreCase = true)) {
            "https://api.deezer.com/chart/0/tracks?limit=$limite"
        } else {
            val encoded = URLEncoder.encode(termino, "UTF-8")
            "https://api.deezer.com/search?q=$encoded&limit=$limite"
        }
        val json = peticionJson(url) ?: return null
        return CatalogoJsonParser.parsear(json, generoRespaldo = "En línea")
    }

    private fun consultarSeleccionKaraoke(limite: Int): List<PistaRemota>? {
        val semillas = listOf("Coldplay Viva La Vida", "Daft Punk Instant Crush", "The Weeknd Blinding Lights", "Queen Bohemian Rhapsody")
        val acumuladas = mutableListOf<PistaRemota>()
        for (semilla in semillas) {
            val parcial = consultarItunes(semilla, 4) ?: consultarDeezer(semilla, 4) ?: emptyList()
            parcial.forEach { p ->
                if (acumuladas.none { it.audioUrl == p.audioUrl }) {
                    acumuladas += p.copy(licencia = "Letra LRC")
                }
            }
            if (acumuladas.size >= limite) break
        }
        return acumuladas.take(limite).takeIf { it.isNotEmpty() }
    }

    private fun peticionJson(
        urlStr: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): String? {
        httpFetcher?.let { return it(urlStr, extraHeaders) }
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TIMEOUT_MS = 5_000
        private const val ESPERA_PARALELA_MS = 5_500L
        private const val USER_AGENT = "VelvetVinylStudio/2.0 (Android)"

        // Fábrica interna para pruebas unitarias sin tocar el servidor de red
        internal fun paraPruebas(
            cloudConfigProvider: (() -> ConfigDjRemoto)? = null,
            httpFetcher: (String, Map<String, String>) -> String?
        ): AdaptadorCatalogoPublico = AdaptadorCatalogoPublico(httpFetcher, cloudConfigProvider)
    }
}
