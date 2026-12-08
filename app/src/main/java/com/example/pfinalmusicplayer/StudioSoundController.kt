package com.example.pfinalmusicplayer

import java.text.Normalizer
import java.util.Locale

// Perfiles acústicos predefinidos del estudio con ganancias en milibelios para 5 bandas (graves → agudos)
enum class StudioPreset(val label: String, val gainsMb: List<Int>) {
    FLAT("Plano", listOf(0, 0, 0, 0, 0)),
    BASS("Bajos", listOf(700, 450, 0, 0, 150)),
    ROCK("Rock", listOf(500, 250, -150, 250, 500)),
    POP("Pop", listOf(-150, 200, 500, 200, -150)),
    VOCAL("Vocal", listOf(-200, -100, 400, 450, 150)),
    NIGHT("Nocturno", listOf(300, 150, -100, -300, -500)),
    CUSTOM("Personalizado", listOf(0, 0, 0, 0, 0));

    companion object {
        // Perfiles que el usuario puede elegir directamente (Personalizado surge al mover una banda)
        val selectable: List<StudioPreset> = entries.filter { it != CUSTOM }

        fun fromName(name: String?): StudioPreset = entries.firstOrNull { it.name == name } ?: FLAT
    }
}

// Ajustes acústicos inmutables: perfil, ganancia por banda (mB), refuerzo de graves y modo automático opcional
data class SoundSettings(
    val preset: StudioPreset = StudioPreset.FLAT,
    val bandGainsMb: List<Int> = StudioPreset.FLAT.gainsMb,
    val bassPercent: Int = 0,
    val autoGenreEnabled: Boolean = false,
    val autoGenreLabel: String = "",
    val autoGenreSummary: String = ""
) {
    companion object {
        const val BAND_COUNT = 5
    }
}

// Curva acústica calculada según la familia de género musical (60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz + graves)
data class CurvaGeneroAuto(
    val etiqueta: String,
    val gainsMb: List<Int>,
    val bassPercent: Int,
    val resumenBreve: String
)

// Motor puro de inferencia acústica por género con respaldo semántico en título y artista
object AutoGenreEqualizer {

    private data class ReglaGenero(
        val curva: CurvaGeneroAuto,
        val clavesGenero: List<String>,
        val clavesContexto: List<String>
    )

    private val GENEROS_GENERICOS = setOf(
        "", "en linea", "online", "desconocido", "unknown", "other", "otro", "music", "musica", "audio", "cc", "general"
    )

