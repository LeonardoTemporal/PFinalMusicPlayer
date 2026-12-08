package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.lyrics.AlmacenCaratulaPersonalizada
import com.example.pfinalmusicplayer.lyrics.BuscadorCaratulaHd
import com.example.pfinalmusicplayer.lyrics.CacheLetrasStore
import com.example.pfinalmusicplayer.lyrics.CaratulaRemota
import com.example.pfinalmusicplayer.lyrics.CaratulaRemotaPort
import com.example.pfinalmusicplayer.lyrics.ConsultaMetadatosPista
import com.example.pfinalmusicplayer.lyrics.EntradaCacheLetras
import com.example.pfinalmusicplayer.lyrics.EstadoAccionCaratula
import com.example.pfinalmusicplayer.lyrics.GestorCaratulaPersonalizada
import com.example.pfinalmusicplayer.lyrics.LetrasPort
import com.example.pfinalmusicplayer.lyrics.LineaLetra
import com.example.pfinalmusicplayer.lyrics.LrcParser
import com.example.pfinalmusicplayer.lyrics.NormalizadorConsultaLetras
import com.example.pfinalmusicplayer.lyrics.RepositorioLetras
import com.example.pfinalmusicplayer.lyrics.ResultadoLetras
import com.example.pfinalmusicplayer.lyrics.TipoCacheLetras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Pruebas de letras sincronizadas y carátulas: análisis LRC, caché sin errores y puertos puros
class LyricsAndArtworkDomainTest {

    private class MemoryLyricsCache : CacheLetrasStore {
        val store = mutableMapOf<String, EntradaCacheLetras>()
        override fun cargar(clave: String): EntradaCacheLetras? = store[clave]
        override fun guardar(clave: String, entrada: EntradaCacheLetras) { store[clave] = entrada }
    }

    private val pistaDemo = ConsultaMetadatosPista(
        claveCache = "101",
        titulo = "Drifting Away",
        artista = "LoFi Horizon",
        duracionMs = 210_000L
    )

    private fun resolverArchivoDominio(nombre: String): File {
        val candidatos = listOf(
            File("src/main/java/com/example/pfinalmusicplayer/lyrics/$nombre"),
            File("app/src/main/java/com/example/pfinalmusicplayer/lyrics/$nombre")
        )
        return candidatos.firstOrNull { it.exists() }
            ?: error("No se encontró $nombre desde ${File(".").absolutePath}")
    }

    // LYR-1
    @Test
    fun lyr1_parsesTwoOrThreeDecimalAndMultiTimestampLrcSortedWithoutMetadata() {
        val raw = """
            [ti:Drifting Away]
            [ar:LoFi Horizon]
            [by:Velvet Studio]
            [01:05.500]Último verso
            [00:30.00][01:30.00]Coro repetido
            [00:12.34]Primer verso
            [00:15.00]
        """.trimIndent()

        val lineas = LrcParser.parsear(raw)

        assertEquals(4, lineas.size)
        assertEquals(listOf(12_340L, 30_000L, 65_500L, 90_000L), lineas.map { it.tiempoMs })
        assertEquals("Primer verso", lineas[0].texto)
        assertEquals("Coro repetido", lineas[1].texto)
        assertEquals("Último verso", lineas[2].texto)
        assertEquals("Coro repetido", lineas[3].texto)
    }

    // LYR-2
    @Test
    fun lyr2_findsActiveLineIndexAndReturnsMinusOneBeforeFirstTimestamp() {
        val lineas = listOf(
            LineaLetra(10_000L, "Uno"),
            LineaLetra(20_000L, "Dos"),
            LineaLetra(35_000L, "Tres")
        )

        assertEquals(-1, LrcParser.indiceActivo(emptyList(), 15_000L))
        assertEquals(-1, LrcParser.indiceActivo(lineas, 9_999L))
        assertEquals(0, LrcParser.indiceActivo(lineas, 10_000L))
        assertEquals(0, LrcParser.indiceActivo(lineas, 19_999L))
        assertEquals(1, LrcParser.indiceActivo(lineas, 25_000L))
        assertEquals(2, LrcParser.indiceActivo(lineas, 99_000L))
    }

    // LYR-3
    @Test
    fun lyr3_servesCacheWithoutCallingRemoteAndDoesNotCacheNetworkErrors() {
        val cache = MemoryLyricsCache()
        var remoteCalls = 0
        var failNext = true
        val port = LetrasPort {
            remoteCalls += 1
            if (failNext) {
                ResultadoLetras.ErrorRed("Sin internet")
            } else {
                ResultadoLetras.Sincronizadas(
                    lineas = listOf(LineaLetra(5_000L, "Verso cacheado")),
                    desdeCache = false,
                    lrcCrudo = "[00:05.00]Verso cacheado"
                )
            }
        }

        val repo = RepositorioLetras(port, cache)

        // 1) Error de red no se guarda en caché y permite reintento
        val primero = repo.obtener(pistaDemo)
        assertTrue(primero is ResultadoLetras.ErrorRed)
        assertEquals(0, cache.store.size)
        assertEquals(1, remoteCalls)

        // 2) Reintento exitoso sí se cachea
        failNext = false
        val segundo = repo.obtener(pistaDemo)
        assertTrue(segundo is ResultadoLetras.Sincronizadas)
        assertFalse((segundo as ResultadoLetras.Sincronizadas).desdeCache)
        assertEquals(2, remoteCalls)
        assertEquals(TipoCacheLetras.SINCRONIZADA, cache.store[pistaDemo.claveCache]?.tipo)

        // 3) Tercera llamada sale directo de caché sin invocar puerto remoto
        val tercero = repo.obtener(pistaDemo)
        assertTrue(tercero is ResultadoLetras.Sincronizadas)
        assertTrue((tercero as ResultadoLetras.Sincronizadas).desdeCache)
        assertEquals(2, remoteCalls)
    }

