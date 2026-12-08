package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.catalog.AdaptadorCatalogoPublico
import com.example.pfinalmusicplayer.catalog.AgregadorCatalogoMultifuente
import com.example.pfinalmusicplayer.catalog.BuscadorMusicalInteligente
import com.example.pfinalmusicplayer.catalog.CacheCatalogoStore
import com.example.pfinalmusicplayer.catalog.CatalogoJsonParser
import com.example.pfinalmusicplayer.catalog.CatalogoRemotoPort
import com.example.pfinalmusicplayer.catalog.CombinadorBiblioteca
import com.example.pfinalmusicplayer.catalog.EtiquetadorGeneroCatalogo
import com.example.pfinalmusicplayer.catalog.FiltroFuenteBiblioteca
import com.example.pfinalmusicplayer.catalog.PistaRemota
import com.example.pfinalmusicplayer.catalog.RepositorioCatalogoEnLinea
import com.example.pfinalmusicplayer.catalog.ResultadoCatalogo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Pruebas del dominio de catálogo musical en línea: parseo JSON puro, caché, IDs negativos y filtros
class OnlineCatalogDomainTest {

    private fun resolverArchivoCatalogo(): File {
        val candidatos = listOf(
            File("src/main/java/com/example/pfinalmusicplayer/catalog/OnlineCatalogDomain.kt"),
            File("app/src/main/java/com/example/pfinalmusicplayer/catalog/OnlineCatalogDomain.kt")
        )
        return candidatos.firstOrNull { it.exists() }
            ?: error("No se encontró OnlineCatalogDomain.kt desde ${File(".").absolutePath}")
    }

    // CAT-1
    @Test
    fun cat1_parsesStandardAndChartCatalogPayloadsAndRejectsNonHttpsUrls() {
        val jsonResultados = """
            {
              "resultCount": 3,
              "results": [
                {
                  "trackId": 697195462,
                  "trackName": "One More Time",
                  "artistName": "Daft Punk",
                  "primaryGenreName": "Dance",
                  "previewUrl": "https://cdn.example.com/audio/one_more_time.m4a",
                  "artworkUrl100": "https://cdn.example.com/img/cover/100x100bb.jpg"
                },
                {
                  "trackId": 1002,
                  "trackName": "Enlace Inseguro",
                  "artistName": "Test",
                  "primaryGenreName": "Pop",
                  "previewUrl": "http://insecure.example.com/test.mp3",
                  "artworkUrl100": "https://cdn.example.com/img/cover/100x100bb.jpg"
                },
                {
                  "trackId": 1003,
                  "trackName": "",
                  "artistName": "Sin Titulo",
                  "previewUrl": "https://cdn.example.com/audio/empty.m4a"
                }
              ]
            }
        """.trimIndent()

        val pistasResultados = CatalogoJsonParser.parsear(jsonResultados, generoRespaldo = "Electrónica")
        assertEquals(1, pistasResultados.size)
        val primera = pistasResultados.first()
        assertEquals(697195462L, primera.idRemoto)
        assertEquals("One More Time", primera.titulo)
        assertEquals("Daft Punk", primera.artista)
        assertEquals("Dance", primera.genero)
        assertEquals("https://cdn.example.com/audio/one_more_time.m4a", primera.audioUrl)
        assertEquals("https://cdn.example.com/img/cover/600x600bb.jpg", primera.caratulaUrl)

        val jsonData = """
            {
              "data": [
                {
                  "id": 3818963601,
                  "title": "Dracula",
                  "preview": "https://cdn.example.com/audio/dracula.mp3",
                  "artist": {"name": "Tame Impala"},
                  "album": {"cover_big": "https://cdn.example.com/img/dracula_500.jpg"}
                },
                {
                  "id": 99,
                  "title": "Sin audio",
                  "preview": "",
                  "artist": {"name": "Anonimo"},
                  "album": {"cover_big": "https://cdn.example.com/img/x.jpg"}
                }
              ]
            }
        """.trimIndent()

        val pistasData = CatalogoJsonParser.parsear(jsonData, generoRespaldo = "Indie")
        assertEquals(1, pistasData.size)
        assertEquals("Tame Impala", pistasData.first().artista)
        assertEquals("Indie", pistasData.first().genero)
        assertEquals("https://cdn.example.com/img/dracula_500.jpg", pistasData.first().caratulaUrl)
    }

