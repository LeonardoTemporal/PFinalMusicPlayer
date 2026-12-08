package com.example.pfinalmusicplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Pruebas del controlador de ecualización y estudio acústico: cada prueba lleva el ID del requisito que demuestra
class StudioSoundControllerTest {

    // Motor de efectos falso que registra lo que el controlador le aplica
    private class FakeEngine(
        val sessionId: Int,
        override val levelRange: IntRange = -1500..1500,
        override val bandCount: Int = 5
    ) : AudioFxEngine {
        val levels = IntArray(bandCount)
        var appliedBassStrength = -1
        var released = false

        override fun centerFrequencyHz(band: Int): Int = listOf(60, 230, 910, 3600, 14000)[band]
        override fun setBandLevel(band: Int, levelMb: Int) { levels[band] = levelMb }
        override fun setBassStrength(strength: Int) { appliedBassStrength = strength }
        override fun release() { released = true }
    }

    private class MemoryStore(var saved: SoundSettings? = null) : SoundSettingsStore {
        override fun load(): SoundSettings? = saved
        override fun save(settings: SoundSettings) { saved = settings }
    }

    private fun controller(
        store: SoundSettingsStore = MemoryStore(),
        range: IntRange = -1500..1500,
        created: MutableList<FakeEngine> = mutableListOf()
    ) = StudioSoundController(store) { session ->
        FakeEngine(session, range).also { created += it }
    }

    // EQ-1
    @Test
    fun eq1_effectsStayBoundToExactlyOneActiveAudioSession() {
        val created = mutableListOf<FakeEngine>()
        val ctrl = controller(created = created)

        ctrl.attach(7)
        ctrl.attach(7)
        assertEquals("Reconectar la misma sesión no crea un segundo motor", 1, created.size)

        ctrl.attach(9)
        assertEquals(2, created.size)
        assertTrue("La sesión anterior se libera al cambiar de sesión", created[0].released)
        assertFalse(created[1].released)
        assertEquals(9, ctrl.activeSessionId)
    }

    // EQ-2
    @Test
    fun eq2_presetAppliesItsGainsToTheActiveSession() {
        val created = mutableListOf<FakeEngine>()
        val ctrl = controller(created = created)
        ctrl.attach(3)

        ctrl.selectPreset(StudioPreset.ROCK)

        assertEquals(StudioPreset.ROCK.gainsMb, created[0].levels.toList())
        assertEquals(StudioPreset.ROCK, ctrl.settings.preset)
    }

    // EQ-2
    @Test
    fun eq2_bandGainsAreClampedToTheDeviceRange() {
        val created = mutableListOf<FakeEngine>()
        val ctrl = controller(created = created)
        ctrl.attach(3)

        ctrl.setBandGain(2, 2000)
        ctrl.setBandGain(0, -3000)

        assertEquals(1500, created[0].levels[2])
        assertEquals(-1500, created[0].levels[0])
        assertEquals(StudioPreset.CUSTOM, ctrl.settings.preset)
    }

    // EQ-2
    @Test
    fun eq2_presetGainsAreClampedOnNarrowDevices() {
        val created = mutableListOf<FakeEngine>()
        val ctrl = controller(range = -300..300, created = created)
        ctrl.attach(3)

        ctrl.selectPreset(StudioPreset.BASS)

        assertTrue(created[0].levels.all { it in -300..300 })
        assertEquals(300, created[0].levels[0])
    }

    // EQ-3
    @Test
    fun eq3_bassPercentMapsProportionallyToStrength() {
        val created = mutableListOf<FakeEngine>()
        val ctrl = controller(created = created)
        ctrl.attach(3)

        ctrl.setBassPercent(0)
        assertEquals(0, created[0].appliedBassStrength)
        ctrl.setBassPercent(45)
        assertEquals(450, created[0].appliedBassStrength)
        ctrl.setBassPercent(100)
        assertEquals(1000, created[0].appliedBassStrength)
        ctrl.setBassPercent(180)
        assertEquals(1000, created[0].appliedBassStrength)
    }

    // EQ-3
    @Test
    fun eq3_settingsSurviveTrackChangeAndPanelReopen() {
        val store = MemoryStore()
        val created = mutableListOf<FakeEngine>()
        val ctrl = controller(store = store, created = created)
        ctrl.attach(3)
        ctrl.selectPreset(StudioPreset.VOCAL)
        ctrl.setBandGain(4, 600)
        ctrl.setBassPercent(70)

        // Cambio de canción con una sesión nueva: se reaplican los mismos valores
        ctrl.attach(11)
        assertEquals(600, created[1].levels[4])
        assertEquals(StudioPreset.VOCAL.gainsMb[2], created[1].levels[2])
        assertEquals(700, created[1].appliedBassStrength)

        // Reapertura (nuevo controlador con el mismo almacén): conserva perfil, bandas y graves
        val reopened = controller(store = store)
        assertEquals(StudioPreset.CUSTOM, reopened.settings.preset)
        assertEquals(600, reopened.settings.bandGainsMb[4])
        assertEquals(70, reopened.settings.bassPercent)
    }

