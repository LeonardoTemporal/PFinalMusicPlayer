package com.example.pfinalmusicplayer.lyrics

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// Adaptador HTTP sin llave: lee archivo .lrc local, normaliza nombres y consulta LRCLIB (exacto + difuso q=) y respaldo
class AdaptadorLetrasLrcLib : LetrasPort {

    override fun obtenerLetras(consulta: ConsultaMetadatosPista): ResultadoLetras {
        leerSidecarLrcLocal(consulta.rutaLocal)?.let { return it }

        val limpio = NormalizadorConsultaLetras.limpiar(consulta.titulo, consulta.artista)
        if (limpio.titulo.isEmpty()) return ResultadoLetras.NoEncontradas(false)

        return try {
            consultarGet(limpio.titulo, limpio.artista, consulta.duracionMs)?.let { return it }
            consultarSearchEstructurado(limpio.titulo, limpio.artista)?.let { return it }

            val queryCompleta = listOf(limpio.artista, limpio.titulo)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            consultarSearchDifuso(queryCompleta)?.let { return it }

            if (limpio.artista.isNotBlank()) {
                consultarSearchDifuso(limpio.titulo)?.let { return it }
                consultarRespaldoTextoPlano(limpio.artista, limpio.titulo)?.let { return it }
            }

            ResultadoLetras.NoEncontradas(false)
        } catch (_: Exception) {
            ResultadoLetras.ErrorRed("No hubo conexión estable al consultar la letra.")
        }
    }

    fun buscarPorTerminoLibre(terminoLibre: String): ResultadoLetras {
        val q = terminoLibre.trim()
        if (q.isEmpty()) return ResultadoLetras.NoEncontradas(false)
        return try {
            consultarSearchDifuso(q) ?: ResultadoLetras.NoEncontradas(false)
        } catch (_: Exception) {
            ResultadoLetras.ErrorRed("No hubo conexión estable al buscar la letra.")
        }
    }

    private fun leerSidecarLrcLocal(rutaAudio: String): ResultadoLetras? {
        val ruta = rutaAudio.trim()
        if (ruta.isEmpty() || ruta.startsWith("https://", ignoreCase = true) || ruta.startsWith("http://", ignoreCase = true)) {
            return null
        }
        return try {
            val idxPunto = ruta.lastIndexOf('.')
            val base = if (idxPunto > 0) ruta.substring(0, idxPunto) else ruta
            val archivoLrc = File("$base.lrc")
            if (!archivoLrc.exists() || !archivoLrc.isFile || archivoLrc.length() > 512_000L) return null
            val contenido = archivoLrc.readText(Charsets.UTF_8)
            val lineas = LrcParser.parsear(contenido)
            if (lineas.isNotEmpty()) {
                ResultadoLetras.Sincronizadas(lineas, desdeCache = true, lrcCrudo = contenido)
            } else if (contenido.isNotBlank()) {
                ResultadoLetras.TextoPlano(contenido.trim(), desdeCache = true)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun consultarGet(titulo: String, artista: String, duracionMs: Long): ResultadoLetras? {
        if (artista.isEmpty()) return null
        val params = StringBuilder("track_name=").append(codificar(titulo))
            .append("&artist_name=").append(codificar(artista))
        val durSec = duracionMs / 1000L
        if (durSec > 0L) {
            params.append("&duration=").append(durSec)
        }
        val body = peticionJson("https://lrclib.net/api/get?$params", TIMEOUT_MS) ?: return null
        return decodificarObjeto(JSONObject(body))
    }

    private fun consultarSearchEstructurado(titulo: String, artista: String): ResultadoLetras? {
        val params = StringBuilder("track_name=").append(codificar(titulo))
        if (artista.isNotEmpty()) {
            params.append("&artist_name=").append(codificar(artista))
        }
        val body = peticionJson("https://lrclib.net/api/search?$params", TIMEOUT_MS) ?: return null
        return elegirMejorDeArreglo(JSONArray(body))
    }

    private fun consultarSearchDifuso(query: String): ResultadoLetras? {
        if (query.isBlank()) return null
        val body = peticionJson("https://lrclib.net/api/search?q=${codificar(query)}", TIMEOUT_MS) ?: return null
        return elegirMejorDeArreglo(JSONArray(body))
    }

    private fun elegirMejorDeArreglo(arr: JSONArray): ResultadoLetras? {
        var mejorPlano: ResultadoLetras.TextoPlano? = null
        var instrumentalDetectado: ResultadoLetras.Instrumental? = null
        for (i in 0 until arr.length()) {
            val res = decodificarObjeto(arr.optJSONObject(i) ?: continue) ?: continue
            when (res) {
                is ResultadoLetras.Sincronizadas -> return res
                is ResultadoLetras.TextoPlano -> if (mejorPlano == null) mejorPlano = res
                is ResultadoLetras.Instrumental -> if (instrumentalDetectado == null) instrumentalDetectado = res
                else -> Unit
            }
        }
        return mejorPlano ?: instrumentalDetectado
    }

    private fun consultarRespaldoTextoPlano(artista: String, titulo: String): ResultadoLetras? {
        val url = "https://api.lyrics.ovh/v1/${codificar(artista)}/${codificar(titulo)}"
        val body = try {
            peticionJson(url, FALLBACK_TIMEOUT_MS)
        } catch (_: Exception) {
            null
        } ?: return null
        val texto = JSONObject(body).optString("lyrics", "").trim()
        return if (texto.isNotEmpty() && texto != "null") {
            ResultadoLetras.TextoPlano(texto, false)
        } else {
            null
        }
    }

    private fun decodificarObjeto(obj: JSONObject): ResultadoLetras? {
        if (obj.optBoolean("instrumental", false)) {
            return ResultadoLetras.Instrumental(false)
        }
        val synced = obj.optString("syncedLyrics", "").trim()
        if (synced.isNotEmpty() && synced != "null") {
            val lineas = LrcParser.parsear(synced)
            if (lineas.isNotEmpty()) {
                return ResultadoLetras.Sincronizadas(lineas, false, synced)
            }
        }
        val plain = obj.optString("plainLyrics", "").trim()
        if (plain.isNotEmpty() && plain != "null") {
            return ResultadoLetras.TextoPlano(plain, false)
        }
        return null
    }

    private fun peticionJson(urlStr: String, timeoutMs: Int): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (code !in 200..299) throw IOException("HTTP $code")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun codificar(texto: String): String = URLEncoder.encode(texto, "UTF-8")

    private companion object {
        const val TIMEOUT_MS = 5500
        const val FALLBACK_TIMEOUT_MS = 3500
        const val USER_AGENT = "VelvetVinylStudio/2.0 (Android)"
    }
}
