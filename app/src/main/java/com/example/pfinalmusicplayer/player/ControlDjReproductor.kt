package com.example.pfinalmusicplayer.player

import android.os.Looper
import com.example.pfinalmusicplayer.AlbumArtHelper
import com.example.pfinalmusicplayer.AudioModel
import com.example.pfinalmusicplayer.MyMediaPlayer
import com.example.pfinalmusicplayer.StudioPreset
import com.example.pfinalmusicplayer.StudioSoundController
import com.example.pfinalmusicplayer.catalog.AdaptadorCatalogoPublico
import com.example.pfinalmusicplayer.catalog.CombinadorBiblioteca
import com.example.pfinalmusicplayer.catalog.PrefsCacheCatalogoStore
import com.example.pfinalmusicplayer.catalog.RepositorioCatalogoEnLinea
import com.example.pfinalmusicplayer.catalog.ResultadoCatalogo
import com.example.pfinalmusicplayer.collection.ProveedorColeccionMusical
import com.example.pfinalmusicplayer.databinding.ActivityMusicPlayerBinding
import com.example.pfinalmusicplayer.dj.PistaCatalogoSugerida
import com.example.pfinalmusicplayer.dj.PrefsConfigDjRemoto
import com.example.pfinalmusicplayer.dj.ReproductorDjControl
import com.example.pfinalmusicplayer.dj.VelvetAiDjSheet
import com.example.pfinalmusicplayer.media.MusicPlaybackService
import kotlin.math.abs

// Expone el estado vivo y las acciones de pantalla que necesita el control DJ.
internal interface AnfitrionControlDj {
    val actividad: android.app.Activity
    val binding: ActivityMusicPlayerBinding
    val mediaPlayer: android.media.MediaPlayer
    val handler: android.os.Handler
    val studioSound: StudioSoundController
    val catalogExecutor: java.util.concurrent.ExecutorService
    val listaCanciones: ArrayList<AudioModel>
    val cancionActual: AudioModel
    val cancionActualInicializada: Boolean
    val preferirFftVivo: Boolean
    val aiDjSheet: VelvetAiDjSheet?

    fun setResourcesWithMusic()
    fun actualizarEstadoVisualPlayPausa()
    fun siguienteCancion()
    fun anteriorCancion()
    fun actualizarEstadoBotonesModo()
    fun actualizarTextoVelocidad()
    fun abrirLetrasSincronizadas()
    fun buscarCaratulaHd()
    fun alternarModoEspectro()
    fun actualizarBotonFavorito()
}