    // EQ-3
    @Test
    fun eq3_reattachingSameSessionReappliesSavedGainsAndBass() {
        val created = mutableListOf<FakeEngine>()
        val ctrl = controller(created = created)
        ctrl.attach(3)
        ctrl.selectPreset(StudioPreset.ROCK)
        ctrl.setBassPercent(65)

        // Simula reinicio interno del driver manteniendo mismo audioSessionId al cambiar pista
        created[0].levels.fill(0)
        created[0].appliedBassStrength = 0

        assertTrue(ctrl.attach(3))
        assertEquals(1, created.size)
        assertEquals(StudioPreset.ROCK.gainsMb, created[0].levels.toList())
        assertEquals(650, created[0].appliedBassStrength)
    }

    // EQ-4
    @Test
    fun eq4_engineFailureDisablesControlsWithoutCrashing() {
        val store = MemoryStore()
        val ctrl = StudioSoundController(store) { throw UnsupportedOperationException("sin efectos") }

        val attached = ctrl.attach(5)

        assertFalse(attached)
        assertFalse(ctrl.isAvailable)
        // Los ajustes no lanzan excepciones aunque no haya motor
        ctrl.selectPreset(StudioPreset.POP)
        ctrl.setBandGain(1, 400)
        ctrl.setBassPercent(50)
        assertEquals(50, ctrl.settings.bassPercent)
    }

    // EQ-4
    @Test
    fun eq4_engineThatFailsWhileApplyingBecomesUnavailable() {
        val ctrl = StudioSoundController(MemoryStore()) {
            object : AudioFxEngine {
                override val levelRange = -1500..1500
                override val bandCount = 5
                override fun centerFrequencyHz(band: Int) = 0
                override fun setBandLevel(band: Int, levelMb: Int) = throw IllegalStateException("muerto")
                override fun setBassStrength(strength: Int) = Unit
                override fun release() = Unit
            }
        }

        assertFalse(ctrl.attach(5))
        assertFalse(ctrl.isAvailable)
    }

    // EQ-4
    @Test
    fun eq4_fewerThanFiveDeviceBandsFallsBackSafelyForCenterFrequency() {
        val created = mutableListOf<FakeEngine>()
        val ctrl = StudioSoundController(MemoryStore()) { session ->
            FakeEngine(session, bandCount = 3).also { created += it }
        }
        ctrl.attach(4)
        ctrl.selectPreset(StudioPreset.ROCK)

        assertEquals(14000, ctrl.centerFrequencyHz(4))
        assertEquals(StudioPreset.ROCK.gainsMb.take(3), created[0].levels.toList())
    }

    // EQ-2
    @Test
    fun eq2_customFiveBandCurveAppliesAndClampsInDecibels() {
        val created = mutableListOf<FakeEngine>()
        val ctrl = controller(created = created)
        ctrl.attach(2)

        ctrl.setCustomCurveDb(listOf(6, 2, -20, 4, 20))
        assertEquals(StudioPreset.CUSTOM, ctrl.settings.preset)
        assertEquals(listOf(600, 200, -1200, 400, 1200), created[0].levels.toList())
        assertEquals(listOf(6, 2, -12, 4, 12), ctrl.bandGainsDb())
    }

    // EQ-6
    @Test
    fun eq6_autoGenreEqualizerInfersCurvePersistsAcrossTrackChangesAndYieldsToManualOverride() {
        val store = MemoryStore()
        val created = mutableListOf<FakeEngine>()
        val ctrl = controller(store = store, created = created)
        ctrl.attach(10)

        // Al activarse con una pista Synthwave aplica curva electrónica y graves automáticamente
        ctrl.setAutoGenreEnabled(
            enabled = true,
            genero = "Synthwave",
            titulo = "Neon Horizon",
            artista = "Midnight Runner"
        )
        assertTrue(ctrl.settings.autoGenreEnabled)
        assertEquals("Electrónica · Synth", ctrl.settings.autoGenreLabel)
        assertEquals(650, created[0].appliedBassStrength)
        assertTrue(created[0].levels[0] > 0 && created[0].levels[4] > 0)

        // Al cambiar a una canción con género genérico ("En línea"), infiere desde título/artista (Piano/Clásica)
        assertTrue(ctrl.applyAutoGenreIfEnabled(genero = "En línea", titulo = "Nocturne in E flat Piano", artista = "Chopin"))
        assertEquals("Clásica · Orquestal", ctrl.settings.autoGenreLabel)
        assertEquals(150, created[0].appliedBassStrength)

        // Persiste al reabrir el controlador desde el almacén
        val reopened = controller(store = store)
        assertTrue(reopened.settings.autoGenreEnabled)
        assertEquals("Clásica · Orquestal", reopened.settings.autoGenreLabel)

        // Si el oyente elige manualmente un perfil o mueve una banda, se desactiva el modo automático
        ctrl.selectPreset(StudioPreset.ROCK)
        assertFalse(ctrl.settings.autoGenreEnabled)
        assertEquals("", ctrl.settings.autoGenreLabel)
        assertFalse(ctrl.applyAutoGenreIfEnabled(genero = "Jazz", titulo = "Blue Train", artista = "Coltrane"))

        // También se desactiva si estaba activo y el usuario mueve manualmente una banda
        ctrl.setAutoGenreEnabled(enabled = true, genero = "Jazz", titulo = "Blue Train", artista = "Coltrane")
        assertTrue(ctrl.settings.autoGenreEnabled)
        ctrl.setBandGain(2, 300)
        assertFalse(ctrl.settings.autoGenreEnabled)
    }
}