    private val REGLAS = listOf(
        ReglaGenero(
            curva = CurvaGeneroAuto(
                etiqueta = "Electrónica · Synth",
                gainsMb = listOf(550, 200, -150, 300, 500),
                bassPercent = 65,
                resumenBreve = "Subgraves firmes y brillo sintetizado"
            ),
            clavesGenero = listOf("synthwave", "synth", "electronic", "electronica", "edm", "house", "techno", "trance", "dance", "dubstep", "drum", "cyberpunk", "electro"),
            clavesContexto = listOf("synthwave", "synth", "neon", "cyber", "remix", "club mix", "electro", "techno", "house")
        ),
        ReglaGenero(
            curva = CurvaGeneroAuto(
                etiqueta = "Urbano · Hip-Hop",
                gainsMb = listOf(650, 350, -100, 200, 300),
                bassPercent = 75,
                resumenBreve = "Pegada profunda y voz presente"
            ),
            clavesGenero = listOf("hip-hop", "hip hop", "rap", "trap", "reggaeton", "urbano", "urban", "r&b", "rnb", "boom bap"),
            clavesContexto = listOf("trap", "freestyle", "cypher", "reggaeton", "hip hop")
        ),
        ReglaGenero(
            curva = CurvaGeneroAuto(
                etiqueta = "Metal · Potencia",
                gainsMb = listOf(550, 100, -250, 450, 550),
                bassPercent = 55,
                resumenBreve = "Doble bombo limpio y ataque afilado"
            ),
            clavesGenero = listOf("metal", "heavy", "hardcore", "punk", "thrash", "metalcore"),
            clavesContexto = listOf("metal", "hardcore", "punk")
        ),
        ReglaGenero(
            curva = CurvaGeneroAuto(
                etiqueta = "Rock · Indie",
                gainsMb = listOf(450, 200, -150, 350, 450),
                bassPercent = 45,
                resumenBreve = "Guitarras con presencia y batería viva"
            ),
            clavesGenero = listOf("rock", "indie", "alternative", "alternativo", "grunge", "post-rock", "garage", "britpop"),
            clavesContexto = listOf("rock", "indie", "riff", "anthem", "overdrive")
        ),
        ReglaGenero(
            curva = CurvaGeneroAuto(
                etiqueta = "Lo-Fi · Chill",
                gainsMb = listOf(400, 300, 50, -150, -250),
                bassPercent = 45,
                resumenBreve = "Textura cálida y agudos relajados"
            ),
            clavesGenero = listOf("lo-fi", "lofi", "chill", "ambient", "downtempo", "chillhop", "lounge", "relax", "study", "meditation"),
            clavesContexto = listOf("lofi", "lo-fi", "chill", "ambient", "drifting", "at ease", "quiet", "rain", "sleep", "dream", "breeze")
        ),
        ReglaGenero(
            curva = CurvaGeneroAuto(
                etiqueta = "Jazz · Soul",
                gainsMb = listOf(250, 200, 150, 250, 350),
                bassPercent = 30,
                resumenBreve = "Contrabajo natural y aire de sala"
            ),
            clavesGenero = listOf("jazz", "blues", "soul", "funk", "swing", "bebop", "fusion"),
            clavesContexto = listOf("jazz", "blues", "quartet", "trio", "sax", "funk", "soul", "groove")
        ),
        ReglaGenero(
            curva = CurvaGeneroAuto(
                etiqueta = "Clásica · Orquestal",
                gainsMb = listOf(200, 100, 0, 200, 400),
                bassPercent = 15,
                resumenBreve = "Escena amplia y dinámica natural"
            ),
            clavesGenero = listOf("classical", "clasica", "orchestra", "orquestal", "piano", "soundtrack", "score", "cinematic", "chamber", "opera", "baroque"),
            clavesContexto = listOf("piano", "nocturne", "sonata", "symphony", "orchestra", "concerto", "prelude", "adagio", "cinematic", "waltz", "cello", "violin")
        ),
        ReglaGenero(
            curva = CurvaGeneroAuto(
                etiqueta = "Acústico · Cálido",
                gainsMb = listOf(150, 250, 300, 250, 200),
                bassPercent = 25,
                resumenBreve = "Cuerdas orgánicas y cercanía vocal"
            ),
            clavesGenero = listOf("acoustic", "acustico", "folk", "country", "latin", "latino", "bossa", "salsa", "cumbia", "bolero", "trova", "flamenco", "regional", "world"),
            clavesContexto = listOf("acoustic", "acustico", "unplugged", "guitar", "folk", "bossa", "ukulele", "campirana")
        ),
        ReglaGenero(
            curva = CurvaGeneroAuto(
                etiqueta = "Pop · Brillante",
                gainsMb = listOf(300, 150, 250, 300, 350),
                bassPercent = 40,
                resumenBreve = "Voz al frente y brillo moderno"
            ),
            clavesGenero = listOf("pop", "k-pop", "j-pop", "disco", "synthpop", "electropop", "top"),
            clavesContexto = listOf("pop", "disco", "radio edit", "summer")
        ),
        ReglaGenero(
            curva = CurvaGeneroAuto(
                etiqueta = "Vocal · Nitidez",
                gainsMb = listOf(-150, -50, 400, 450, 200),
                bassPercent = 10,
                resumenBreve = "Claridad en la voz principal"
            ),
            clavesGenero = listOf("vocal", "acapella", "karaoke", "podcast", "spoken", "ballad", "balada", "choral"),
            clavesContexto = listOf("vocal", "acapella", "karaoke", "spoken", "ballad")
        )
    )

