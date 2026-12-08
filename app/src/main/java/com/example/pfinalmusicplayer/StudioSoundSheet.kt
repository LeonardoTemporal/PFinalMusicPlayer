package com.example.pfinalmusicplayer

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import androidx.core.graphics.ColorUtils
import com.example.pfinalmusicplayer.databinding.ItemEqBandBinding
import com.example.pfinalmusicplayer.databinding.SheetStudioSoundBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.slider.Slider
import java.util.Locale

// Panel inferior del estudio acústico: ecualización automática por género, perfiles, 5 bandas y graves
class StudioSoundSheet(
    private val context: Context,
    private val controller: StudioSoundController,
    private val accentColor: Int,
    private val currentSongProvider: () -> AudioModel? = { MyMediaPlayer.currentSong() },
    private val onSettingsChanged: (() -> Unit)? = null
) {
    private val binding = SheetStudioSoundBinding.inflate(LayoutInflater.from(context))
    private val dialog = BottomSheetDialog(context, R.style.ThemeOverlay_PFinalMusicPlayer_BottomSheetDialog).apply {
        setContentView(binding.root)
        if (context.resources.configuration.screenWidthDp >= 600) {
            behavior.maxWidth = (620 * context.resources.displayMetrics.density).toInt()
        }
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }
    private val bandRows = mutableListOf<ItemEqBandBinding>()
    private val presetChips = mutableMapOf<StudioPreset, Chip>()
    private var sincronizandoUi = false

    init {
        configurarAutoEq()
        construirPerfiles()
        construirBandas()
        configurarGraves()
        aplicarDisponibilidad()
        sincronizarConAjustes()
    }

    fun show() = dialog.show()

    fun dismiss() = dialog.dismiss()

    private fun configurarAutoEq() {
        binding.ivAutoEqIcon.setColorFilter(accentColor)
        val thumbStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accentColor, context.getColor(R.color.studio_text_secondary))
        )
        val trackStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(
                ColorUtils.setAlphaComponent(accentColor, 0x55),
                context.getColor(R.color.studio_stroke)
            )
        )
        binding.switchAutoEq.thumbTintList = thumbStates
        binding.switchAutoEq.trackTintList = trackStates

        binding.switchAutoEq.setOnCheckedChangeListener { _, isChecked ->
            if (sincronizandoUi) return@setOnCheckedChangeListener
            val actual = currentSongProvider()
            controller.setAutoGenreEnabled(
                enabled = isChecked,
                genero = actual?.genero.orEmpty(),
                titulo = actual?.titulo.orEmpty(),
                artista = actual?.artista.orEmpty()
            )
            sincronizarConAjustes()
        }

        binding.cardAutoEq.setOnClickListener {
            if (!binding.switchAutoEq.isEnabled) return@setOnClickListener
            binding.switchAutoEq.isChecked = !binding.switchAutoEq.isChecked
        }
    }

    // Crea un chip por perfil con el acento dinámico de la portada
    private fun construirPerfiles() {
        val chipColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(ColorUtils.setAlphaComponent(accentColor, 0x55), context.getColor(R.color.studio_surface_elevated))
        )
        StudioPreset.selectable.forEach { preset ->
            val chip = Chip(context).apply {
                text = preset.label
                isCheckable = true
                isCheckedIconVisible = false
                chipBackgroundColor = chipColors
                chipStrokeColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accentColor, 0x99))
                chipStrokeWidth = resources.displayMetrics.density
                setTextColor(context.getColor(R.color.studio_text_primary))
                setOnClickListener {
                    controller.selectPreset(preset)
                    sincronizarConAjustes()
                }
            }
            presetChips[preset] = chip
            binding.chipPresets.addView(chip)
        }
    }

    // Infla una fila por banda con su frecuencia central real y el rango de ganancia del dispositivo
    private fun construirBandas() {
        val range = controller.levelRange
        repeat(SoundSettings.BAND_COUNT) { band ->
            val row = ItemEqBandBinding.inflate(LayoutInflater.from(context), binding.bandContainer, true)
            row.tvBandFreq.text = formatearFrecuencia(controller.centerFrequencyHz(band))
            row.sliderBand.valueFrom = range.first.toFloat()
            row.sliderBand.valueTo = range.last.toFloat()
            row.sliderBand.value = 0f.coerceIn(range.first.toFloat(), range.last.toFloat())
            row.sliderBand.contentDescription = row.tvBandFreq.text
            pintarSlider(row.sliderBand)
            row.sliderBand.setLabelFormatter { formatearDecibeles(it.toInt()) }
            row.sliderBand.addOnChangeListener { _, value, fromUser ->
                row.tvBandValue.text = formatearDecibeles(value.toInt())
                if (fromUser && !sincronizandoUi) {
                    controller.setBandGain(band, value.toInt())
                    sincronizarEstadoAutoYPerfil()
                }
            }
            bandRows += row
        }
    }

    private fun configurarGraves() {
        pintarSlider(binding.sliderBass)
        binding.sliderBass.setLabelFormatter { String.format(Locale.US, "%d %%", it.toInt()) }
        binding.sliderBass.addOnChangeListener { _, value, fromUser ->
            binding.tvBassValue.text = String.format(Locale.US, "%d %%", value.toInt())
            if (fromUser && !sincronizandoUi) {
                controller.setBassPercent(value.toInt())
                onSettingsChanged?.invoke()
            }
        }
    }

    // Si el motor de efectos no está disponible se avisa y se bloquean los controles
    private fun aplicarDisponibilidad() {
        val disponible = controller.isAvailable
        binding.tvFxStatus.visibility = if (disponible) View.GONE else View.VISIBLE
        binding.switchAutoEq.isEnabled = disponible
        binding.cardAutoEq.isEnabled = disponible
        presetChips.values.forEach { it.isEnabled = disponible }
        bandRows.forEach { it.sliderBand.isEnabled = disponible }
        binding.sliderBass.isEnabled = disponible
        val alpha = if (disponible) 1f else 0.45f
        binding.cardAutoEq.alpha = alpha
        binding.chipPresets.alpha = alpha
        binding.bandContainer.alpha = alpha
        binding.sliderBass.alpha = alpha
    }

    // Refleja en la interfaz el modo automático, el perfil, las bandas y los graves guardados
    private fun sincronizarConAjustes() {
        sincronizandoUi = true
        try {
            val settings = controller.settings
            sincronizarEstadoAutoYPerfil()
            bandRows.forEachIndexed { band, row ->
                val slider = row.sliderBand
                val value = settings.bandGainsMb[band].coerceIn(slider.valueFrom.toInt(), slider.valueTo.toInt())
                slider.value = value.toFloat()
                row.tvBandValue.text = formatearDecibeles(value)
            }
            binding.sliderBass.value = settings.bassPercent.coerceIn(0, 100).toFloat()
            binding.tvBassValue.text = String.format(Locale.US, "%d %%", settings.bassPercent)
        } finally {
            sincronizandoUi = false
        }
    }

    private fun sincronizarEstadoAutoYPerfil() {
        val settings = controller.settings
        val prevGuard = sincronizandoUi
        sincronizandoUi = true
        try {
            binding.switchAutoEq.isChecked = settings.autoGenreEnabled
        } finally {
            sincronizandoUi = prevGuard
        }

        if (settings.autoGenreEnabled) {
            val etiqueta = settings.autoGenreLabel.ifBlank { "Equilibrio Hi-Fi" }
            val resumen = settings.autoGenreSummary.ifBlank { "Adaptado a tu pista" }
            binding.tvAutoEqStatus.text = context.getString(
                R.string.studio_auto_eq_subtitle_on_fmt,
                etiqueta,
                resumen
            )
            binding.tvAutoEqStatus.setTextColor(accentColor)
            binding.cardAutoEq.strokeColor = ColorUtils.setAlphaComponent(accentColor, 0xAA)
        } else {
            binding.tvAutoEqStatus.setText(R.string.studio_auto_eq_subtitle_off)
            binding.tvAutoEqStatus.setTextColor(context.getColor(R.color.studio_text_secondary))
            binding.cardAutoEq.strokeColor = context.getColor(R.color.studio_stroke)
        }
        marcarPerfil(settings.preset)
        onSettingsChanged?.invoke()
    }

    private fun marcarPerfil(preset: StudioPreset) {
        presetChips.forEach { (key, chip) -> chip.isChecked = key == preset }
    }

    private fun pintarSlider(slider: Slider) {
        val accent = ColorStateList.valueOf(accentColor)
        slider.trackActiveTintList = accent
        slider.thumbTintList = accent
        slider.haloTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(accentColor, 0x33))
        slider.trackInactiveTintList = ColorStateList.valueOf(context.getColor(R.color.studio_stroke))
    }

    private fun formatearFrecuencia(hz: Int): String =
        if (hz >= 1000) String.format(Locale.US, "%.1f kHz", hz / 1000f).replace(".0 ", " ") else "$hz Hz"

    private fun formatearDecibeles(mb: Int): String = String.format(Locale.US, "%+.1f dB", mb / 100f)
}