// Ejecuta las acciones validadas del DJ con el mismo despacho al hilo principal.
internal class ControlDjReproductor(private val anfitrion: AnfitrionControlDj) : ReproductorDjControl {
    // Ejecuta en línea en el hilo principal; al publicar, descarta pantallas cerradas.
    private inline fun enHiloPrincipal(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            anfitrion.handler.post {
                if (!anfitrion.actividad.isDestroyed && !anfitrion.actividad.isFinishing) block()
            }
        }
    }

    // Selecciona una pista válida y actualiza la cabina.
    override fun reproducirIndice(indice: Int) = enHiloPrincipal {
        if (indice !in anfitrion.listaCanciones.indices) return@enHiloPrincipal
        MyMediaPlayer.currentIndex = indice
        anfitrion.setResourcesWithMusic()
        anfitrion.aiDjSheet?.actualizarContextoCabina()
    }

    // Pausa la reproducción y sincroniza los controles visibles.
    override fun pausar() = enHiloPrincipal {
        MyMediaPlayer.pause(anfitrion.actividad)
        anfitrion.actualizarEstadoVisualPlayPausa()
        anfitrion.aiDjSheet?.actualizarContextoCabina()
    }

    // Reanuda la reproducción y sincroniza los controles visibles.
    override fun reanudar() = enHiloPrincipal {
        MyMediaPlayer.resume(anfitrion.actividad)
        anfitrion.actualizarEstadoVisualPlayPausa()
        anfitrion.aiDjSheet?.actualizarContextoCabina()
    }

    // Avanza una pista y refresca la cabina.
    override fun siguiente() = enHiloPrincipal {
        anfitrion.siguienteCancion()
        anfitrion.aiDjSheet?.actualizarContextoCabina()
    }

    // Retrocede una pista y refresca la cabina.
    override fun anterior() = enHiloPrincipal {
        anfitrion.anteriorCancion()
        anfitrion.aiDjSheet?.actualizarContextoCabina()
    }

    // Aplica el modo aleatorio y actualiza su indicador.
    override fun establecerAleatorio(activo: Boolean) = enHiloPrincipal {
        MyMediaPlayer.isShuffle = activo
        anfitrion.actualizarEstadoBotonesModo()
    }

    // Aplica la repetición y actualiza su indicador.
    override fun establecerRepetir(activo: Boolean) = enHiloPrincipal {
        MyMediaPlayer.isRepeat = activo
        anfitrion.actualizarEstadoBotonesModo()
    }

    // Aplica la velocidad y sincroniza el servicio y la cabina.
    override fun establecerVelocidad(velocidad: Float) = enHiloPrincipal {
        MyMediaPlayer.applyPlaybackSpeed(velocidad)
        anfitrion.actualizarTextoVelocidad()
        MusicPlaybackService.sync(anfitrion.actividad)
        anfitrion.aiDjSheet?.actualizarContextoCabina()
    }

    // Vincula el estudio a la sesión y selecciona el perfil.
    override fun aplicarPerfilAcustico(perfil: StudioPreset) = enHiloPrincipal {
        anfitrion.studioSound.attach(anfitrion.mediaPlayer.audioSessionId)
        anfitrion.studioSound.selectPreset(perfil)
        anfitrion.aiDjSheet?.actualizarContextoCabina()
    }

    // Vincula el estudio a la sesión y ajusta los graves.
    override fun ajustarGraves(porciento: Int) = enHiloPrincipal {
        anfitrion.studioSound.attach(anfitrion.mediaPlayer.audioSessionId)
        anfitrion.studioSound.setBassPercent(porciento)
        anfitrion.aiDjSheet?.actualizarContextoCabina()
    }

    // Vincula el estudio a la sesión y aplica la curva personalizada.
    override fun aplicarBandasEq(gananciasDb: List<Int>) = enHiloPrincipal {
        anfitrion.studioSound.attach(anfitrion.mediaPlayer.audioSessionId)
        anfitrion.studioSound.setCustomCurveDb(gananciasDb)
        anfitrion.aiDjSheet?.actualizarContextoCabina()
    }

    // Acota el destino de búsqueda y sincroniza el progreso visible.
    override fun saltarPosicion(posicionMs: Long?, deltaMs: Long?) = enHiloPrincipal {
        if (!MyMediaPlayer.isPrepared) return@enHiloPrincipal
        try {
            val dur = anfitrion.mediaPlayer.duration.toLong().coerceAtLeast(0L)
            val actual = anfitrion.mediaPlayer.currentPosition.toLong().coerceAtLeast(0L)
            val rawTarget = when {
                posicionMs != null -> posicionMs
                deltaMs != null -> actual + deltaMs
                else -> actual
            }
            val destino = rawTarget.coerceIn(0L, dur)
            MyMediaPlayer.seekTo(anfitrion.actividad, destino)
            anfitrion.binding.seekbar.progress = destino.toInt()
            anfitrion.binding.tiempo.text = MyMediaPlayer.formatDuration(destino)
        } catch (_: IllegalStateException) {
        }
    }

    // Abre las letras en el hilo principal.
    override fun mostrarLetra() = enHiloPrincipal {
        anfitrion.abrirLetrasSincronizadas()
    }

    // Busca o restaura la portada solo cuando coincide el estado solicitado.
    override fun gestionarCaratulaHd(restaurarOriginal: Boolean) = enHiloPrincipal {
        if (!anfitrion.cancionActualInicializada) return@enHiloPrincipal
        val tieneCustom = AlbumArtHelper.hasCustomCover(anfitrion.actividad, anfitrion.cancionActual)
        if (restaurarOriginal == tieneCustom) {
            anfitrion.buscarCaratulaHd()
        }
    }

    // Cambia de espectro únicamente si el modo solicitado es distinto.
    override fun alternarEspectro(fftVivo: Boolean) = enHiloPrincipal {
        if (anfitrion.preferirFftVivo != fftVivo) {
            anfitrion.alternarModoEspectro()
        }
    }

    // Guarda el estado favorito de la pista actual y actualiza su icono.
    override fun establecerFavoritoActual(activo: Boolean) = enHiloPrincipal {
        if (!anfitrion.cancionActualInicializada) return@enHiloPrincipal
        ProveedorColeccionMusical.obtener(anfitrion.actividad)
            .establecerFavorito(anfitrion.cancionActual, activo)
        anfitrion.actualizarBotonFavorito()
    }

    // Convierte las sugerencias en pistas y las incorpora a la cola.
    override fun reproducirPistasSugeridas(
        termino: String,
        pistas: List<PistaCatalogoSugerida>,
        reproducirInmediato: Boolean
    ) = enHiloPrincipal {
        val modelos = pistas.map { p ->
            val rawHash = (p.idRemoto.ifEmpty { p.urlAudio }).hashCode().toLong()
            AudioModel(
                ruta = p.urlAudio,
                titulo = p.titulo,
                duracion = p.duracionMs.coerceAtLeast(1_000L).toString(),
                albumId = 0L,
                id = -abs(rawHash).coerceAtLeast(1L),
                artista = p.artista,
                genero = p.genero,
                caratulaUrl = p.urlCaratula,
                esRemota = true,
                licencia = p.licencia
            )
        }
        if (modelos.isEmpty()) {
            buscarYReproducirEnLinea(termino, reproducirInmediato)
            return@enHiloPrincipal
        }
        aplicarPistasEnCola(modelos, termino, reproducirInmediato)
    }

    // Consulta el catálogo en su ejecutor y publica el resultado en pantalla.
    override fun buscarYReproducirEnLinea(termino: String, reproducirInmediato: Boolean) {
        anfitrion.catalogExecutor.execute {
            val repo = RepositorioCatalogoEnLinea(
                AdaptadorCatalogoPublico { PrefsConfigDjRemoto(anfitrion.actividad).load() },
                PrefsCacheCatalogoStore(anfitrion.actividad)
            )
            val res = repo.buscarPistas(termino, limite = 16)
            val nuevas = if (res is ResultadoCatalogo.Exito) repo.comoAudioModels(res.pistas) else emptyList()

            enHiloPrincipal {
                if (nuevas.isEmpty()) {
                    anfitrion.aiDjSheet?.mostrarRespuestaExterna(
                        "No obtuve pistas libres de derechos para \"$termino\" en este momento. Verifica tu red e intenta otra búsqueda."
                    )
                    return@enHiloPrincipal
                }
                aplicarPistasEnCola(nuevas, termino, reproducirInmediato)
            }
        }
    }

    // Fusiona las pistas y conserva la selección y los mensajes de la cabina.
    private fun aplicarPistasEnCola(
        nuevas: List<AudioModel>,
        termino: String,
        reproducirInmediato: Boolean
    ) {
        val fusionada = CombinadorBiblioteca.fusionarSinDuplicados(anfitrion.listaCanciones, nuevas)
        anfitrion.listaCanciones.clear()
        anfitrion.listaCanciones.addAll(fusionada)
        MyMediaPlayer.songList = ArrayList(fusionada)

        val objetivo = nuevas.first()
        val idxDestino = anfitrion.listaCanciones.indexOfFirst {
            it.id == objetivo.id || (it.ruta == objetivo.ruta && it.ruta.isNotBlank())
        }.coerceAtLeast(0)

        anfitrion.binding.tvTrackCounter.text = "${MyMediaPlayer.currentIndex + 1} de ${anfitrion.listaCanciones.size}"
        if (reproducirInmediato) {
            MyMediaPlayer.currentIndex = idxDestino
            anfitrion.setResourcesWithMusic()
            anfitrion.aiDjSheet?.actualizarContextoCabina()
            val pistaElegida = anfitrion.listaCanciones[idxDestino]
            anfitrion.aiDjSheet?.mostrarRespuestaExterna(
                "Ya suena **${pistaElegida.titulo}** de ${pistaElegida.artista}. Añadí ${nuevas.size} canciones a tu cola.",
                "Reproduciendo ahora"
            )
        } else {
            anfitrion.aiDjSheet?.actualizarContextoCabina()
            anfitrion.aiDjSheet?.mostrarRespuestaExterna(
                "Agregué ${nuevas.size} canciones de \"$termino\" a tu cola actual.",
                "Añadido a tu cola"
            )
        }
    }
}