    // LYR-3
    @Test
    fun lyr3_lyricsAndArtworkDomainContainZeroExternalProviderReferences() {
        val prohibidos = listOf("lrclib", "deezer", "itunes", "musicbrainz", "httpurlconnection", "okhttp", "retrofit")
        val texto = resolverArchivoDominio("LyricsAndArtworkDomain.kt").readText().lowercase()

        for (termino in prohibidos) {
            assertFalse("El dominio de letras/portadas no debe nombrar '$termino'", texto.contains(termino))
        }
    }

    // LYR-4
    @Test
    fun lyr4_remoteExceptionsOrEmptyArtworkFailGracefullyWithoutCrashing() {
        val repoFailing = RepositorioLetras(
            remoto = LetrasPort { throw RuntimeException("Fallo inesperado de socket") },
            cache = MemoryLyricsCache()
        )
        val resLetras = repoFailing.obtener(pistaDemo)
        assertTrue(resLetras is ResultadoLetras.ErrorRed)

        val failingArt = BuscadorCaratulaHd(CaratulaRemotaPort { throw IllegalStateException("Sin red") })
        assertNull(failingArt.buscar(pistaDemo))

        val emptyArt = BuscadorCaratulaHd(CaratulaRemotaPort { CaratulaRemota(ByteArray(0), "vacio") })
        assertNull(emptyArt.buscar(pistaDemo))
    }

    // LYR-6
    @Test
    fun lyr6_restoresOriginalCoverWhenCustomHdCoverWasApplied() {
        val customStore = object : AlmacenCaratulaPersonalizada {
            val saved = mutableMapOf<String, ByteArray>()
            override fun tienePersonalizada(clave: String): Boolean = saved.containsKey(clave)
            override fun guardarPersonalizada(clave: String, bytes: ByteArray): Boolean {
                saved[clave] = bytes
                return true
            }
            override fun restaurarOriginal(clave: String): Boolean = saved.remove(clave) != null
        }
        val hdArt = CaratulaRemota(byteArrayOf(1, 2, 3), "catalogo")
        val gestor = GestorCaratulaPersonalizada(customStore, BuscadorCaratulaHd { hdArt })

        assertEquals(EstadoAccionCaratula.BUSCAR_HD, gestor.estadoActual(pistaDemo.claveCache))
        val aplicada = gestor.descargarYAplicar(pistaDemo)
        assertEquals(hdArt, aplicada)
        assertEquals(EstadoAccionCaratula.RESTAURAR_ORIGINAL, gestor.estadoActual(pistaDemo.claveCache))

        assertTrue(gestor.restaurar(pistaDemo.claveCache))
        assertEquals(EstadoAccionCaratula.BUSCAR_HD, gestor.estadoActual(pistaDemo.claveCache))
        assertFalse(gestor.restaurar(pistaDemo.claveCache))
    }

    // LYR-7
    @Test
    fun lyr7_cleansNoisyTitlesExtractsArtistAndAllowsRetryAfterNotFound() {
        val par1 = NormalizadorConsultaLetras.limpiar(
            "01 - Daft Punk - Instant Crush (Official Video) [HD].mp3",
            "Artista desconocido"
        )
        assertEquals("Daft Punk", par1.artista)
        assertEquals("Instant Crush", par1.titulo)

        val par2 = NormalizadorConsultaLetras.limpiar(
            "Viva La Vida (Lyrics) (320 kbps)",
            "Coldplay"
        )
        assertEquals("Coldplay", par2.artista)
        assertEquals("Viva La Vida", par2.titulo)

        val cache = MemoryLyricsCache()
        var intentos = 0
        val repo = RepositorioLetras(
            remoto = LetrasPort {
                intentos += 1
                if (intentos == 1) {
                    ResultadoLetras.NoEncontradas(false)
                } else {
                    ResultadoLetras.Sincronizadas(
                        listOf(LineaLetra(1000L, "I used to rule the world")),
                        false,
                        "[00:01.00]I used to rule the world"
                    )
                }
            },
            cache = cache
        )

        val primerIntento = repo.obtener(pistaDemo)
        assertTrue(primerIntento is ResultadoLetras.NoEncontradas)
        assertNull("No debe bloquear reintentos cacheando NO_ENCONTRADA", cache.store[pistaDemo.claveCache])

        val segundoIntento = repo.obtener(pistaDemo)
        assertTrue(segundoIntento is ResultadoLetras.Sincronizadas)
        assertEquals(2, intentos)
    }
}
