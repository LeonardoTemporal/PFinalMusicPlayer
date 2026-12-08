package com.example.pfinalmusicplayer

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.view.HapticFeedbackConstants
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.pfinalmusicplayer.collection.ColeccionDialogs
import com.example.pfinalmusicplayer.collection.ProveedorColeccionMusical
import com.example.pfinalmusicplayer.databinding.ActivityMusicPlayerBinding
import com.example.pfinalmusicplayer.dj.AdaptadorDjHibrido
import com.example.pfinalmusicplayer.dj.AdaptadorDjLocal
import com.example.pfinalmusicplayer.dj.AdaptadorDjRemoto
import com.example.pfinalmusicplayer.dj.CoordinadorAiDj
import com.example.pfinalmusicplayer.dj.PrefsConfigDjRemoto
import com.example.pfinalmusicplayer.dj.VelvetAiDjSheet
import com.example.pfinalmusicplayer.dj.VelvetVoiceSpeaker
import com.example.pfinalmusicplayer.lyrics.ConsultaMetadatosPista
import com.example.pfinalmusicplayer.lyrics.VelvetLyricsSheet
import com.example.pfinalmusicplayer.media.MusicPlaybackService
import com.example.pfinalmusicplayer.media.PlaybackStateReducer
import com.example.pfinalmusicplayer.visualizer.AndroidSpectrumEngine
import com.example.pfinalmusicplayer.visualizer.AudioSpectrumProcessor
import com.example.pfinalmusicplayer.visualizer.SpectrumSessionCoordinator
import java.util.concurrent.Executors
import com.example.pfinalmusicplayer.player.AnfitrionControlDj
import com.example.pfinalmusicplayer.player.CaratulaHdReproductor
import com.example.pfinalmusicplayer.player.ConstructorConsultaDj
import com.example.pfinalmusicplayer.player.ControlDjReproductor
import com.example.pfinalmusicplayer.player.VisualesReproductor

// Reproductor inmersivo con paleta dinámica, visualizador de ondas, física de resortes y control de velocidad
class MusicPlayerActivity : AppCompatActivity() {

    private val binding by lazy { ActivityMusicPlayerBinding.inflate(layoutInflater) }
    private val mediaPlayer = MyMediaPlayer.getInstance()
    private val handler = Handler(Looper.getMainLooper())
    private val speeds = listOf(1.0f, 1.25f, 1.5f, 0.75f)
    private var listaCanciones: ArrayList<AudioModel> = arrayListOf()
    private lateinit var cancionActual: AudioModel
    private var isUserSeeking = false
    // Estudio acústico compartido, asistente DJ y desenfoque ambiental (RenderEffect existe desde Android 12)
    private val studioSound by lazy { MyMediaPlayer.studioSound(this) }
    private var studioSheet: StudioSoundSheet? = null
    private var aiDjSheet: VelvetAiDjSheet? = null
    private var lyricsSheet: VelvetLyricsSheet? = null
    private var voiceSpeaker: VelvetVoiceSpeaker? = null
    private val artworkExecutor = Executors.newSingleThreadExecutor()
    private val catalogExecutor = Executors.newSingleThreadExecutor()
    private var preferirFftVivo = true
    private val spectrumCoordinator = SpectrumSessionCoordinator { sessionId, onFrame ->
        AndroidSpectrumEngine(sessionId, onFrame)
    }

    private val visuales by lazy {
        VisualesReproductor(this, binding, mediaPlayer, { studioSound }, { cancionActual },
            { ::cancionActual.isInitialized }, { spectrumCoordinator.isLive })
    }
    private val caratulas by lazy {
        CaratulaHdReproductor(this, binding, handler, artworkExecutor, { cancionActual },
            { ::cancionActual.isInitialized }, visuales)
    }
    private val constructorConsultaDj by lazy {
        ConstructorConsultaDj(this, mediaPlayer, { listaCanciones }, { cancionActual },
            { ::cancionActual.isInitialized }, { studioSound })
    }

