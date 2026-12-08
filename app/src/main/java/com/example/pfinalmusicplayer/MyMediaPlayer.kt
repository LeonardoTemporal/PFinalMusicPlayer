package com.example.pfinalmusicplayer

import android.content.ContentUris
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.example.pfinalmusicplayer.media.AudioFocusController
import com.example.pfinalmusicplayer.media.CoordinadorFocoAudio
import com.example.pfinalmusicplayer.media.MusicPlaybackService
import com.example.pfinalmusicplayer.media.ReproductorFoco
import com.example.pfinalmusicplayer.media.PlaybackStateReducer
import java.util.Locale
import java.util.concurrent.TimeUnit

// Singleton que centraliza una única instancia de MediaPlayer y el estado global de reproducción
object MyMediaPlayer {

    private var instance: MediaPlayer? = null
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var prepareToken: Int = 0

    var currentIndex: Int = -1
    var currentSongId: Long = -1L
    @Volatile
    var isPrepared: Boolean = false
    @Volatile
    var isPreparing: Boolean = false
    var isShuffle: Boolean = false
    var isRepeat: Boolean = false
    var playbackSpeed: Float = 1.0f
    var currentAccentColor: Int = 0xFF22C55E.toInt()
    var currentAmbientColor: Int = 0xFF1A2A24.toInt()
    var songList: ArrayList<AudioModel> = arrayListOf()
    var onStateChanged: (() -> Unit)? = null

    fun getInstance(): MediaPlayer {
        if (instance == null) {
            instance = MediaPlayer()
        }
        return instance!!
    }

    fun currentSong(): AudioModel? = songList.getOrNull(currentIndex)

    fun isRemoteStream(song: AudioModel): Boolean =
        song.esRemota || song.ruta.startsWith("https://", ignoreCase = true)

    private var focoAudio: CoordinadorFocoAudio? = null

    // Coordinador único de foco de audio, audífonos y atenuación, ligado al reproductor único (MED-6..MED-10)
    private fun focoAudio(context: Context): CoordinadorFocoAudio = focoAudio ?: run {
        val appContext = context.applicationContext
        lateinit var coordinador: CoordinadorFocoAudio
        val sistema = AudioFocusController(appContext) { evento -> coordinador.alEvento(evento) }
        coordinador = CoordinadorFocoAudio(sistema, reproductorFoco(appContext))
        coordinador
    }.also { focoAudio = it }

    // Pausa y reanudación pedidas por el sistema (llamadas, otras apps), distintas de las del oyente
    private fun reproductorFoco(appContext: Context) = object : ReproductorFoco {
        override fun estaSonando(): Boolean = try {
            isPrepared && instance?.isPlaying == true
        } catch (_: IllegalStateException) {
            false
        }

        override fun pausarPorSistema() {
            try {
                instance?.takeIf { isPrepared && it.isPlaying }?.pause()
            } catch (_: IllegalStateException) {
            }
            notifyStateChanged()
            MusicPlaybackService.sync(appContext)
        }

        override fun reanudarPorSistema() {
            try {
                instance?.takeIf { isPrepared && !it.isPlaying }?.start()
            } catch (_: IllegalStateException) {
            }
            notifyStateChanged()
            MusicPlaybackService.sync(appContext)
        }

        override fun aplicarVolumen(volumen: Float) {
            try {
                instance?.setVolume(volumen, volumen)
            } catch (_: IllegalStateException) {
            }
        }
    }

    // La voz de Velvet AI atenúa la música mientras habla sin anular la atenuación de un aviso (MED-8)
    fun establecerVozHablando(context: Context, activa: Boolean) {
        focoAudio(context).vozHablando(activa)
    }

    private var studioSound: StudioSoundController? = null

    // Controlador único del estudio acústico, ligado a la misma sesión de audio del reproductor
    fun studioSound(context: Context): StudioSoundController =
        studioSound ?: StudioSoundController(PrefsSoundSettingsStore(context)) { sessionId ->
            AndroidAudioFxEngine(sessionId)
        }.also { studioSound = it }

    fun ensureCompletionListener(context: Context) {
        val appContext = context.applicationContext
        getInstance().setOnCompletionListener {
            if (isRepeat) {
                playSongAt(appContext, currentIndex)
            } else {
                skipNext(appContext)
            }
        }
    }

    // Inicia una pista de la cola global desde cualquier punto (actividad o notificación del sistema)
    fun playSongAt(context: Context, index: Int) {
        if (songList.isEmpty()) return
        currentIndex = index.coerceIn(0, songList.lastIndex)
        val song = currentSong() ?: return
        prepareAndPlay(context, song)
    }

