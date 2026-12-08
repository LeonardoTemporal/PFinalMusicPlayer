package com.example.pfinalmusicplayer.lyrics

import android.content.Context
import androidx.core.content.edit

// Persiste letras descargadas en SharedPreferences para operar sin conexión después del primer acceso
class PrefsCacheLetrasStore(context: Context) : CacheLetrasStore {

    private val prefs =
        context.applicationContext.getSharedPreferences("velvet_lyrics_cache", Context.MODE_PRIVATE)

    override fun cargar(clave: String): EntradaCacheLetras? {
        val tipoRaw = prefs.getString("$KEY_TYPE$clave", null) ?: return null
        val tipo = runCatching { TipoCacheLetras.valueOf(tipoRaw) }.getOrNull() ?: return null
        val cuerpo = prefs.getString("$KEY_BODY$clave", "").orEmpty()
        return EntradaCacheLetras(tipo, cuerpo)
    }

    override fun guardar(clave: String, entrada: EntradaCacheLetras) {
        prefs.edit {
            putString("$KEY_TYPE$clave", entrada.tipo.name)
            putString("$KEY_BODY$clave", entrada.contenido)
        }
    }

    private companion object {
        const val KEY_TYPE = "type_"
        const val KEY_BODY = "body_"
    }
}
