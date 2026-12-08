package com.example.pfinalmusicplayer.lyrics

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// Adaptador HTTP sin llave de API que consulta catálogos públicos abiertos para enriquecer carátulas
class AdaptadorCaratulaRemota : CaratulaRemotaPort {

    override fun buscarCaratula(consulta: ConsultaMetadatosPista): CaratulaRemota? {
        val termino = construirTerminoBusqueda(consulta)
        if (termino.isEmpty()) return null

        buscarEnItunes(termino)?.let { return it }
        return buscarEnDeezer(termino)
    }

    private fun buscarEnItunes(termino: String): CaratulaRemota? {
        val url = "https://itunes.apple.com/search?term=${URLEncoder.encode(termino, "UTF-8")}&entity=song&limit=1"
        val jsonText = descargarTexto(url) ?: return null
        val results = JSONObject(jsonText).optJSONArray("results") ?: return null
        if (results.length() == 0) return null
        val art100 = results.getJSONObject(0).optString("artworkUrl100", "").trim()
        if (art100.isEmpty()) return null
        val highRes = art100.replace("100x100bb", "600x600bb")
        val bytes = descargarBytes(highRes) ?: return null
        return CaratulaRemota(bytes, "iTunes")
    }

    private fun buscarEnDeezer(termino: String): CaratulaRemota? {
        val url = "https://api.deezer.com/search?q=${URLEncoder.encode(termino, "UTF-8")}&limit=1"
        val jsonText = descargarTexto(url) ?: return null
        val data = JSONObject(jsonText).optJSONArray("data") ?: return null
        if (data.length() == 0) return null
        val album = data.getJSONObject(0).optJSONObject("album") ?: return null
        val coverUrl = album.optString("cover_big", "").ifBlank { album.optString("cover_medium", "") }
        if (coverUrl.isBlank()) return null
        val bytes = descargarBytes(coverUrl) ?: return null
        return CaratulaRemota(bytes, "Deezer")
    }

    private fun construirTerminoBusqueda(consulta: ConsultaMetadatosPista): String {
        val titulo = consulta.titulo.trim()
        if (titulo.isEmpty()) return ""
        val artista = consulta.artista.trim()
        val artistaValido = artista.isNotEmpty() &&
            !artista.equals("Artista desconocido", ignoreCase = true) &&
            !artista.equals("<unknown>", ignoreCase = true)
        return if (artistaValido) "$titulo $artista" else titulo
    }

    private fun descargarTexto(urlStr: String): String? {
        val bytes = descargarBytes(urlStr) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    private fun descargarBytes(urlStr: String): ByteArray? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_BYTES) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray().takeIf { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 5000
        const val MAX_BYTES = 2_500_000
        const val USER_AGENT = "PFinalMusicPlayer/1.0 (VelvetVinylStudio)"
    }
}
