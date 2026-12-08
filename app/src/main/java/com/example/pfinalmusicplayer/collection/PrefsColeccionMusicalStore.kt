package com.example.pfinalmusicplayer.collection

import android.content.Context
import androidx.core.content.edit

// Almacén SharedPreferences para favoritos y playlists del oyente
class PrefsColeccionMusicalStore(context: Context) : AlmacenColeccionStore {

    private val prefs =
        context.applicationContext.getSharedPreferences("velvet_user_collection", Context.MODE_PRIVATE)

    override fun cargarJson(): String? = prefs.getString(KEY_PAYLOAD, null)

    override fun guardarJson(json: String) {
        prefs.edit { putString(KEY_PAYLOAD, json) }
    }

    private companion object {
        const val KEY_PAYLOAD = "collection_v1"
    }
}

// Instancia compartida en proceso para sincronizar favoritos y playlists entre pantallas al instante
object ProveedorColeccionMusical {

    @Volatile
    private var instancia: GestorColeccionMusical? = null

    fun obtener(context: Context): GestorColeccionMusical {
        return instancia ?: synchronized(this) {
            instancia ?: GestorColeccionMusical(PrefsColeccionMusicalStore(context)).also {
                instancia = it
            }
        }
    }
}
