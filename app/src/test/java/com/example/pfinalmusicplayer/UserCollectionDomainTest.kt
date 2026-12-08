package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.collection.AlmacenColeccionStore
import com.example.pfinalmusicplayer.collection.GestorColeccionMusical
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Pruebas de favoritos y listas de reproducción: favoritos de nube/local, playlists y persistencia JSON
class UserCollectionDomainTest {

    private class MemoryCollectionStore : AlmacenColeccionStore {
        var json: String? = null
        override fun cargarJson(): String? = json
        override fun guardarJson(json: String) {
            this.json = json
        }
    }

    private val pistaNube = AudioModel(
        ruta = "https://cdn.example.com/synthwave_full.mp3",
        titulo = "Midnight Drive",
        duracion = "224000",
        id = -701L,
        artista = "Herr Doktor",
        genero = "Synthwave",
        caratulaUrl = "https://cdn.example.com/cover.jpg",
        esRemota = true,
        licencia = "CC BY-SA 3.0"
    )

    private val pistaLocal = AudioModel(
        ruta = "/storage/emulated/0/Music/at_ease.mp3",
        titulo = "At Ease",
        duracion = "180000",
        id = 42L,
        artista = "Velvet Studio",
        genero = "Lo-Fi",
        esRemota = false
    )

    // FAV-1
    @Test
    fun fav1_togglesCloudAndLocalFavoritesWithoutDuplicatesPreservingMetadata() {
        val store = MemoryCollectionStore()
        val gestor = GestorColeccionMusical(store)

        assertFalse(gestor.esFavorita(pistaNube))
        assertTrue(gestor.alternarFavorito(pistaNube))
        assertTrue(gestor.esFavorita(pistaNube))
        assertEquals(1, gestor.obtenerFavoritos().size)
        assertEquals("CC BY-SA 3.0", gestor.obtenerFavoritos().first().licencia)

        // Misma pista con ID efímero distinto pero misma URL HTTPS se reconoce como favorita
        val clonNube = pistaNube.copy(id = -999L)
        assertTrue(gestor.esFavorita(clonNube))
        assertFalse(gestor.alternarFavorito(clonNube))
        assertTrue(gestor.obtenerFavoritos().isEmpty())
    }

    // FAV-2
    @Test
    fun fav2_createsPlaylistsRejectsBlankNamesPreventsDuplicatesAndDeletes() {
        val store = MemoryCollectionStore()
        val gestor = GestorColeccionMusical(store) { 1700000000L }

        assertNull(gestor.crearLista("   "))

        val feria = gestor.crearLista("Feria de Ciencias", listOf(pistaNube, pistaNube))
        assertNotNull(feria)
        assertEquals(1, feria!!.pistas.size)

        assertFalse("No debe duplicar pista ya presente", gestor.agregarALista(feria.id, pistaNube))
        assertTrue(gestor.agregarALista(feria.id, pistaLocal))
        assertEquals(2, gestor.obtenerLista(feria.id)?.pistas?.size)

        assertTrue(gestor.quitarDeLista(feria.id, pistaNube))
        assertEquals(1, gestor.obtenerLista(feria.id)?.pistas?.size)

        assertTrue(gestor.eliminarLista(feria.id))
        assertTrue(gestor.obtenerListas().isEmpty())
    }

    // FAV-3
    @Test
    fun fav3_persistsAndRestoresFavoritesAndPlaylistsAcrossSessionsWithPureDomain() {
        val store = MemoryCollectionStore()
        val sesion1 = GestorColeccionMusical(store) { 100L }
        sesion1.alternarFavorito(pistaNube)
        sesion1.alternarFavorito(pistaLocal)
        val lista = sesion1.crearLista("Noche Synth", listOf(pistaNube))!!
        sesion1.agregarALista(lista.id, pistaLocal)

        val sesion2 = GestorColeccionMusical(store)
        assertEquals(2, sesion2.obtenerFavoritos().size)
        assertTrue(sesion2.esFavorita(pistaNube))
        assertEquals("https://cdn.example.com/cover.jpg", sesion2.obtenerFavoritos().first { it.esRemota }.caratulaUrl)

        val listasRestauradas = sesion2.obtenerListas()
        assertEquals(1, listasRestauradas.size)
        assertEquals("Noche Synth", listasRestauradas.first().nombre)
        assertEquals(2, listasRestauradas.first().pistas.size)

        val candidatos = listOf(
            File("src/main/java/com/example/pfinalmusicplayer/collection/UserCollectionDomain.kt"),
            File("app/src/main/java/com/example/pfinalmusicplayer/collection/UserCollectionDomain.kt")
        )
        val archivo = candidatos.first { it.exists() }.readText().lowercase()
        for (prohibido in listOf("sharedpreferences", "openverse", "jamendo", "itunes", "deezer", "okhttp")) {
            assertFalse("UserCollectionDomain no debe mencionar '$prohibido'", archivo.contains(prohibido))
        }
    }
}
