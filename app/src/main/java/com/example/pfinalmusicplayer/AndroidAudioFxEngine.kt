package com.example.pfinalmusicplayer

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import androidx.core.content.edit

// Adaptador del motor nativo: Equalizer + BassBoost ligados al audioSessionId del MediaPlayer
class AndroidAudioFxEngine(sessionId: Int) : AudioFxEngine {

    private val equalizer = Equalizer(0, sessionId).apply { enabled = true }
    private val bassBoost: BassBoost? = try {
        BassBoost(0, sessionId).takeIf { it.strengthSupported }?.apply { enabled = true }
    } catch (_: Exception) {
        null
    }

    override val levelRange: IntRange = equalizer.bandLevelRange.let { it[0].toInt()..it[1].toInt() }
    override val bandCount: Int = equalizer.numberOfBands.toInt()

    // Android reporta la frecuencia central en milihertz
    override fun centerFrequencyHz(band: Int): Int = equalizer.getCenterFreq(band.toShort()) / 1000

    override fun setBandLevel(band: Int, levelMb: Int) {
        equalizer.setBandLevel(band.toShort(), levelMb.toShort())
    }

    override fun setBassStrength(strength: Int) {
        bassBoost?.setStrength(strength.toShort())
    }

    override fun release() {
        equalizer.release()
        bassBoost?.release()
    }
}

// Persistencia ligera de los ajustes acústicos en SharedPreferences
class PrefsSoundSettingsStore(context: Context) : SoundSettingsStore {

    private val prefs = context.applicationContext.getSharedPreferences("studio_sound", Context.MODE_PRIVATE)

    override fun load(): SoundSettings? {
        if (!prefs.contains(KEY_PRESET)) return null
        val gains = List(SoundSettings.BAND_COUNT) { band -> prefs.getInt("$KEY_BAND$band", 0) }
        return SoundSettings(
            preset = StudioPreset.fromName(prefs.getString(KEY_PRESET, null)),
            bandGainsMb = gains,
            bassPercent = prefs.getInt(KEY_BASS, 0),
            autoGenreEnabled = prefs.getBoolean(KEY_AUTO_GENRE, false),
            autoGenreLabel = prefs.getString(KEY_AUTO_LABEL, "").orEmpty(),
            autoGenreSummary = prefs.getString(KEY_AUTO_SUMMARY, "").orEmpty()
        )
    }

    override fun save(settings: SoundSettings) {
        prefs.edit {
            putString(KEY_PRESET, settings.preset.name)
            settings.bandGainsMb.forEachIndexed { band, gain -> putInt("$KEY_BAND$band", gain) }
            putInt(KEY_BASS, settings.bassPercent)
            putBoolean(KEY_AUTO_GENRE, settings.autoGenreEnabled)
            putString(KEY_AUTO_LABEL, settings.autoGenreLabel)
            putString(KEY_AUTO_SUMMARY, settings.autoGenreSummary)
        }
    }

    private companion object {
        const val KEY_PRESET = "preset"
        const val KEY_BAND = "band_"
        const val KEY_BASS = "bass"
        const val KEY_AUTO_GENRE = "auto_genre_enabled"
        const val KEY_AUTO_LABEL = "auto_genre_label"
        const val KEY_AUTO_SUMMARY = "auto_genre_summary"
    }
}