    // Adapta los colaboradores privados de la pantalla al puerto del control DJ.
    private val anfitrionDj = object : AnfitrionControlDj {
        override val actividad get() = this@MusicPlayerActivity
        override val binding get() = this@MusicPlayerActivity.binding
        override val mediaPlayer get() = this@MusicPlayerActivity.mediaPlayer
        override val handler get() = this@MusicPlayerActivity.handler
        override val studioSound get() = this@MusicPlayerActivity.studioSound
        override val catalogExecutor get() = this@MusicPlayerActivity.catalogExecutor
        override val listaCanciones get() = this@MusicPlayerActivity.listaCanciones
        override val cancionActual get() = this@MusicPlayerActivity.cancionActual
        override val cancionActualInicializada get() = this@MusicPlayerActivity::cancionActual.isInitialized
        override val preferirFftVivo get() = this@MusicPlayerActivity.preferirFftVivo
        override val aiDjSheet get() = this@MusicPlayerActivity.aiDjSheet
        override fun setResourcesWithMusic() = this@MusicPlayerActivity.setResourcesWithMusic()
        override fun actualizarEstadoVisualPlayPausa() = visuales.actualizarEstadoVisualPlayPausa()
        override fun siguienteCancion() = this@MusicPlayerActivity.siguienteCancion()
        override fun anteriorCancion() = this@MusicPlayerActivity.anteriorCancion()
        override fun actualizarEstadoBotonesModo() = visuales.actualizarEstadoBotonesModo()
        override fun actualizarTextoVelocidad() = visuales.actualizarTextoVelocidad()
        override fun abrirLetrasSincronizadas() = this@MusicPlayerActivity.abrirLetrasSincronizadas()
        override fun buscarCaratulaHd() = caratulas.buscarCaratulaHd()
        override fun alternarModoEspectro() = this@MusicPlayerActivity.alternarModoEspectro()
        override fun actualizarBotonFavorito() = visuales.actualizarBotonFavorito()
    }