    // CAT-1
    @Test
    fun cat1_onlineCatalogDomainContainsZeroExternalProviderReferences() {
        val prohibidos = listOf(
            "itunes", "deezer", "spotify", "youtube", "openverse", "jamendo",
            "hearthis", "audius", "archive", "wikimedia",
            "httpurlconnection", "okhttp", "retrofit", "coil", "shimmer"
        )
        val texto = resolverArchivoCatalogo().readText().lowercase()
        for (termino in prohibidos) {
            assertFalse("OnlineCatalogDomain no debe nombrar '$termino'", texto.contains(termino))
        }
    }

    // CAT-2
    @Test
    fun cat2_mapsRemoteTracksToNegativeIdsAndCachesNonEmptyResults() {
        val cacheMap = mutableMapOf<String, List<PistaRemota>>()
        val cache = object : CacheCatalogoStore {
            override fun cargar(clave: String): List<PistaRemota>? = cacheMap[clave]
            override fun guardar(clave: String, pistas: List<PistaRemota>) {
                cacheMap[clave] = pistas
            }
        }
        var llamadas = 0
        val pista = PistaRemota(
            idRemoto = 555L,
            titulo = "Digital Love",
            artista = "Daft Punk",
            genero = "Dance",
            duracionMs = 30_000L,
            audioUrl = "https://cdn.example.com/digital.m4a",
            caratulaUrl = "https://cdn.example.com/digital.jpg"
        )
        val repo = RepositorioCatalogoEnLinea(
            remoto = CatalogoRemotoPort { _, _ ->
                llamadas += 1
                ResultadoCatalogo.Exito(listOf(pista), desdeCache = false)
            },
            cache = cache
        )

        val primero = repo.buscarPistas("daft punk")
        assertTrue(primero is ResultadoCatalogo.Exito)
        assertFalse((primero as ResultadoCatalogo.Exito).desdeCache)
        assertEquals(1, llamadas)

        val segundo = repo.buscarPistas("daft punk")
        assertTrue(segundo is ResultadoCatalogo.Exito)
        assertTrue((segundo as ResultadoCatalogo.Exito).desdeCache)
        assertEquals(1, llamadas)

        val modelos = repo.comoAudioModels(primero.pistas)
        assertEquals(1, modelos.size)
        val modelo = modelos.first()
        assertTrue(modelo.id < 0L)
        assertEquals(-555L, modelo.id)
        assertTrue(modelo.esRemota)
        assertEquals("Dance", modelo.genero)
        assertEquals("https://cdn.example.com/digital.jpg", modelo.caratulaUrl)
    }

    // CAT-3
    @Test
    fun cat3_fallsBackToCacheWhenNetworkFailsWithoutCrashing() {
        val clave = RepositorioCatalogoEnLinea.normalizarClave("rock")
        val respaldada = PistaRemota(
            idRemoto = 77L,
            titulo = "Instant Crush",
            artista = "Daft Punk",
            genero = "Rock",
            duracionMs = 30_000L,
            audioUrl = "https://cdn.example.com/crush.m4a",
            caratulaUrl = "https://cdn.example.com/crush.jpg"
        )
        val cache = object : CacheCatalogoStore {
            override fun cargar(clave: String): List<PistaRemota>? = if (clave == RepositorioCatalogoEnLinea.normalizarClave("rock")) listOf(respaldada) else null
            override fun guardar(clave: String, pistas: List<PistaRemota>) = Unit
        }
        val repo = RepositorioCatalogoEnLinea(
            remoto = CatalogoRemotoPort { _, _ -> throw IllegalStateException("Sin conexión") },
            cache = cache
        )

        val conRespaldo = repo.buscarPistas("  Rock  ", forzarRed = true)
        assertTrue(conRespaldo is ResultadoCatalogo.Exito)
        assertTrue((conRespaldo as ResultadoCatalogo.Exito).desdeCache)
        assertEquals("Instant Crush", conRespaldo.pistas.first().titulo)

        val sinRespaldo = repo.buscarPistas("jazz", forzarRed = true)
        assertTrue(sinRespaldo is ResultadoCatalogo.ErrorRed)
    }

