package com.example.pfinalmusicplayer.catalog

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

// Persiste resultados del catálogo en línea con expiración fresca (30 min) y respaldo sin conexión
class PrefsCacheCatalogoStore(context: Context) : CacheCatalogoStore {

    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun cargar(clave: String): List<PistaRemota>? {
        val raw = prefs.getString(clave, null) ?: return null
        return try {
            val arr = JSONArray(raw)
            val lista = ArrayList<PistaRemota>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val audioUrl = obj.optString("audioUrl", "")
                val titulo = obj.optString("titulo", "")
                if (titulo.isBlank() || !audioUrl.startsWith("https://")) continue
                lista += PistaRemota(
                    idRemoto = obj.optLong("idRemoto", 0L),
                    titulo = titulo,
                    artista = obj.optString("artista", "Artista desconocido"),
                    genero = obj.optString("genero", "En línea"),
                    duracionMs = obj.optLong("duracionMs", 30_000L),
                    audioUrl = audioUrl,
                    caratulaUrl = obj.optString("caratulaUrl", ""),
                    licencia = obj.optString("licencia", "")
                )
            }
            lista.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    override fun cargarFresco(clave: String): List<PistaRemota>? {
        val guardadoEn = prefs.getLong("$KEY_TS_PREFIX$clave", 0L)
        if (guardadoEn <= 0L || (System.currentTimeMillis() - guardadoEn) > TTL_FRESCO_MS) {
            return null
        }
        return cargar(clave)
    }

    override fun guardar(clave: String, pistas: List<PistaRemota>) {
        if (pistas.isEmpty()) return
        val arr = JSONArray()
        pistas.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("idRemoto", p.idRemoto)
                    put("titulo", p.titulo)
                    put("artista", p.artista)
                    put("genero", p.genero)
                    put("duracionMs", p.duracionMs)
                    put("audioUrl", p.audioUrl)
                    put("caratulaUrl", p.caratulaUrl)
                    put("licencia", p.licencia)
                }
            )
        }
        prefs.edit {
            putString(clave, arr.toString())
            putLong("$KEY_TS_PREFIX$clave", System.currentTimeMillis())
        }
    }

    private companion object {
        const val PREFS_NAME = "velvet_online_catalog_v3"
        const val KEY_TS_PREFIX = "ts_"
        const val TTL_FRESCO_MS = 30L * 60L * 1000L
    }
}