    private val audioPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                preferirFftVivo = true
                vincularEspectroSiAplica()
            } else {
                preferirFftVivo = false
                desactivarEspectroVivo()
                Toast.makeText(this, R.string.vis_permission_fallback, Toast.LENGTH_SHORT).show()
            }
        }

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) MusicPlaybackService.sync(this)
        }

    private val speechLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val texto = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                .orEmpty()
            aiDjSheet?.recibirDictado(texto)
        }

    // Sincroniza progreso del SeekBar, visualizador y reloj mm:ss en el hilo principal
    private val updateSeekBarRunnable = object : Runnable {
        override fun run() {
            if (MyMediaPlayer.isPrepared && !isUserSeeking) {
                try {
                    val currentPos = mediaPlayer.currentPosition
                    binding.seekbar.progress = currentPos
                    binding.tiempo.text = MyMediaPlayer.formatDuration(currentPos.toLong())
                } catch (_: IllegalStateException) {
                }
            }
            visuales.actualizarEstadoVisualPlayPausa()
            handler.postDelayed(this, 200L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContentView(binding.root)
        val baseLeft = binding.main.paddingLeft
        val baseTop = binding.main.paddingTop
        val baseRight = binding.main.paddingRight
        val baseBottom = binding.main.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(
                baseLeft + systemBars.left,
                baseTop + systemBars.top,
                baseRight + systemBars.right,
                baseBottom + systemBars.bottom
            )
            insets
        }
        listaCanciones = recuperarListaCanciones()
        if (listaCanciones.isEmpty()) {
            Toast.makeText(this, "No se encontraron canciones para reproducir", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        MyMediaPlayer.currentIndex = MyMediaPlayer.currentIndex.coerceIn(0, listaCanciones.lastIndex)
        if (MyMediaPlayer.songList.isEmpty()) {
            MyMediaPlayer.songList = ArrayList(listaCanciones)
        }
        solicitarPermisoNotificacionSiAplica()
        binding.titulo.isSelected = true
        visuales.configurarCapaAmbiental()
        visuales.aplicarGradienteFondo(MyMediaPlayer.currentAmbientColor, animado = false)
        visuales.configurarAnimadorVinilo()
        configurarControles()
        visuales.actualizarEstadoBotonesModo()
        visuales.actualizarTextoVelocidad()
        val resumir = intent.getBooleanExtra("RESUMIR", false)
        val pistaDestino = listaCanciones[MyMediaPlayer.currentIndex]
        if ((resumir || savedInstanceState != null) &&
            (MyMediaPlayer.isPrepared || MyMediaPlayer.isPreparing) &&
            MyMediaPlayer.currentSongId == pistaDestino.id
        ) {
            sincronizarConCancionActual()
            if (MyMediaPlayer.isPrepared) {
                studioSound.attach(mediaPlayer.audioSessionId)
            }
            MusicPlaybackService.sync(this)
        } else {
            setResourcesWithMusic()
        }
        if (savedInstanceState == null && intent.getBooleanExtra("OPEN_AI_DJ", false)) {
            handler.post {
                if (!isDestroyed && !isFinishing) abrirAsistenteDj()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        visuales.actualizarTextoVelocidad()
        visuales.invalidarEstadoPlayPausa()
        visuales.actualizarEstadoVisualPlayPausa()
        vincularEspectroSiAplica()
        MyMediaPlayer.onStateChanged = {
            if (!isDestroyed && !isFinishing) sincronizarSiCambioDesdeServicio()
        }
        handler.removeCallbacks(updateSeekBarRunnable)
        handler.post(updateSeekBarRunnable)
    }

    override fun onPause() {
        super.onPause()
        MyMediaPlayer.onStateChanged = null
        handler.removeCallbacks(updateSeekBarRunnable)
        binding.waveformView.setPlaying(false)
        binding.auroraView.setPlaying(false)
        spectrumCoordinator.stop()
        visuales.pausarVinilo()
        voiceSpeaker?.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        MyMediaPlayer.onStateChanged = null
        spectrumCoordinator.release()
        studioSheet?.dismiss()
        studioSheet = null
        aiDjSheet?.dismiss()
        aiDjSheet = null
        lyricsSheet?.dismiss()
        lyricsSheet = null
        artworkExecutor.shutdownNow()
        catalogExecutor.shutdownNow()
        voiceSpeaker?.shutdown()
        voiceSpeaker = null
        visuales.cancelarAnimaciones()
        handler.removeCallbacks(updateSeekBarRunnable)
    }

    private fun recuperarListaCanciones(): ArrayList<AudioModel> {
        val rawList: ArrayList<*>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getSerializableExtra("Lista", ArrayList::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getSerializableExtra("Lista") as? ArrayList<*>
        }

        val parsed = rawList?.filterIsInstance<AudioModel>()?.let { ArrayList(it) }
        return if (!parsed.isNullOrEmpty()) parsed else ArrayList(MyMediaPlayer.songList)
    }

    private fun configurarControles() {
        binding.btnBack.setOnClickListener { finish() }
        binding.btnAiDj.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            abrirAsistenteDj()
        }
        binding.btnStudio.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            abrirEstudioAcustico()
        }
        binding.btnFavoriteTrack.setOnClickListener { view ->
            if (!::cancionActual.isInitialized) return@setOnClickListener
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            val ahoraFav = ProveedorColeccionMusical.obtener(this).alternarFavorito(cancionActual)
            visuales.actualizarBotonFavorito()
            visuales.animarResorte(view)
            Toast.makeText(
                this,
                if (ahoraFav) R.string.fav_added_toast else R.string.fav_removed_toast,
                Toast.LENGTH_SHORT
            ).show()
        }
        binding.btnAddToPlaylist.setOnClickListener { view ->
            if (!::cancionActual.isInitialized) return@setOnClickListener
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            ColeccionDialogs.mostrarSelectorPlaylist(this, cancionActual)
        }
        binding.chipVisualizerMode.setOnClickListener { alternarModoEspectro() }
        binding.waveformView.setOnClickListener { alternarModoEspectro() }
        binding.waveformView.onSeekFraction = { fraction ->
            if (MyMediaPlayer.isPrepared) {
                try {
                    val dur = mediaPlayer.duration.coerceAtLeast(1)
                    val targetMs = (dur * fraction).toLong().coerceIn(0L, dur.toLong())
                    MyMediaPlayer.seekTo(this@MusicPlayerActivity, targetMs)
                    binding.seekbar.progress = targetMs.toInt()
                    binding.tiempo.text = MyMediaPlayer.formatDuration(targetMs)
                } catch (_: IllegalStateException) {
                }
            }
        }
        binding.chipLyrics.setOnClickListener { abrirLetrasSincronizadas() }
        binding.chipFetchArt.setOnClickListener { caratulas.buscarCaratulaHd() }
        binding.playPauseCard.setOnClickListener { view ->
            visuales.animarResorte(view)
            alternarPlayPausa()
        }
        binding.siguiente.setOnClickListener { view ->
            visuales.animarResorte(view)
            siguienteCancion()
        }
        binding.previa.setOnClickListener { view ->
            visuales.animarResorte(view)
            anteriorCancion()
        }
        binding.btnRepeat.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            MyMediaPlayer.isRepeat = !MyMediaPlayer.isRepeat
            visuales.actualizarEstadoBotonesModo()
        }
        binding.btnShuffle.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            MyMediaPlayer.isShuffle = !MyMediaPlayer.isShuffle
            visuales.actualizarEstadoBotonesModo()
        }
        binding.btnSpeed.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            val nextIdx = (speeds.indexOf(MyMediaPlayer.playbackSpeed) + 1) % speeds.size
            MyMediaPlayer.applyPlaybackSpeed(speeds[nextIdx])
            visuales.actualizarTextoVelocidad()
            MusicPlaybackService.sync(this)
        }
        binding.seekbar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    binding.tiempo.text = MyMediaPlayer.formatDuration(progress.toLong())
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = true
            }
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                if (seekBar != null && MyMediaPlayer.isPrepared) {
                    MyMediaPlayer.seekTo(this@MusicPlayerActivity, seekBar.progress.toLong())
                }
                isUserSeeking = false
            }
        })

        MyMediaPlayer.ensureCompletionListener(applicationContext)
    }

    // Sincroniza la pantalla al volver del mini-reproductor o tras rotar la tablet sin reiniciar el audio
    private fun sincronizarConCancionActual() {
        poblarMetadatosBase()
        if (MyMediaPlayer.isPreparing) {
            binding.seekbar.progress = 0
            binding.tiempo.text = MyMediaPlayer.formatDuration(0L)
            binding.tiempoTotal.setText(R.string.player_buffering)
        } else {
            try {
                val dur = mediaPlayer.duration
                val pos = mediaPlayer.currentPosition
                binding.seekbar.max = dur
                binding.seekbar.progress = pos
                binding.tiempo.text = MyMediaPlayer.formatDuration(pos.toLong())
                binding.tiempoTotal.text = MyMediaPlayer.formatDuration(dur.toLong())
            } catch (_: IllegalStateException) {
            }
        }
        visuales.invalidarEstadoPlayPausa()
        visuales.actualizarEstadoVisualPlayPausa()
    }

    private fun setResourcesWithMusic() {
        poblarMetadatosBase()
        binding.tiempo.text = "00:00"
        binding.tiempoTotal.text =
            MyMediaPlayer.formatDuration(cancionActual.duracion.toLongOrNull() ?: 0L)
        playMusic()
    }

    private fun poblarMetadatosBase() {
        cancionActual = listaCanciones[MyMediaPlayer.currentIndex]
        MyMediaPlayer.currentSongId = cancionActual.id

        binding.tvTrackCounter.text = "${MyMediaPlayer.currentIndex + 1} de ${listaCanciones.size}"
        binding.titulo.text = cancionActual.titulo
        binding.titulo.isSelected = true
        binding.artistaPlayer.text = if (cancionActual.esRemota && cancionActual.licencia.isNotBlank()) {
            "${cancionActual.artista} · ${cancionActual.licencia}"
        } else {
            cancionActual.artista
        }
        caratulas.actualizarChipCaratula()
        visuales.actualizarBotonFavorito()

        AlbumArtHelper.loadCover(
            context = this,
            song = cancionActual,
            sizePx = 512,
            imageView = binding.icono
        ) { accent, ambient ->
            visuales.aplicarPaletaDinamica(accent, ambient)
            visuales.actualizarCapaAmbiental()
            if (MyMediaPlayer.isPrepared) {
                MusicPlaybackService.sync(this)
            }
        }
    }

    private fun playMusic() {
        val pistaObjetivo = cancionActual
        val esRemota = MyMediaPlayer.isRemoteStream(pistaObjetivo)
        if (esRemota) {
            binding.tiempoTotal.setText(R.string.player_buffering)
            binding.seekbar.progress = 0
            visuales.invalidarEstadoPlayPausa()
            visuales.actualizarEstadoVisualPlayPausa()
        }

        MyMediaPlayer.prepareAndPlay(
            context = this,
            song = pistaObjetivo,
            onReadyUi = {
                handler.post {
                    if (isDestroyed || isFinishing) return@post
                    if (::cancionActual.isInitialized && cancionActual.id == pistaObjetivo.id) {
                        vincularEspectroSiAplica()
                        try {
                            val dur = mediaPlayer.duration
                            binding.seekbar.progress = 0
                            binding.seekbar.max = dur
                            binding.tiempoTotal.text = MyMediaPlayer.formatDuration(dur.toLong())
                        } catch (_: IllegalStateException) {
                        }
                        visuales.invalidarEstadoPlayPausa()
                        visuales.actualizarEstadoVisualPlayPausa()
                    }
                }
            },
            onErrorUi = {
                handler.post {
                    if (isDestroyed || isFinishing) return@post
                    Toast.makeText(this, R.string.player_error_loading, Toast.LENGTH_SHORT).show()
                    visuales.invalidarEstadoPlayPausa()
                    visuales.actualizarEstadoVisualPlayPausa()
                }
            }
        )
    }

    private fun alternarPlayPausa() {
        MyMediaPlayer.togglePlayPause(this)
        visuales.actualizarEstadoVisualPlayPausa()
    }

    private fun siguienteCancion() {
        val next = PlaybackStateReducer.nextIndex(
            MyMediaPlayer.currentIndex,
            listaCanciones.size,
            MyMediaPlayer.isShuffle
        )
        if (next < 0) return
        MyMediaPlayer.currentIndex = next
        setResourcesWithMusic()
    }

    private fun anteriorCancion() {
        val prev = PlaybackStateReducer.previousIndex(
            MyMediaPlayer.currentIndex,
            listaCanciones.size,
            MyMediaPlayer.isShuffle
        )
        if (prev < 0) return
        MyMediaPlayer.currentIndex = prev
        setResourcesWithMusic()
    }

    private fun solicitarPermisoNotificacionSiAplica() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = getSharedPreferences("velvet_prefs", MODE_PRIVATE)
        if (prefs.getBoolean("notif_asked", false)) return
        prefs.edit { putBoolean("notif_asked", true) }
        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun sincronizarSiCambioDesdeServicio() {
        val actual = listaCanciones.getOrNull(MyMediaPlayer.currentIndex)
        if (actual != null && (!::cancionActual.isInitialized || actual.id != cancionActual.id)) {
            sincronizarConCancionActual()
            studioSound.attach(mediaPlayer.audioSessionId)
            vincularEspectroSiAplica()
        } else {
            visuales.invalidarEstadoPlayPausa()
            visuales.actualizarEstadoVisualPlayPausa()
            visuales.actualizarTextoVelocidad()
        }
    }

    // Abre el panel del estudio acústico ligado a la sesión de audio vigente
    private fun abrirEstudioAcustico() {
        studioSound.attach(mediaPlayer.audioSessionId)
        studioSheet?.dismiss()
        studioSheet = StudioSoundSheet(
            context = this,
            controller = studioSound,
            accentColor = MyMediaPlayer.currentAccentColor,
            currentSongProvider = {
                if (::cancionActual.isInitialized) cancionActual else MyMediaPlayer.currentSong()
            },
            onSettingsChanged = {
                visuales.actualizarEstadoBotonesModo()
                aiDjSheet?.actualizarContextoCabina()
            }
        ).also { it.show() }
    }

    private fun alternarModoEspectro() {
        binding.chipVisualizerMode.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (!preferirFftVivo || !spectrumCoordinator.isLive) {
            if (tienePermisoMicrofono()) {
                preferirFftVivo = true
                vincularEspectroSiAplica()
            } else {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        } else {
            preferirFftVivo = false
            desactivarEspectroVivo()
        }
    }

    private fun tienePermisoMicrofono(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun vincularEspectroSiAplica() {
        if (!preferirFftVivo || !MyMediaPlayer.isPrepared || !tienePermisoMicrofono()) {
            desactivarEspectroVivo()
            return
        }
        val activo = spectrumCoordinator.start(mediaPlayer.audioSessionId, true) { fft ->
            val energies = AudioSpectrumProcessor.analyzeFft(fft)
            handler.post {
                binding.waveformView.updateSpectrum(energies.bars)
                binding.auroraView.updateEnergies(energies.bass, energies.mid, energies.treble)
            }
        }
        binding.waveformView.setLiveMode(activo)
        binding.chipVisualizerMode.setText(if (activo) R.string.vis_mode_fft else R.string.vis_mode_wave)
        visuales.actualizarEstiloBotonesEstudio()
    }

    private fun desactivarEspectroVivo() {
        spectrumCoordinator.stop()
        binding.waveformView.setLiveMode(false)
        binding.chipVisualizerMode.setText(R.string.vis_mode_wave)
        visuales.actualizarEstiloBotonesEstudio()
    }

    // Abre letras sincronizadas con salto directo en la reproducción
    private fun abrirLetrasSincronizadas() {
        binding.chipLyrics.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val pista = if (::cancionActual.isInitialized) cancionActual else return
        val clave = if (pista.id != 0L) pista.id.toString() else pista.ruta
        val consulta = ConsultaMetadatosPista(
            claveCache = clave,
            titulo = pista.titulo,
            artista = pista.artista,
            duracionMs = if (pista.esRemota) 0L else (pista.duracion.toLongOrNull() ?: 0L),
            rutaLocal = if (pista.esRemota) "" else pista.ruta
        )
        lyricsSheet?.dismiss()
        lyricsSheet = VelvetLyricsSheet(
            context = this,
            consulta = consulta,
            accentColor = MyMediaPlayer.currentAccentColor,
            positionProvider = {
                try {
                    if (MyMediaPlayer.isPrepared) mediaPlayer.currentPosition.toLong() else 0L
                } catch (_: IllegalStateException) {
                    0L
                }
            },
            onSeekTo = { destinoMs ->
                if (MyMediaPlayer.isPrepared) {
                    try {
                        mediaPlayer.seekTo(destinoMs.toInt())
                        binding.seekbar.progress = destinoMs.toInt()
                        binding.tiempo.text = MyMediaPlayer.formatDuration(destinoMs)
                    } catch (_: IllegalStateException) {
                    }
                }
            }
        ).also { it.show() }
    }

    // Abre el panel conversacional de Velvet AI Studio en modo nube exclusivo (respaldo solo si el usuario lo activa)
    private fun abrirAsistenteDj() {
        val lector = voiceSpeaker ?: VelvetVoiceSpeaker(this) { atenuar ->
            establecerAtenuacionVoz(atenuar)
        }.also { voiceSpeaker = it }
        val prefsRemotas = PrefsConfigDjRemoto(this)
        val remoto = AdaptadorDjRemoto(configProvider = { prefsRemotas.load() })
        val hibrido = AdaptadorDjHibrido(
            local = AdaptadorDjLocal(),
            remoto = remoto,
            remotoActivo = { prefsRemotas.load().activo },
            permitirRespaldoLocal = { prefsRemotas.load().respaldoLocalPermitido }
        )
        val coordinador = CoordinadorAiDj(hibrido, ControlDjReproductor(anfitrionDj))
        aiDjSheet?.dismiss()
        aiDjSheet = VelvetAiDjSheet(
            context = this,
            coordinador = coordinador,
            snapshotProvider = { mensaje -> constructorConsultaDj.construirConsultaDj(mensaje) },
            voiceSpeaker = lector,
            accentColor = MyMediaPlayer.currentAccentColor,
            configStore = prefsRemotas,
            healthChecker = { url -> remoto.verificarSalud(url) },
            onMicRequested = { lanzarDictadoVoz() }
        ).also { it.show() }
    }

    private fun lanzarDictadoVoz() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
            putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.dj_voice_prompt))
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            aiDjSheet?.mostrarAviso(getString(R.string.dj_mic_unavailable))
        }
    }

    private fun establecerAtenuacionVoz(atenuar: Boolean) {
        MyMediaPlayer.establecerVozHablando(this, atenuar)
    }
}