    // CAT-4
    @Test
    fun cat4_combinesDeduplicatesAndFiltersBySourceAndQuery() {
        val locales = listOf(
            AudioModel(ruta = "/music/song.mp3", titulo = "At Ease", duracion = "180000", id = 10L, artista = "Velvet Studio", genero = "Ambient")
        )
        val remotas = listOf(
            AudioModel(ruta = "https://cdn/1.m4a", titulo = "At Ease", duracion = "30000", id = -1L, artista = "Velvet Studio", genero = "Ambient", esRemota = true),
            AudioModel(ruta = "https://cdn/2.m4a", titulo = "One More Time", duracion = "30000", id = -2L, artista = "Daft Punk", genero = "Electrónica", esRemota = true)
        )

        val todo = CombinadorBiblioteca.combinarYFiltrar(locales, remotas, FiltroFuenteBiblioteca.TODO, "")
        assertEquals(2, todo.size)
        assertTrue(todo.any { it.id == 10L })
        assertTrue(todo.any { it.id == -2L })

        val soloLocal = CombinadorBiblioteca.combinarYFiltrar(locales, remotas, FiltroFuenteBiblioteca.LOCAL, "")
        assertEquals(1, soloLocal.size)
        assertEquals(10L, soloLocal.first().id)

        val soloLinea = CombinadorBiblioteca.combinarYFiltrar(locales, remotas, FiltroFuenteBiblioteca.EN_LINEA, "")
        assertEquals(2, soloLinea.size)

        val porGeneroSinTilde = CombinadorBiblioteca.combinarYFiltrar(locales, remotas, FiltroFuenteBiblioteca.TODO, "electronica")
        assertEquals(1, porGeneroSinTilde.size)
        assertEquals("One More Time", porGeneroSinTilde.first().titulo)
    }

    // CAT-6
    @Test
    fun cat6_parsesFullLengthCreativeCommonsAndOwnCloudCatalogWithLicenseTags() {
        val jsonAbierto = """
            {
              "result_count": 3,
              "results": [
                {
                  "id": "uuid-short",
                  "title": "Short Ident",
                  "creator": "LogoFX",
                  "url": "https://cdn.example.com/short.mp3",
                  "duration": 18000,
                  "license": "cc0",
                  "license_version": "1.0"
                },
                {
                  "id": "uuid-full",
                  "title": "Can You Kiss Me First",
                  "creator": "Herr Doktor",
                  "url": "https://cdn.example.com/full.mp3",
                  "thumbnail": "https://cdn.example.com/thumb.jpg",
                  "duration": 224000,
                  "license": "by-nc-sa",
                  "license_version": "3.0",
                  "genres": ["synthwave"]
                },
                {
                  "id": "uuid-http",
                  "title": "Unencrypted",
                  "creator": "Bad",
                  "url": "http://cdn.example.com/bad.mp3",
                  "duration": 210000
                }
              ]
            }
        """.trimIndent()

        val ccPistas = CatalogoJsonParser.parsearCatalogoAbiertoCc(jsonAbierto)
        assertEquals(1, ccPistas.size)
        assertEquals("Can You Kiss Me First", ccPistas.first().titulo)
        assertEquals(224_000L, ccPistas.first().duracionMs)
        assertEquals("CC BY-NC-SA 3.0", ccPistas.first().licencia)
        assertEquals("Synthwave", ccPistas.first().genero)

        val jsonNube = """
            {
              "source": "cloud_cc",
              "tracks": [
                {
                  "id": "n1",
                  "title": "Neon Horizon",
                  "artist": "Synth Studio",
                  "genre": "Electronic",
                  "duration_ms": 198000,
                  "stream_url": "https://cdn.example.com/neon.mp3",
                  "artwork_url": "https://cdn.example.com/neon.jpg",
                  "license": "CC BY 4.0"
                }
              ]
            }
        """.trimIndent()
        val nube = CatalogoJsonParser.parsearCatalogoNubePropia(jsonNube)
        assertEquals(1, nube.size)
        assertEquals("CC BY 4.0", nube.first().licencia)

        val modelos = RepositorioCatalogoEnLinea(
            remoto = CatalogoRemotoPort { _, _ -> ResultadoCatalogo.Exito(nube, false) },
            cache = object : CacheCatalogoStore {
                override fun cargar(clave: String): List<PistaRemota>? = null
                override fun guardar(clave: String, pistas: List<PistaRemota>) = Unit
            }
        ).comoAudioModels(nube)
        assertEquals("CC BY 4.0", modelos.first().licencia)
        assertTrue(modelos.first().id < 0L)
    }

