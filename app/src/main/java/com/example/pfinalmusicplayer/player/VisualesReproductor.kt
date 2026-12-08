package com.example.pfinalmusicplayer.player

import androidx.core.content.ContextCompat
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.HapticFeedbackConstants
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.example.pfinalmusicplayer.collection.ProveedorColeccionMusical
import com.example.pfinalmusicplayer.AlbumArtHelper
import com.example.pfinalmusicplayer.AudioModel
import com.example.pfinalmusicplayer.MyMediaPlayer
import com.example.pfinalmusicplayer.R
import com.example.pfinalmusicplayer.StudioPreset
import com.example.pfinalmusicplayer.StudioSoundController
import com.example.pfinalmusicplayer.databinding.ActivityMusicPlayerBinding

// Agrupa la paleta, las capas ambientales y las animaciones de la pantalla.
internal class VisualesReproductor(
    private val contexto: Context,
    private val binding: ActivityMusicPlayerBinding,
    private val mediaPlayer: android.media.MediaPlayer,
    private val studioSound: () -> StudioSoundController,
    private val cancionActual: () -> AudioModel,
    private val cancionActualInicializada: () -> Boolean,
    private val espectroVivo: () -> Boolean
) {
    private val resources get() = contexto.resources
    private var lastPlayingUiState: Boolean? = null
    private var currentBgTopColor: Int = 0xFF1A2A24.toInt()
    private var bgAnimator: ValueAnimator? = null
    private var vinylAnimator: ObjectAnimator? = null
    private val ambientBlurEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    // Fuerza la siguiente sincronización visual al volver a la pantalla.
    fun invalidarEstadoPlayPausa() { lastPlayingUiState = null }

    // Pausa el giro al abandonar la pantalla.
    fun pausarVinilo() { vinylAnimator?.pause() }

    // Cancela los animadores al destruir la pantalla en el orden original.
    fun cancelarAnimaciones() {
        bgAnimator?.cancel()
        vinylAnimator?.cancel()
    }

    // Actualiza icono play/pausa, morfología del botón, respiración de carátula y visualizador
    fun actualizarEstadoVisualPlayPausa() {
        val reproduciendo = try {
            MyMediaPlayer.isPrepared && mediaPlayer.isPlaying
        } catch (_: IllegalStateException) {
            false
        }

        if (lastPlayingUiState == reproduciendo) return
        lastPlayingUiState = reproduciendo

        actualizarEstadoPlayPausa(reproduciendo)
    }

    // Actualiza las formas y animaciones según la reproducción.
    private fun actualizarEstadoPlayPausa(reproduciendo: Boolean) {
        binding.playpausa.setImageResource(
            if (reproduciendo) R.drawable.ic_pause_filled else R.drawable.ic_play_filled
        )
        binding.waveformView.setPlaying(reproduciendo)
        binding.auroraView.setPlaying(reproduciendo)

        val density = resources.displayMetrics.density
        val playCardHeight = binding.playPauseCard.layoutParams.height.takeIf { it > 0 }?.toFloat()
            ?: binding.playPauseCard.height.takeIf { it > 0 }?.toFloat()
            ?: (68f * density)
        binding.playPauseCard.radius = if (reproduciendo) (playCardHeight / 2f) else (playCardHeight * 0.295f)

        val cardWidth = binding.coverCard.layoutParams.width.takeIf { it > 0 }?.toFloat()
            ?: binding.coverCard.width.takeIf { it > 0 }?.toFloat()
            ?: (236f * density)
        val targetScale = if (reproduciendo) 1.0f else 0.94f
        val targetCoverX = if (reproduciendo) -(cardWidth * 0.135f) else 0f
        val targetVinylX = if (reproduciendo) (cardWidth * 0.28f) else (cardWidth * 0.068f)
        val targetElevation = (if (reproduciendo) 18f else 6f) * density
        val moveDuration = if (reduceMotionEnabled()) 0L else 340L

        binding.coverCard.animate()
            .translationX(targetCoverX)
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(moveDuration)
            .start()
        binding.coverCard.cardElevation = targetElevation

        binding.vinylDisc.animate()
            .translationX(targetVinylX)
            .setDuration(moveDuration)
            .start()

        if (reproduciendo && !reduceMotionEnabled()) {
            vinylAnimator?.let { anim ->
                if (anim.isPaused) {
                    anim.resume()
                } else if (!anim.isStarted) {
                    anim.start()
                }
            }
        } else {
            vinylAnimator?.pause()
        }
    }

    // Prepara la rotación continua del disco si las animaciones están habilitadas.
    fun configurarAnimadorVinilo() {
        if (reduceMotionEnabled()) return
        vinylAnimator = ObjectAnimator.ofFloat(binding.vinylDisc, View.ROTATION, 0f, 360f).apply {
            duration = 14000L
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
        }
    }

    // Consulta la escala de animación del sistema con el respaldo original.
    private fun reduceMotionEnabled(): Boolean {
        return try {
            Settings.Global.getFloat(
                contexto.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }

    // Aplica los colores de la portada al fondo y a los controles.
    fun aplicarPaletaDinamica(accent: Int, ambient: Int) {
        MyMediaPlayer.currentAccentColor = accent
        MyMediaPlayer.currentAmbientColor = ambient

        aplicarGradienteFondo(ambient, animado = true)
        binding.playPauseCard.setCardBackgroundColor(accent)
        binding.btnAiDj.setColorFilter(accent)
        binding.vinylDisc.setLabelColor(accent)
        binding.waveformView.setAccentColor(accent)
        binding.auroraView.setAccentColor(accent)
        binding.seekbar.progressTintList = ColorStateList.valueOf(accent)

        val thumbSize = (16f * resources.displayMetrics.density).toInt()
        val strokePx = (2f * resources.displayMetrics.density).toInt().coerceAtLeast(2)
        binding.seekbar.thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(thumbSize, thumbSize)
            setColor(0xFFF8FAFC.toInt())
            setStroke(strokePx, accent)
        }

        actualizarEstadoBotonesModo()
    }

    // Actualiza el fondo directamente o interpola sus colores durante 450 ms.
    fun aplicarGradienteFondo(targetTopColor: Int, animado: Boolean) {
        if (!animado) {
            currentBgTopColor = targetTopColor
            binding.main.background = crearGradienteFondo(targetTopColor)
            return
        }

        bgAnimator?.cancel()
        bgAnimator = ValueAnimator.ofArgb(currentBgTopColor, targetTopColor).apply {
            duration = 450L
            addUpdateListener { anim ->
                val color = anim.animatedValue as Int
                currentBgTopColor = color
                binding.main.background = crearGradienteFondo(color)
            }
            start()
        }
    }

    // Con desenfoque activo el gradiente se vuelve translúcido y actúa como velo de contraste
    private fun crearGradienteFondo(topColor: Int): GradientDrawable {
        val bottomColor = 0xFF0D0E1A.toInt()
        val colors = if (ambientBlurEnabled) {
            intArrayOf(
                ColorUtils.setAlphaComponent(topColor, 0x99),
                ColorUtils.setAlphaComponent(bottomColor, 0xB3),
                ColorUtils.setAlphaComponent(bottomColor, 0xF2)
            )
        } else {
            intArrayOf(topColor, bottomColor)
        }
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors)
    }

    // Activa la capa de carátula desenfocada y oscurecida por GPU en Android 12+
    fun configurarCapaAmbiental() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val radius = 48f * resources.displayMetrics.density
        val blur = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        val dim = RenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(ColorMatrix().apply { setScale(0.72f, 0.72f, 0.72f, 1f) })
        )
        binding.ambientCover.setRenderEffect(RenderEffect.createChainEffect(dim, blur))
        binding.ambientCover.visibility = View.VISIBLE
    }

    // Copia la portada actual a la capa ambiental con un fundido suave
    fun actualizarCapaAmbiental() {
        if (!ambientBlurEnabled) return
        val portada = binding.icono.drawable?.constantState?.newDrawable(resources)?.mutate() ?: return
        binding.ambientCover.setImageDrawable(portada)
        binding.ambientCover.alpha = 0.25f
        binding.ambientCover.animate()
            .alpha(AMBIENT_ALPHA)
            .setDuration(if (reduceMotionEnabled()) 0L else 600L)
            .start()
    }

    // Refleja los modos de reproducción y el estado del estudio acústico.
    fun actualizarEstadoBotonesModo() {
        val activeColor = MyMediaPlayer.currentAccentColor
        val inactiveColor = ContextCompat.getColor(contexto, R.color.velvet_text_muted)

        binding.btnRepeat.setColorFilter(if (MyMediaPlayer.isRepeat) activeColor else inactiveColor)
        binding.dotRepeat.backgroundTintList = ColorStateList.valueOf(activeColor)
        binding.dotRepeat.visibility = if (MyMediaPlayer.isRepeat) View.VISIBLE else View.INVISIBLE

        binding.btnShuffle.setColorFilter(if (MyMediaPlayer.isShuffle) activeColor else inactiveColor)
        binding.dotShuffle.backgroundTintList = ColorStateList.valueOf(activeColor)
        binding.dotShuffle.visibility = if (MyMediaPlayer.isShuffle) View.VISIBLE else View.INVISIBLE

        val eqActivo = studioSound().settings.autoGenreEnabled ||
            studioSound().settings.preset != StudioPreset.FLAT ||
            studioSound().settings.bassPercent > 0
        binding.btnStudio.setColorFilter(if (eqActivo) activeColor else ContextCompat.getColor(contexto, R.color.velvet_text_dim))
        actualizarEstiloBotonesEstudio()
    }

    // Actualiza los accesos al espectro, las letras y la carátula.
    fun actualizarEstiloBotonesEstudio() {
        val accent = MyMediaPlayer.currentAccentColor
        val tieneCustomArt = cancionActualInicializada() &&
            AlbumArtHelper.hasCustomCover(contexto, cancionActual())

        aplicarEstiloBotonEstudio(binding.chipVisualizerMode, espectroVivo(), accent)
        aplicarEstiloBotonEstudio(binding.chipLyrics, false, accent)
        aplicarEstiloBotonEstudio(binding.chipFetchArt, tieneCustomArt, accent)
    }

    // Conserva los tintes y bordes del botón según su estado.
    private fun aplicarEstiloBotonEstudio(
        boton: com.google.android.material.button.MaterialButton,
        activo: Boolean,
        accent: Int
    ) {
        if (activo) {
            boton.backgroundTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 0x38))
            boton.strokeColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 0xCC))
            boton.iconTint = ColorStateList.valueOf(accent)
            boton.setTextColor(ContextCompat.getColor(contexto, R.color.velvet_text))
        } else {
            boton.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(contexto, R.color.velvet_surface_active))
            boton.strokeColor = ColorStateList.valueOf(ContextCompat.getColor(contexto, R.color.velvet_stroke_strong))
            boton.iconTint = ColorStateList.valueOf(
                ColorUtils.blendARGB(ContextCompat.getColor(contexto, R.color.velvet_text_dim), accent, 0.42f)
            )
            boton.setTextColor(ContextCompat.getColor(contexto, R.color.velvet_text_dim))
        }
    }

    // Muestra la velocidad con el formato vigente.
    fun actualizarTextoVelocidad() {
        val speed = MyMediaPlayer.playbackSpeed
        val formatted = if (speed == 1.0f || speed == 1.5f) "${speed}x" else "${speed}x"
        binding.btnSpeed.text = formatted
    }

    // Aplica la respuesta háptica y los resortes de escala al control.
    fun animarResorte(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        view.scaleX = 0.86f
        view.scaleY = 0.86f

        val springX = SpringAnimation(view, DynamicAnimation.SCALE_X, 1f).apply {
            spring = SpringForce(1f).apply {
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
                stiffness = SpringForce.STIFFNESS_MEDIUM
            }
        }
        val springY = SpringAnimation(view, DynamicAnimation.SCALE_Y, 1f).apply {
            spring = SpringForce(1f).apply {
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
                stiffness = SpringForce.STIFFNESS_MEDIUM
            }
        }
        springX.start()
        springY.start()
    }

    // Refleja el favorito actual sin modificar la colección.
    fun actualizarBotonFavorito() {
        if (!cancionActualInicializada()) return
        val esFav = ProveedorColeccionMusical.obtener(contexto).esFavorita(cancionActual())
        binding.btnFavoriteTrack.setImageResource(
            if (esFav) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline
        )
    }

    private companion object {
        const val AMBIENT_ALPHA = 0.85f
    }
}
