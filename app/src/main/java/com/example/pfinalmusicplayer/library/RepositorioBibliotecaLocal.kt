package com.example.pfinalmusicplayer.library

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.example.pfinalmusicplayer.AudioModel
import java.io.File

// Lee las canciones del dispositivo desde MediaStore; se llama desde un hilo de trabajo (LIB-1)
class RepositorioBibliotecaLocal(private val context: Context) {

    fun consultar(): List<AudioModel> {
        val canciones = ArrayList<AudioModel>()
        val baseColumns = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.ARTIST
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            baseColumns.add(MediaStore.Audio.Media.GENRE)
        }
        val seleccion = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val orden = "${MediaStore.Audio.Media.TITLE} ASC"

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            baseColumns.toTypedArray(),
            seleccion,
            null,
            orden
        )?.use { cursor ->
            val colId = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val colTitulo = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val colRuta = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val colDuracion = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val colAlbumId = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val colArtista = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val colGenero = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
            } else -1

            while (cursor.moveToNext()) {
                val id = cursor.getLong(colId)
                val titulo = cursor.getString(colTitulo) ?: "Sin título"
                val ruta = cursor.getString(colRuta) ?: ""
                val duracionMs = cursor.getLong(colDuracion)
                val albumId = cursor.getLong(colAlbumId)
                val artistaCrudo = cursor.getString(colArtista) ?: ""
                val artista = if (artistaCrudo.isBlank() || artistaCrudo == "<unknown>") {
                    "Artista desconocido"
                } else {
                    artistaCrudo
                }
                val genero = if (colGenero >= 0) cursor.getString(colGenero).orEmpty().trim() else ""

                val archivoValido = Build.VERSION.SDK_INT == Build.VERSION_CODES.Q ||
                    ruta.isBlank() ||
                    File(ruta).exists()

                if (duracionMs > 0L && archivoValido) {
                    canciones.add(
                        AudioModel(
                            ruta = ruta,
                            titulo = titulo,
                            duracion = duracionMs.toString(),
                            albumId = albumId,
                            id = id,
                            artista = artista,
                            genero = genero,
                            esRemota = false
                        )
                    )
                }
            }
        }
        return canciones
    }
}