    // CAT-8
    @Test
    fun cat8_parsesDecentralizedAndOpenArchivePayloadsWithCanonicalGenresAndSkipsBlockedOrShortTracks() {
        val jsonRedAbierta = """
            {
              "data": [
                {
                  "id": "tr101",
                  "title": "Neon Drive (Outrun)",
                  "genre": "Soundtrack",
                  "mood": "Gritty",
                  "tags": "synthwave,retrowave",
                  "duration": 212,
                  "is_streamable": true,
                  "is_stream_gated": false,
                  "license": "All rights reserved",
                  "user": {"name": "Blythely"},
                  "artwork": {"480x480": "https://cdn.example.com/art/tr101_480.jpg"}
                },
                {
                  "id": "tr102",
                  "title": "Demo Corta",
                  "genre": "Electronic",
                  "duration": 18,
                  "is_streamable": true,
                  "user": {"name": "Shorty"}
                },
                {
                  "id": "tr103",
                  "title": "Bloqueada VIP",
                  "genre": "Electronic",
                  "duration": 240,
                  "is_streamable": true,
                  "is_stream_gated": true,
                  "user": {"name": "Locked"}
                },
                {
                  "id": "tr104",
                  "title": "Deshabilitada",
                  "genre": "Rock",
                  "duration": 200,
                  "is_streamable": false,
                  "user": {"name": "Muted"}
                }
              ]
            }
        """.trimIndent()

        val pistasRed = CatalogoJsonParser.parsearCatalogoRedAbierta(
            rawJson = jsonRedAbierta,
            prefijoStreamHttps = "https://stream.example.org/v1/tracks/",
            sufijoStream = "/stream?app_name=VelvetStudio",
            generoRespaldo = "Electrónica"
        )
        assertEquals(1, pistasRed.size)
        val pista = pistasRed.first()
        assertEquals("Neon Drive (Outrun)", pista.titulo)
        assertEquals("Blythely", pista.artista)
        assertEquals("Synthwave", pista.genero)
        assertEquals(212_000L, pista.duracionMs)
        assertEquals("https://stream.example.org/v1/tracks/tr101/stream?app_name=VelvetStudio", pista.audioUrl)
        assertEquals("https://cdn.example.com/art/tr101_480.jpg", pista.caratulaUrl)

        val jsonBusquedaArchivo = """
            {
              "response": {
                "docs": [
                  {
                    "identifier": "chopin-nocturnes-cc",
                    "title": "Chopin Piano Works",
                    "creator": ["Claudio", "VStudio"],
                    "subject": ["classical", "solo piano"],
                    "licenseurl": "https://creativecommons.org/publicdomain/zero/1.0/"
                  }
                ]
              }
            }
        """.trimIndent()
        val items = CatalogoJsonParser.parsearBusquedaRepositorioAbierto(jsonBusquedaArchivo)
        assertEquals(1, items.size)
        assertEquals("Dominio Público", items.first().licencia)

        val jsonMetaArchivo = """
            {
              "files": [
                {"name": "01_Short_Intro.mp3", "length": "12.5", "format": "VBR MP3"},
                {"name": "02 Nocturne in E Flat.mp3", "title": "Nocturne in E Flat", "length": "256.78", "format": "VBR MP3"},
                {"name": "03_Waltz_A_Minor.mp3", "length": "03:15", "format": "VBR MP3"},
                {"name": "04_Prelude.mp3", "length": "02:40", "format": "VBR MP3"}
              ]
            }
        """.trimIndent()
        val pistasArchivo = CatalogoJsonParser.parsearArchivosRepositorioAbierto(
            rawJson = jsonMetaArchivo,
            urlBaseDescargaHttps = "https://cdn.example.org/download/chopin-nocturnes-cc",
            urlCaratulaHttps = "https://cdn.example.org/img/chopin-nocturnes-cc",
            item = items.first(),
            generoRespaldo = "Clásica y Piano",
            maxPorItem = 2
        )
        assertEquals(2, pistasArchivo.size)
        assertEquals("Nocturne in E Flat", pistasArchivo[0].titulo)
        assertEquals("https://cdn.example.org/download/chopin-nocturnes-cc/02%20Nocturne%20in%20E%20Flat.mp3", pistasArchivo[0].audioUrl)
        assertEquals("Clásica y Piano", pistasArchivo[0].genero)
        assertEquals("Dominio Público", pistasArchivo[0].licencia)
        assertEquals("Waltz A Minor", pistasArchivo[1].titulo)
        assertEquals(195_000L, pistasArchivo[1].duracionMs)
    }

