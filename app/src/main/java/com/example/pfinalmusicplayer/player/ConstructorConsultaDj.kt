package com.example.pfinalmusicplayer.player

import android.content.Context
import android.media.MediaPlayer
import com.example.pfinalmusicplayer.AlbumArtHelper
import com.example.pfinalmusicplayer.AudioModel
import com.example.pfinalmusicplayer.MyMediaPlayer
import com.example.pfinalmusicplayer.StudioSoundController
import com.example.pfinalmusicplayer.dj.CancionResumen
import com.example.pfinalmusicplayer.dj.ConsultaDj

// Construye las consultas del DJ desde el estado vivo del reproductor.
internal class ConstructorConsultaDj(
    private val contexto: Context,
    private val mediaPlayer: MediaPlayer,
    private val listaCanciones: () -> List<AudioModel>,
    private val cancionActual: () -> AudioModel,
    private val cancionActualInicializada: () -> Boolean,
    private val studioSound: () -> StudioSoundController
) {
    // Captura la cola, la posición y los ajustes actuales para la consulta del DJ.
    fun construirConsultaDj(mensaje: String): ConsultaDj {
        val resumen = listaCanciones().mapIndexed { idx, song ->
            CancionResumen(
                indice = idx,
                titulo = song.titulo,
                artista = song.artista,
                duracionMs = song.duracion.toLongOrNull() ?: 0L,
                genero = song.genero,
                esRemota = song.esRemota
            )
        }
        val reproduciendo = try {
            MyMediaPlayer.isPrepared && mediaPlayer.isPlaying
        } catch (_: IllegalStateException) {
            false
        }
        val posMs = try {
            if (MyMediaPlayer.isPrepared) mediaPlayer.currentPosition.toLong().coerceAtLeast(0L) else 0L
        } catch (_: IllegalStateException) {
            0L
        }
        val durMs = try {
            if (MyMediaPlayer.isPrepared) mediaPlayer.duration.toLong().coerceAtLeast(0L) else 0L
        } catch (_: IllegalStateException) {
            cancionActual().duracion.toLongOrNull() ?: 0L
        }
        return ConsultaDj(
            mensaje = mensaje,
            indiceActual = MyMediaPlayer.currentIndex,
            canciones = resumen,
            reproduciendo = reproduciendo,
            aleatorioActivo = MyMediaPlayer.isShuffle,
            repetirActivo = MyMediaPlayer.isRepeat,
            velocidad = MyMediaPlayer.playbackSpeed,
            perfilAcustico = studioSound().settings.preset,
            gravesPorciento = studioSound().settings.bassPercent,
            posicionActualMs = posMs,
            duracionActualMs = durMs,
            gananciasBandasDb = studioSound().bandGainsDb(),
            tieneCaratulaPersonalizada = cancionActualInicializada() &&
                AlbumArtHelper.hasCustomCover(contexto, cancionActual())
        )
    }

}
