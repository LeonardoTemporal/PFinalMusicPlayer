package com.example.pfinalmusicplayer.player

import android.app.Activity
import android.graphics.BitmapFactory
import android.os.Handler
import android.view.HapticFeedbackConstants
import android.widget.Toast
import com.example.pfinalmusicplayer.AlbumArtHelper
import com.example.pfinalmusicplayer.AudioModel
import com.example.pfinalmusicplayer.R
import com.example.pfinalmusicplayer.databinding.ActivityMusicPlayerBinding
import com.example.pfinalmusicplayer.lyrics.AdaptadorCaratulaRemota
import com.example.pfinalmusicplayer.lyrics.ConsultaMetadatosPista
import com.example.pfinalmusicplayer.media.MusicPlaybackService
import java.util.concurrent.ExecutorService
import com.example.pfinalmusicplayer.lyrics.BuscadorCaratulaHd

// Busca o restaura carátulas HD y actualiza su acceso en el reproductor.
internal class CaratulaHdReproductor(
    private val actividad: Activity,
    private val binding: ActivityMusicPlayerBinding,
    private val handler: Handler,
    private val artworkExecutor: ExecutorService,
    private val cancionActual: () -> AudioModel,
    private val cancionActualInicializada: () -> Boolean,
    private val visuales: VisualesReproductor
) {
    // Actualiza la etiqueta del botón HD según si la pista ya usa una carátula descargada
    fun actualizarChipCaratula() {
        val tienePersonalizada = cancionActualInicializada() &&
            AlbumArtHelper.hasCustomCover(actividad, cancionActual())
        binding.chipFetchArt.setText(
            if (tienePersonalizada) R.string.hd_cover_restore else R.string.hd_cover_fetch
        )
        binding.chipFetchArt.contentDescription = actividad.getString(
            if (tienePersonalizada) R.string.hd_cover_restore_desc else R.string.hd_cover_desc
        )
        visuales.actualizarEstiloBotonesEstudio()
    }

    // Consulta carátula HD opcional o restaura la portada original sin cortar la reproducción
    fun buscarCaratulaHd() {
        binding.chipFetchArt.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val pista = if (cancionActualInicializada()) cancionActual() else return

        if (AlbumArtHelper.hasCustomCover(actividad, pista)) {
            AlbumArtHelper.clearCustomCover(actividad, pista)
            actualizarChipCaratula()
            AlbumArtHelper.loadCover(actividad, pista, 512, binding.icono) { accent, ambient ->
                visuales.aplicarPaletaDinamica(accent, ambient)
                visuales.actualizarCapaAmbiental()
                MusicPlaybackService.sync(actividad)
            }
            Toast.makeText(actividad, R.string.hd_cover_restored, Toast.LENGTH_SHORT).show()
            return
        }

        binding.chipFetchArt.isEnabled = false
        binding.chipFetchArt.setText(R.string.hd_cover_fetching)

        val consulta = ConsultaMetadatosPista(
            claveCache = pista.id.toString(),
            titulo = pista.titulo,
            artista = pista.artista,
            duracionMs = pista.duracion.toLongOrNull() ?: 0L
        )
        val buscador = BuscadorCaratulaHd(AdaptadorCaratulaRemota())

        artworkExecutor.execute {
            val encontrada = buscador.buscar(consulta)
            val bitmap = encontrada?.bytesImagen?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
            if (bitmap != null) {
                AlbumArtHelper.saveCustomCover(actividad, pista, bitmap)
            }
            handler.post {
                if (actividad.isDestroyed || actividad.isFinishing) return@post
                binding.chipFetchArt.isEnabled = true
                if (bitmap != null) {
                    if (cancionActualInicializada() && cancionActual().id == pista.id) {
                        actualizarChipCaratula()
                        AlbumArtHelper.loadCover(actividad, pista, 512, binding.icono) { accent, ambient ->
                            visuales.aplicarPaletaDinamica(accent, ambient)
                            visuales.actualizarCapaAmbiental()
                            MusicPlaybackService.sync(actividad)
                        }
                    } else {
                        actualizarChipCaratula()
                    }
                    Toast.makeText(actividad, R.string.hd_cover_updated, Toast.LENGTH_SHORT).show()
                } else {
                    actualizarChipCaratula()
                    Toast.makeText(actividad, R.string.hd_cover_not_found, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

}