    // CAT-8
    @Test
    fun cat8_multiSourceAggregatorInterleavesRoundRobinDeduplicatesAndAdapterCombinesWithoutCrashing() {
        val f1 = listOf(
            PistaRemota(1L, "Alpha Song", "Artist A", "Synthwave", 180_000L, "https://cdn/a1.mp3", "", "CC"),
            PistaRemota(2L, "Beta Song", "Artist B", "Synthwave", 185_000L, "https://cdn/b1.mp3", "", "CC"),
            PistaRemota(3L, "Short Clip", "Artist S", "Synthwave", 15_000L, "https://cdn/s1.mp3", "", "CC")
        )
        val f2 = listOf(
            PistaRemota(4L, "Alpha Song", "artist a", "Synthwave", 180_000L, "https://otro/a1.mp3", "", "Streaming Libre"),
            PistaRemota(5L, "Gamma Track", "Artist C", "Electrónica", 210_000L, "https://cdn/g1.mp3", "", "CC")
        )
        val mezclada = AgregadorCatalogoMultifuente.intercalarSinDuplicados(listOf(f1, f2), limite = 10)
        assertEquals(listOf("Alpha Song", "Beta Song", "Gamma Track"), mezclada.map { it.titulo })
        assertTrue(mezclada.none { it.duracionMs < 45_000L })

        val adaptador = AdaptadorCatalogoPublico.paraPruebas { url, _ ->
            when {
                "api.openverse.org" in url -> """
                    {"results":[{"id":"ov1","title":"Solaris Chill","creator":"Open Artist","url":"https://prod-1.storage.jamendo.com/?trackid=7","duration":200000,"license":"by","license_version":"4.0"}]}
                """.trimIndent()
                "api.audius.co" in url -> """
                    {"data":[{"id":"au99","title":"Night Cruise","genre":"Electronic","tags":"synthwave","duration":190,"is_streamable":true,"is_stream_gated":false,"user":{"name":"Dexter"}}]}
                """.trimIndent()
                "advancedsearch.php" in url -> """
                    {"response":{"docs":[{"identifier":"ia-item-1","title":"Ambient Tapes","creator":"Tape Lab","subject":"ambient","licenseurl":"https://creativecommons.org/licenses/by/4.0/"}]}}
                """.trimIndent()
                "archive.org/metadata/ia-item-1" in url -> """
                    {"files":[{"name":"Deep_Drift.mp3","length":"160.0","format":"VBR MP3"}]}
                """.trimIndent()
                else -> null
            }
        }

        val res = adaptador.buscar("chill", limite = 6)
        assertTrue(res is ResultadoCatalogo.Exito)
        val titulos = (res as ResultadoCatalogo.Exito).pistas.map { it.titulo }
        assertTrue("Debe incluir pistas de todas las fuentes: $titulos", "Night Cruise" in titulos && "Solaris Chill" in titulos && "Deep Drift" in titulos)
        assertEquals("Ambient y Chill", EtiquetadorGeneroCatalogo.terminosOptimizados("chill").second)
    }