    private val CURVA_EQUILIBRIO = CurvaGeneroAuto(
        etiqueta = "Equilibrio Hi-Fi",
        gainsMb = listOf(200, 100, 50, 150, 250),
        bassPercent = 25,
        resumenBreve = "Balance cálido de estudio"
    )

    fun resolver(genero: String, titulo: String = "", artista: String = ""): CurvaGeneroAuto {
        val genNorm = normalizar(genero)
        if (genNorm !in GENEROS_GENERICOS) {
            REGLAS.firstOrNull { regla ->
                regla.clavesGenero.any { clave -> genNorm.contains(clave) }
            }?.let { return it.curva }
        }

        val contexto = normalizar("$genero $titulo $artista")
        if (contexto.isNotBlank()) {
            REGLAS.firstOrNull { regla ->
                regla.clavesContexto.any { clave -> contexto.contains(clave) }
            }?.let { return it.curva }
        }

        return CURVA_EQUILIBRIO
    }

    private fun normalizar(texto: String): String {
        val sinAcentos = Normalizer.normalize(texto, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return sinAcentos.lowercase(Locale.ROOT).trim()
    }
}

// Puerto hacia el motor de efectos nativo del dispositivo (permite probar la lógica sin Android)
interface AudioFxEngine {
    val levelRange: IntRange
    val bandCount: Int
    fun centerFrequencyHz(band: Int): Int
    fun setBandLevel(band: Int, levelMb: Int)
    fun setBassStrength(strength: Int)
    fun release()
}

// Puerto de persistencia de los ajustes acústicos entre canciones y aperturas del panel
interface SoundSettingsStore {
    fun load(): SoundSettings?
    fun save(settings: SoundSettings)
}

// Controlador del estudio acústico: mantiene un único motor ligado a la sesión de audio activa
class StudioSoundController(
    private val store: SoundSettingsStore,
    private val engineFactory: (sessionId: Int) -> AudioFxEngine
) {
    private var engine: AudioFxEngine? = null

    var activeSessionId: Int = NO_SESSION
        private set

    var settings: SoundSettings = store.load() ?: SoundSettings()
        private set

    val isAvailable: Boolean get() = engine != null

    // Rango de ganancia del dispositivo o uno estándar mientras no hay motor
    val levelRange: IntRange get() = engine?.levelRange?.takeIf { it.first < it.last } ?: DEFAULT_RANGE

    fun centerFrequencyHz(band: Int): Int {
        val current = engine
        if (current == null || band !in 0 until current.bandCount) return DEFAULT_FREQUENCIES_HZ[band]
        return try {
            current.centerFrequencyHz(band)
        } catch (_: Exception) {
            DEFAULT_FREQUENCIES_HZ[band]
        }
    }

    // Liga los efectos a la sesión de audio indicada; devuelve false si el dispositivo no los soporta
    fun attach(sessionId: Int): Boolean {
        if (sessionId == activeSessionId && engine != null) {
            applyAll()
            return isAvailable
        }
        releaseEngine()
        activeSessionId = sessionId
        engine = try {
            engineFactory(sessionId)
        } catch (_: Exception) {
            null
        }
        applyAll()
        return isAvailable
    }

    fun selectPreset(preset: StudioPreset) {
        update(
            settings.copy(
                preset = preset,
                bandGainsMb = preset.gainsMb,
                autoGenreEnabled = false,
                autoGenreLabel = "",
                autoGenreSummary = ""
            )
        )
    }

    fun setBandGain(band: Int, gainMb: Int) {
        if (band !in 0 until SoundSettings.BAND_COUNT) return
        val clamped = gainMb.coerceIn(levelRange)
        val gains = settings.bandGainsMb.mapIndexed { index, old -> if (index == band) clamped else old }
        update(
            settings.copy(
                preset = StudioPreset.CUSTOM,
                bandGainsMb = gains,
                autoGenreEnabled = false,
                autoGenreLabel = "",
                autoGenreSummary = ""
            )
        )
    }

    fun setCustomCurve(gainsMb: List<Int>) {
        if (gainsMb.isEmpty()) return
        val clamped = List(SoundSettings.BAND_COUNT) { idx ->
            (gainsMb.getOrNull(idx) ?: 0).coerceIn(levelRange)
        }
        update(
            settings.copy(
                preset = StudioPreset.CUSTOM,
                bandGainsMb = clamped,
                autoGenreEnabled = false,
                autoGenreLabel = "",
                autoGenreSummary = ""
            )
        )
    }

    fun setCustomCurveDb(gainsDb: List<Int>) {
        setCustomCurve(gainsDb.map { it.coerceIn(-12, 12) * 100 })
    }

    fun bandGainsDb(): List<Int> = settings.bandGainsMb.map { (it / 100).coerceIn(-12, 12) }

    fun setBassPercent(percent: Int) {
        update(settings.copy(bassPercent = percent.coerceIn(0, 100)))
    }

    // Activa o desactiva la ecualización automática por género; al activarla adapta la canción en curso
    fun setAutoGenreEnabled(
        enabled: Boolean,
        genero: String = "",
        titulo: String = "",
        artista: String = ""
    ) {
        if (!enabled) {
            update(
                settings.copy(
                    autoGenreEnabled = false,
                    autoGenreLabel = "",
                    autoGenreSummary = ""
                )
            )
            return
        }
        aplicarCurvaAuto(genero, titulo, artista)
    }

    // Recalcula la curva automática al iniciar una nueva canción solo si el usuario tiene activo el modo
    fun applyAutoGenreIfEnabled(
        genero: String,
        titulo: String = "",
        artista: String = ""
    ): Boolean {
        if (!settings.autoGenreEnabled) return false
        aplicarCurvaAuto(genero, titulo, artista)
        return true
    }

    private fun aplicarCurvaAuto(genero: String, titulo: String, artista: String) {
        val curva = AutoGenreEqualizer.resolver(genero, titulo, artista)
        val clamped = List(SoundSettings.BAND_COUNT) { idx ->
            (curva.gainsMb.getOrNull(idx) ?: 0).coerceIn(levelRange)
        }
        update(
            settings.copy(
                preset = StudioPreset.CUSTOM,
                bandGainsMb = clamped,
                bassPercent = curva.bassPercent.coerceIn(0, 100),
                autoGenreEnabled = true,
                autoGenreLabel = curva.etiqueta,
                autoGenreSummary = curva.resumenBreve
            )
        )
    }

    fun release() {
        releaseEngine()
        activeSessionId = NO_SESSION
    }

    private fun update(newSettings: SoundSettings) {
        settings = newSettings
        store.save(newSettings)
        applyAll()
    }

    // Envía bandas y graves al motor; si el motor falla se libera y queda no disponible
    private fun applyAll() {
        val current = engine ?: return
        try {
            val bands = minOf(current.bandCount, SoundSettings.BAND_COUNT)
            for (band in 0 until bands) {
                current.setBandLevel(band, settings.bandGainsMb[band].coerceIn(current.levelRange))
            }
            current.setBassStrength(settings.bassPercent.coerceIn(0, 100) * BASS_STEP)
        } catch (_: Exception) {
            releaseEngine()
        }
    }

    private fun releaseEngine() {
        try {
            engine?.release()
        } catch (_: Exception) {
        }
        engine = null
    }

    companion object {
        const val NO_SESSION = -1
        private const val BASS_STEP = 10
        val DEFAULT_RANGE = -1500..1500
        private val DEFAULT_FREQUENCIES_HZ = listOf(60, 230, 910, 3600, 14000)
    }
}
