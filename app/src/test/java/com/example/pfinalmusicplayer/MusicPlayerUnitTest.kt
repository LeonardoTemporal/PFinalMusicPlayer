package com.example.pfinalmusicplayer

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

class MusicPlayerUnitTest {

    @Test
    fun formatDuration_handlesZeroNegativeAndMinutesCorrectly() {
        assertEquals("00:00", MyMediaPlayer.formatDuration(0L))
        assertEquals("00:00", MyMediaPlayer.formatDuration(-5000L))
        assertEquals("00:08", MyMediaPlayer.formatDuration(8000L))
        assertEquals("03:55", MyMediaPlayer.formatDuration(235000L))
        assertEquals("61:01", MyMediaPlayer.formatDuration(3661000L))
    }

    @Test
    fun audioModel_defaultsAndSerializationRoundTrip() {
        val original = AudioModel(
            ruta = "/storage/emulated/0/Music/track.mp3",
            titulo = "Track Demo",
            duracion = "235000"
        )

        assertEquals(0L, original.albumId)
        assertEquals(0L, original.id)
        assertEquals("Artista desconocido", original.artista)

        val baos = ByteArrayOutputStream()
        ObjectOutputStream(baos).use { it.writeObject(original) }
        val restored = ObjectInputStream(ByteArrayInputStream(baos.toByteArray())).use {
            it.readObject() as AudioModel
        }

        assertEquals(original, restored)
    }
}