    // CAT-9
    @Test
    fun cat9_tokenizedCrossFieldSearchFindsRewChopRejectsScrewedNoiseAndSplitsCamelCase() {
        val rewCompleta = PistaRemota(
            idRemoto = 10L,
            titulo = "CHOP! CHOP!SHIFT IS CLOSED | EllenJoe Song | Zenless Zone Zero Fan-Made",
            artista = "Rew",
            genero = "Independiente",
            duracionMs = 159_000L,
            audioUrl = "https://cdn.example.com/rew_full.mp3",
            caratulaUrl = "",
            licencia = "CC / Libre"
        )
        val rewMuestra = PistaRemota(
            idRemoto = 11L,
            titulo = "CHOP! CHOP! SHIFT IS CLOSED!",
            artista = "Rew",
            genero = "Anime",
            duracionMs = 30_000L,
            audioUrl = "https://cdn.example.com/rew_30s.m4a",
            caratulaUrl = "",
            licencia = "Muestra 30s"
        )
        val screwedRuido = PistaRemota(
            idRemoto = 12L,
            titulo = "N 2 Deep #ScrewedNChopped (feat Drake)",
            artista = "Pollie Pop",
            genero = "Hip-Hop",
            duracionMs = 273_000L,
            audioUrl = "https://cdn.example.com/screwed.mp3",
            caratulaUrl = "",
            licencia = "Streaming Libre"
        )
        val chopAislado = PistaRemota(
            idRemoto = 13L,
            titulo = "FreeChop",
            artista = "Lul Prankk",
            genero = "Hip-Hop",
            duracionMs = 87_000L,
            audioUrl = "https://cdn.example.com/freechop.m4a",
            caratulaUrl = "",
            licencia = "Muestra 30s"
        )

        assertEquals(0, BuscadorMusicalInteligente.puntuarPista(screwedRuido.titulo, screwedRuido.artista, screwedRuido.genero, screwedRuido.duracionMs, "Rew chop"))
        assertEquals(0, BuscadorMusicalInteligente.puntuarPista(chopAislado.titulo, chopAislado.artista, chopAislado.genero, chopAislado.duracionMs, "Rew chop"))

        val rank = AgregadorCatalogoMultifuente.clasificarResultadosBusqueda(
            listasPorFuente = listOf(listOf(screwedRuido), listOf(rewMuestra), listOf(rewCompleta, chopAislado)),
            consulta = "Rew chop",
            limite = 10
        )
        assertEquals(listOf(rewCompleta.titulo, rewMuestra.titulo), rank.map { it.titulo })

        // También encuentra "chop de rew" ignorando conectores, "ellen joe" por CamelCase y "música relajante" por sinónimos
        assertTrue(BuscadorMusicalInteligente.puntuarPista(rewCompleta.titulo, rewCompleta.artista, "", 159_000L, "chop de rew") > 0)
        assertTrue(BuscadorMusicalInteligente.puntuarPista(rewCompleta.titulo, rewCompleta.artista, "", 159_000L, "ellen joe") > 0)
        assertTrue(BuscadorMusicalInteligente.puntuarPista("Rainy Night", "Study Beats", "Lo-Fi", 180_000L, "musica relajante") > 0)

        val repo = RepositorioCatalogoEnLinea(
            remoto = CatalogoRemotoPort { _, _ -> ResultadoCatalogo.Exito(listOf(rewMuestra, rewCompleta), false) },
            cache = object : CacheCatalogoStore {
                override fun cargar(clave: String): List<PistaRemota>? = null
                override fun guardar(clave: String, pistas: List<PistaRemota>) = Unit
            }
        )
        val modelos = repo.comoAudioModels(listOf(screwedRuido, rewCompleta, rewMuestra))
        val filtrados = CombinadorBiblioteca.combinarYFiltrar(modelos, emptyList(), FiltroFuenteBiblioteca.LOCAL, "Rew chop")
        assertEquals(listOf(rewCompleta.titulo, rewMuestra.titulo), filtrados.map { it.titulo })
    }