    // Prepara una pista local de forma síncrona o una muestra HTTPS de forma asíncrona sin bloquear la UI
    fun prepareAndPlay(
        context: Context,
        song: AudioModel,
        onReadyUi: (() -> Unit)? = null,
        onErrorUi: (() -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        currentSongId = song.id

        val player = getInstance()
        resetPlayer()
        val token = ++prepareToken

        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            if (isRemoteStream(song)) {
                isPreparing = true
                player.setDataSource(song.ruta)
                player.setOnPreparedListener { mp ->
                    if (token != prepareToken) return@setOnPreparedListener
                    isPreparing = false
                    isPrepared = true
                    finalizarInicio(appContext, mp, song)
                    onReadyUi?.invoke()
                }
                player.setOnErrorListener { _, _, _ ->
                    if (token != prepareToken) return@setOnErrorListener true
                    isPreparing = false
                    isPrepared = false
                    notifyStateChanged()
                    onErrorUi?.invoke()
                    true
                }
                notifyStateChanged()
                player.prepareAsync()
            } else {
                if (song.id > 0L) {
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, song.id)
                    player.setDataSource(appContext, uri)
                } else {
                    player.setDataSource(song.ruta)
                }
                player.prepare()
                if (token != prepareToken) return
                isPrepared = true
                finalizarInicio(appContext, player, song)
                onReadyUi?.invoke()
            }
        } catch (_: Exception) {
            isPreparing = false
            isPrepared = false
            notifyStateChanged()
            onErrorUi?.invoke()
        }
    }

    private fun finalizarInicio(appContext: Context, player: MediaPlayer, song: AudioModel) {
        ensureCompletionListener(appContext)
        // Si el sistema niega el audio (por ejemplo, durante una llamada) la pista queda en pausa (MED-10)
        if (focoAudio(appContext).antesDeSonar()) {
            player.start()
        }
        val ctrl = studioSound(appContext)
        ctrl.applyAutoGenreIfEnabled(song.genero, song.titulo, song.artista)
        ctrl.attach(player.audioSessionId)
        if (playbackSpeed != 1.0f) {
            applyPlaybackSpeed(playbackSpeed)
        }
        notifyStateChanged()
        MusicPlaybackService.sync(appContext)
    }

    fun pause(context: Context) {
        if (!isPrepared) return
        try {
            val player = getInstance()
            if (player.isPlaying) player.pause()
        } catch (_: IllegalStateException) {
        }
        focoAudio(context).pausaDelOyente()
        notifyStateChanged()
        MusicPlaybackService.sync(context.applicationContext)
    }

    fun resume(context: Context) {
        if (!isPrepared) {
            if (!isPreparing && songList.isNotEmpty() && currentIndex in songList.indices) {
                playSongAt(context, currentIndex)
            }
            return
        }
        try {
            val player = getInstance()
            if (!player.isPlaying && focoAudio(context).antesDeSonar()) player.start()
        } catch (_: IllegalStateException) {
        }
        notifyStateChanged()
        MusicPlaybackService.sync(context.applicationContext)
    }

    fun togglePlayPause(context: Context) {
        val playing = try {
            isPrepared && getInstance().isPlaying
        } catch (_: IllegalStateException) {
            false
        }
        if (playing) pause(context) else resume(context)
    }

    fun skipNext(context: Context) {
        if (songList.isEmpty()) return
        val next = PlaybackStateReducer.nextIndex(currentIndex, songList.size, isShuffle)
        if (next >= 0) playSongAt(context, next)
    }

    fun skipPrevious(context: Context) {
        if (songList.isEmpty()) return
        val prev = PlaybackStateReducer.previousIndex(currentIndex, songList.size, isShuffle)
        if (prev >= 0) playSongAt(context, prev)
    }

    fun seekTo(context: Context, posMs: Long) {
        if (!isPrepared) return
        try {
            getInstance().seekTo(posMs.coerceAtLeast(0L).toInt())
        } catch (_: IllegalStateException) {
        }
        notifyStateChanged()
        MusicPlaybackService.sync(context.applicationContext)
    }

    fun notifyStateChanged() {
        mainHandler.post { onStateChanged?.invoke() }
    }

    // Detiene y reinicia el reproductor de forma segura para evitar dos audios simultáneos
    fun resetPlayer() {
        prepareToken += 1
        val player = getInstance()
        isPrepared = false
        isPreparing = false
        try {
            if (player.isPlaying) {
                player.stop()
            }
        } catch (_: IllegalStateException) {
        }
        player.setOnPreparedListener(null)
        player.setOnErrorListener(null)
        player.reset()
    }

    // Cambia la velocidad de reproducción preservando si la pista estaba pausada
    fun applyPlaybackSpeed(speed: Float) {
        playbackSpeed = speed
        if (!isPrepared) return
        val player = getInstance()
        try {
            val estabaSonando = player.isPlaying
            player.playbackParams = player.playbackParams.setSpeed(speed)
            if (!estabaSonando && player.isPlaying) {
                player.pause()
            }
        } catch (_: Exception) {
        }
    }

    // Convierte milisegundos al formato legible mm:ss
    fun formatDuration(millis: Long): String {
        val safeMillis = millis.coerceAtLeast(0L)
        val minutes = TimeUnit.MILLISECONDS.toMinutes(safeMillis)
        val seconds = TimeUnit.MILLISECONDS.toSeconds(safeMillis) % 60
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
