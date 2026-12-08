package com.example.pfinalmusicplayer.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.pfinalmusicplayer.AlbumArtHelper
import com.example.pfinalmusicplayer.MusicPlayerActivity
import com.example.pfinalmusicplayer.MyMediaPlayer
import com.example.pfinalmusicplayer.R

// Servicio en primer plano que publica MediaSession y controles en notificación / pantalla de bloqueo
class MusicPlaybackService : Service() {

    private lateinit var mediaSession: MediaSession

    private val commandHandler = object : PlaybackCommandHandler {
        override fun play() = MyMediaPlayer.resume(applicationContext)
        override fun pause() = MyMediaPlayer.pause(applicationContext)
        override fun next() = MyMediaPlayer.skipNext(applicationContext)
        override fun previous() = MyMediaPlayer.skipPrevious(applicationContext)
        override fun stop() = MyMediaPlayer.pause(applicationContext)
        override fun seekTo(positionMs: Long) = MyMediaPlayer.seekTo(applicationContext, positionMs)
    }

    override fun onCreate() {
        super.onCreate()
        crearCanalNotificacion()
        mediaSession = MediaSession(this, "VelvetVinylSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    MediaCommandDispatcher.dispatch(MediaAction.PLAY_PAUSE, false, commandHandler)
                }

                override fun onPause() {
                    MediaCommandDispatcher.dispatch(MediaAction.PLAY_PAUSE, true, commandHandler)
                }

                override fun onSkipToNext() {
                    MediaCommandDispatcher.dispatch(MediaAction.NEXT, true, commandHandler)
                }

                override fun onSkipToPrevious() {
                    MediaCommandDispatcher.dispatch(MediaAction.PREVIOUS, true, commandHandler)
                }

                override fun onStop() {
                    AtencionArranqueServicio.atender(MediaAction.STOP, ::construirSnapshotActual, servicioPrimerPlano)
                }

                override fun onSeekTo(pos: Long) {
                    MediaCommandDispatcher.dispatchSeek(pos, commandHandler)
                }
            })
            isActive = true
        }
    }

    // Adaptador Android del contrato de primer plano; el orden de llamadas vive en AtencionArranqueServicio
    private val servicioPrimerPlano = object : ServicioPrimerPlano {
        override fun publicarEnPrimerPlano(snapshot: PlaybackSnapshot?) {
            val notificacion = if (snapshot != null) {
                actualizarMediaSession(snapshot)
                construirNotificacion(snapshot)
            } else {
                construirNotificacionMinima()
            }
            val iniciado = SafeServiceStarter.runSafe {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID, notificacion, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                } else {
                    startForeground(NOTIF_ID, notificacion)
                }
            }
            if (!iniciado) {
                stopSelf()
            }
        }

        override fun detenerServicio() = detenerSoloServicio()

        override fun despachar(accion: MediaAction) {
            MediaCommandDispatcher.dispatch(accion, estaReproduciendo(), commandHandler)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AtencionArranqueServicio.atender(
            accion = accionDesdeIntent(intent?.action),
            snapshot = ::construirSnapshotActual,
            servicio = servicioPrimerPlano
        )
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        mediaSession.isActive = false
        mediaSession.release()
    }

    // Traduce la acción del PendingIntent de la notificación; sin acción es una sincronización
    private fun accionDesdeIntent(accion: String?): MediaAction? = when (accion) {
        ACTION_STOP -> MediaAction.STOP
        ACTION_PLAY_PAUSE -> MediaAction.PLAY_PAUSE
        ACTION_NEXT -> MediaAction.NEXT
        ACTION_PREV -> MediaAction.PREVIOUS
        else -> null
    }

    private fun detenerSoloServicio() {
        SafeServiceStarter.runSafe { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun estaReproduciendo(): Boolean = try {
        MyMediaPlayer.isPrepared && MyMediaPlayer.getInstance().isPlaying
    } catch (_: IllegalStateException) {
        false
    }

    private fun construirSnapshotActual(): PlaybackSnapshot? {
        val song = MyMediaPlayer.currentSong() ?: return null
        val player = MyMediaPlayer.getInstance()
        val pos = try {
            if (MyMediaPlayer.isPrepared) player.currentPosition.toLong() else 0L
        } catch (_: IllegalStateException) {
            0L
        }
        val dur = try {
            if (MyMediaPlayer.isPrepared) player.duration.toLong() else song.duracion.toLongOrNull() ?: 0L
        } catch (_: IllegalStateException) {
            song.duracion.toLongOrNull() ?: 0L
        }
        return PlaybackStateReducer.buildSnapshot(
            title = song.titulo,
            artist = song.artista,
            totalCount = MyMediaPlayer.songList.size,
            positionMs = pos,
            durationMs = dur,
            speed = MyMediaPlayer.playbackSpeed,
            isPlaying = estaReproduciendo()
        )
    }

    private fun actualizarMediaSession(snapshot: PlaybackSnapshot) {
        val song = MyMediaPlayer.currentSong()
        val cover = song?.let { AlbumArtHelper.peekCachedBitmap(it.id) }
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, snapshot.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, snapshot.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, snapshot.durationMs)
            .apply {
                if (cover != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
            }
            .build()
        mediaSession.setMetadata(meta)

        val stateCode = if (snapshot.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val state = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or
                    PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SEEK_TO or
                    PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_STOP
            )
            .setState(stateCode, snapshot.positionMs, snapshot.speed)
            .build()
        mediaSession.setPlaybackState(state)
    }

    private fun construirNotificacion(snapshot: PlaybackSnapshot): Notification {
        val openIntent = Intent(this, MusicPlayerActivity::class.java).apply {
            putExtra("RESUMIR", true)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevAction = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, R.drawable.skip_previous_24),
            getString(R.string.notif_prev),
            actionPendingIntent(ACTION_PREV, 1)
        ).build()

        val playIcon = if (snapshot.isPlaying) R.drawable.ic_pause_filled else R.drawable.ic_play_filled
        val playLabel = getString(if (snapshot.isPlaying) R.string.notif_pause else R.string.notif_play)
        val playPauseAction = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, playIcon),
            playLabel,
            actionPendingIntent(ACTION_PLAY_PAUSE, 2)
        ).build()

        val nextAction = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, R.drawable.skip_next_24),
            getString(R.string.notif_next),
            actionPendingIntent(ACTION_NEXT, 3)
        ).build()

        val stopAction = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_close),
            getString(R.string.notif_stop),
            actionPendingIntent(ACTION_STOP, 4)
        ).build()

        val builder = nuevoBuilder()

        builder
            .setSmallIcon(R.drawable.ic_baseline_music_note_24)
            .setContentTitle(snapshot.title)
            .setContentText(snapshot.artist)
            .setContentIntent(contentPending)
            .setOnlyAlertOnce(true)
            .setOngoing(snapshot.isPlaying)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .addAction(stopAction)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )

        MyMediaPlayer.currentSong()?.let { song ->
            AlbumArtHelper.peekCachedBitmap(song.id)?.let { bmp -> builder.setLargeIcon(bmp) }
        }

        return builder.build()
    }

    // Notificación mínima que cumple el primer plano cuando ya no hay pista que mostrar
    private fun construirNotificacionMinima(): Notification = nuevoBuilder()
        .setSmallIcon(R.drawable.ic_baseline_music_note_24)
        .setContentTitle(getString(R.string.notif_sin_pista))
        .setOnlyAlertOnce(true)
        .build()

    private fun nuevoBuilder(): Notification.Builder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

    private fun actionPendingIntent(action: String, code: Int): PendingIntent {
        val intent = Intent(this, MusicPlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun crearCanalNotificacion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "velvet_playback"
        private const val NOTIF_ID = 4102
        const val ACTION_PLAY_PAUSE = "com.example.pfinalmusicplayer.action.PLAY_PAUSE"
        const val ACTION_NEXT = "com.example.pfinalmusicplayer.action.NEXT"
        const val ACTION_PREV = "com.example.pfinalmusicplayer.action.PREV"
        const val ACTION_STOP = "com.example.pfinalmusicplayer.action.STOP"

        // Sincroniza la notificación sin fallar si Android restringe el inicio en segundo plano
        fun sync(context: Context) {
            if (MyMediaPlayer.currentSong() == null) return
            val appContext = context.applicationContext
            SafeServiceStarter.runSafe {
                ContextCompat.startForegroundService(appContext, Intent(appContext, MusicPlaybackService::class.java))
            }
        }
    }
}