    // CAT-9
    @Test
    fun cat9_specificSearchQueriesAllSourcesInParallelAndRanksFullTrackAboveSamplesAndNoise() {
        val llamadas = java.util.concurrent.CopyOnWriteArrayList<String>()
        val adaptador = AdaptadorCatalogoPublico.paraPruebas { url, _ ->
            llamadas += url
            when {
                "api.audius.co" in url -> """
                    {"data":[
                      {"id":"s1","title":"Count Me In Screwed and Chopped","genre":"Hip-Hop","duration":240,"is_streamable":true,"is_stream_gated":false,"user":{"name":"Pollie"}},
                      {"id":"s2","title":"Hay ScrewedNChopped","genre":"Hip-Hop","duration":260,"is_streamable":true,"is_stream_gated":false,"user":{"name":"Pollie"}},
                      {"id":"s3","title":"Sippin Screwed","genre":"Hip-Hop","duration":210,"is_streamable":true,"is_stream_gated":false,"user":{"name":"Pollie"}},
                      {"id":"s4","title":"Chopped Up 1","genre":"Hip-Hop","duration":200,"is_streamable":true,"is_stream_gated":false,"user":{"name":"DJ X"}},
                      {"id":"s5","title":"Chopped Up 2","genre":"Hip-Hop","duration":200,"is_streamable":true,"is_stream_gated":false,"user":{"name":"DJ X"}},
                      {"id":"s6","title":"Chopped Up 3","genre":"Hip-Hop","duration":200,"is_streamable":true,"is_stream_gated":false,"user":{"name":"DJ X"}},
                      {"id":"s7","title":"Chopped Up 4","genre":"Hip-Hop","duration":200,"is_streamable":true,"is_stream_gated":false,"user":{"name":"DJ X"}},
                      {"id":"s8","title":"Chopped Up 5","genre":"Hip-Hop","duration":200,"is_streamable":true,"is_stream_gated":false,"user":{"name":"DJ X"}}
                    ]}
                """.trimIndent()
                "api-v2.hearthis.at" in url -> """
                    [{"id":"888","title":"CHOP! CHOP!SHIFT IS CLOSED | EllenJoe Song","duration":"159","genre":"Electronic","stream_url":"https://hearthis.at/rew/chop/listen/","user":{"username":"Rew"}}]
                """.trimIndent()
                "itunes.apple.com" in url -> """
                    {"results":[{"trackId":999,"trackName":"CHOP! CHOP! SHIFT IS CLOSED!","artistName":"Rew","primaryGenreName":"Dance","previewUrl":"https://audio-ssl.itunes.apple.com/preview.m4a"}]}
                """.trimIndent()
                "api.deezer.com" in url -> """{"data":[]}"""
                else -> """{"results":[],"response":{"docs":[]}}"""
            }
        }

        val res = adaptador.buscar("Rew chop", limite = 16)
        assertTrue(res is ResultadoCatalogo.Exito)
        val pistas = (res as ResultadoCatalogo.Exito).pistas
        assertTrue("Debe consultar Hearthis aunque Audius dé 8 pistas: $llamadas", llamadas.any { "hearthis" in it })
        assertTrue("Debe consultar iTunes/Deezer en paralelo: $llamadas", llamadas.any { "itunes" in it } && llamadas.any { "deezer" in it })
        assertEquals("CHOP! CHOP!SHIFT IS CLOSED | EllenJoe Song", pistas.first().titulo)
        assertEquals(159_000L, pistas.first().duracionMs)
        assertTrue("La versión completa precede a la muestra de 30 s", pistas.size >= 2 && pistas[1].duracionMs == 30_000L)
        assertTrue("No debe incluir ruido de ScrewedNChopped", pistas.none { "Screwed" in it.titulo })
    }
}
