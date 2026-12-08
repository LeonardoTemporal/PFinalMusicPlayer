package com.example.pfinalmusicplayer.catalog

import com.example.pfinalmusicplayer.AudioModel
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

// Categorías curadas para explorar música en línea sin cuentas comerciales
enum class CategoriaCatalogo(
    val idClave: String,
    val etiqueta: String,
    val consultaSemilla: String,
    val subtitulo: String = "",
    val priorizarVocalConLetra: Boolean = false
) {
    DESTACADOS("destacados", "Destacados CC", "chill", "Selección libre de derechos"),
    ELECTRONICA("electronica", "Synthwave y Electro", "synthwave", "Pulsos retro y subgraves"),
    ROCK("rock", "Rock Indie", "rock", "Guitarras completas CC"),
    JAZZ_LOFI("jazz", "Lo-Fi y Jazz", "lofi", "Concentración sin fatiga"),
    POP("pop", "Pop Alternativo", "synthpop", "Melodías vocales CC"),
    LATINO("latino", "Acústico y Latino", "latin", "Cuerdas y ritmos cálidos"),
    CLASICA("clasica", "Piano y Cinemático", "piano", "Instrumental de estudio"),
    VOCAL_LETRAS("vocal_lrc", "Con Letra · Karaoke", "coldplay viva la vida", "Éxitos con subtítulos LRC", priorizarVocalConLetra = true)
}

// Filtro de procedencia en la pantalla de biblioteca
enum class FiltroFuenteBiblioteca {
    TODO,
    LOCAL,
    EN_LINEA
}

// Pista normalizada procedente del catálogo musical en línea
data class PistaRemota(
    val idRemoto: Long,
    val titulo: String,
    val artista: String,
    val genero: String,
    val duracionMs: Long,
    val audioUrl: String,
    val caratulaUrl: String,
    val licencia: String = ""
)

// Resultado del puerto de catálogo en línea
sealed interface ResultadoCatalogo {
    data class Exito(
        val pistas: List<PistaRemota>,
        val desdeCache: Boolean
    ) : ResultadoCatalogo

    data class ErrorRed(val mensaje: String) : ResultadoCatalogo
}

// Puerto propietario del dominio para buscar pistas reproducibles por HTTPS sin acoplar red
fun interface CatalogoRemotoPort {
    fun buscar(termino: String, limite: Int): ResultadoCatalogo
}

// Puerto de persistencia local de resultados de catálogo para respaldo sin conexión
interface CacheCatalogoStore {
    fun cargar(clave: String): List<PistaRemota>?
    fun cargarFresco(clave: String): List<PistaRemota>? = cargar(clave)
    fun guardar(clave: String, pistas: List<PistaRemota>)
}

// Portada y datos básicos de un álbum o colección hallada en un repositorio abierto
data class ItemRepositorioAbierto(
    val identificador: String,
    val titulo: String,
    val creador: String,
    val etiquetas: String,
    val licencia: String
)

// Etiquetador canónico de géneros musicales según metadatos temáticos o consulta origen (CAT-8)
object EtiquetadorGeneroCatalogo {

    private data class ReglaGeneroCanonica(
        val etiqueta: String,
        val palabrasClave: List<String>
    )

    private val DIACRITICOS_RE = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val ESPACIOS_RE = Regex("\\s+")

    private val GENEROS_GENERICOS = setOf(
        "",
        "creative commons",
        "independiente",
        "en linea",
        "other",
        "otro",
        "unknown",
        "desconocido",
        "music",
        "musica",
        "audio",
        "general",
        "cc",
        "cc / libre"
    )

    private val REGLAS = listOf(
        ReglaGeneroCanonica("Synthwave", listOf("synthwave", "retrowave", "cyberpunk", "outrun")),
        ReglaGeneroCanonica("Lo-Fi", listOf("lofi", "lo-fi", "chillhop")),
        ReglaGeneroCanonica("Electrónica", listOf("electronic", "electronica", "edm", "house", "techno", "trance", "dubstep", "drum", "dance", "electro")),
        ReglaGeneroCanonica("Jazz", listOf("jazz", "blues", "soul", "funk", "swing", "bebop")),
        ReglaGeneroCanonica("Metal", listOf("metal", "hardcore", "thrash")),
        ReglaGeneroCanonica("Rock Indie", listOf("rock", "indie", "alternative", "alternativo", "grunge", "punk", "garage")),
        ReglaGeneroCanonica("Pop Alternativo", listOf("synthpop", "electropop", "pop", "disco")),
        ReglaGeneroCanonica("Acústico y Latino", listOf("latin", "latino", "acoustic", "acustico", "folk", "bossa", "salsa", "cumbia", "flamenco", "guitar")),
        ReglaGeneroCanonica("Clásica y Piano", listOf("piano", "classical", "clasica", "orchestra", "orquestal", "cinematic", "soundtrack", "score", "sonata", "nocturne", "symphony", "violin", "cello")),
        ReglaGeneroCanonica("Hip-Hop", listOf("hip-hop", "hip hop", "rap", "trap", "urbano", "r&b", "rnb")),
        ReglaGeneroCanonica("Ambient y Chill", listOf("chill", "ambient", "downtempo", "relax", "meditation", "lounge"))
    )

    private val MAPA_SEMILLAS = mapOf(
        "chill" to ("chill ambient" to "Ambient y Chill"),
        "synthwave" to ("synthwave electronic" to "Synthwave"),
        "rock" to ("indie rock" to "Rock Indie"),
        "lofi" to ("lofi jazz" to "Lo-Fi"),
        "synthpop" to ("synthpop indie pop" to "Pop Alternativo"),
        "latin" to ("latin acoustic guitar" to "Acústico y Latino"),
        "piano" to ("piano classical" to "Clásica y Piano")
    )

    fun normalizarTexto(raw: String): String {
        val sinTildes = DIACRITICOS_RE.replace(Normalizer.normalize(raw, Normalizer.Form.NFD), "")
        return sinTildes.lowercase(Locale.ROOT).replace(ESPACIOS_RE, " ").trim()
    }

    fun resolverGenero(
        generoCrudo: String,
        etiquetasExtras: String = "",
        consultaOrigen: String = "",
        respaldo: String = "Creative Commons"
    ): String {
        val crudoNorm = normalizarTexto(generoCrudo)
        val metadatosPista = normalizarTexto("$generoCrudo $etiquetasExtras")
        val candidatos = listOf(metadatosPista, normalizarTexto(consultaOrigen))
        for (texto in candidatos) {
            if (texto.isEmpty() || texto in GENEROS_GENERICOS) continue
            REGLAS.firstOrNull { regla ->
                regla.palabrasClave.any { clave -> containsWordOrPhrase(texto, clave) }
            }?.let { return it.etiqueta }
        }
        if (crudoNorm !in GENEROS_GENERICOS) {
            return generoCrudo.trim().replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
            }
        }
        return respaldo
    }

    fun terminosOptimizados(consulta: String): Pair<String, String> {
        val limpio = consulta.trim()
        val clave = normalizarTexto(limpio)
        MAPA_SEMILLAS[clave]?.let { return it }
        val genero = resolverGenero("", "", limpio, "Creative Commons")
        return limpio to genero
    }

    fun esSemillaCategoria(consulta: String): Boolean = normalizarTexto(consulta) in MAPA_SEMILLAS

    private fun containsWordOrPhrase(texto: String, clave: String): Boolean {
        if (clave.contains(" ") || clave.contains("-") || clave.contains("&")) {
            return texto.contains(clave)
        }
        val idx = texto.indexOf(clave)
        if (idx < 0) return false
        val antesOk = idx == 0 || !texto[idx - 1].isLetterOrDigit()
        val fin = idx + clave.length
        val despuesOk = fin == texto.length || !texto[fin].isLetterOrDigit()
        return antesOk && despuesOk
    }
}

// Buscador semántico y tokenizado multi-campo para ordenar y filtrar pistas (CAT-9)
object BuscadorMusicalInteligente {

    private val DIACRITICOS_RE = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NO_ALFANUM_RE = Regex("[^\\p{L}\\p{N}]+")
    private val ESPACIOS_RE = Regex("\\s+")

    private val CONECTORES = setOf(
        "de", "del", "la", "el", "los", "las", "un", "una", "y", "o",
        "en", "con", "por", "para", "the", "a", "an", "of", "by",
        "musica", "cancion", "canciones", "pista", "pistas", "tema", "temas",
        "music", "song", "songs", "track", "tracks"
    )

    private val SINONIMOS: Map<String, Set<String>> = mapOf(
        "relajante" to setOf("chill", "ambient", "lofi", "calm", "relax", "piano"),
        "relax" to setOf("chill", "ambient", "lofi", "calm", "relajante", "piano"),
        "tranquila" to setOf("chill", "ambient", "lofi", "calm", "relax"),
        "tranquilo" to setOf("chill", "ambient", "lofi", "calm", "relax"),
        "calma" to setOf("chill", "ambient", "lofi", "calm", "relax"),
        "dormir" to setOf("sleep", "ambient", "calm", "night", "piano"),
        "estudiar" to setOf("lofi", "study", "chill", "piano", "focus"),
        "electronica" to setOf("electronic", "electronica", "synthwave", "edm", "house", "techno", "dance"),
        "clasica" to setOf("classical", "clasica", "piano", "orchestra", "symphony", "sonata"),
        "acustico" to setOf("acoustic", "acustico", "latin", "latino", "guitar", "folk", "bossa"),
        "acustica" to setOf("acoustic", "acustico", "latin", "latino", "guitar", "folk", "bossa"),
        "latino" to setOf("latin", "latino", "acoustic", "bossa", "salsa", "cumbia", "guitar"),
        "mix" to setOf("mix", "set", "session", "podcast", "remix")
    )

    private val GUION_PAR_RE = Regex("(\\p{L}+)-(\\p{L}+)")

    fun extraerPalabras(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val conCamelSeparado = StringBuilder(raw.length + 8)
        for (i in raw.indices) {
            val ch = raw[i]
            if (i > 0 && raw[i - 1].isLowerCase() && ch.isUpperCase()) {
                conCamelSeparado.append(' ')
            }
            conCamelSeparado.append(ch)
        }
        val sinTildes = DIACRITICOS_RE.replace(Normalizer.normalize(conCamelSeparado, Normalizer.Form.NFD), "")
        val limpio = NO_ALFANUM_RE.replace(sinTildes.lowercase(Locale.ROOT), " ").replace(ESPACIOS_RE, " ").trim()
        return if (limpio.isEmpty()) emptyList() else limpio.split(" ")
    }

    // Agrega formas compuestas sin guion (p. ej. "Lo-Fi" -> "lo", "fi", "lofi") al indexar pistas
    private fun extraerPalabrasIndexables(raw: String): List<String> {
        val base = extraerPalabras(raw)
        if ('-' !in raw) return base
        val extras = GUION_PAR_RE.findAll(raw).mapNotNull { m ->
            val compuesto = (extraerPalabras(m.groupValues[1]) + extraerPalabras(m.groupValues[2]))
                .joinToString("")
            compuesto.takeIf { it.isNotEmpty() }
        }.toList()
        return if (extras.isEmpty()) base else (base + extras).distinct()
    }

    fun tokenizarConsulta(query: String): List<String> {
        val todas = extraerPalabras(query).distinct()
        if (todas.isEmpty()) return emptyList()
        val significativas = todas.filter { it !in CONECTORES }
        return if (significativas.isNotEmpty()) significativas else todas
    }

    fun puntuarPista(
        titulo: String,
        artista: String,
        genero: String,
        duracionMs: Long,
        query: String
    ): Int {
        if (query.isBlank()) return 1
        val tokens = tokenizarConsulta(query)
        if (tokens.isEmpty()) return 0

        val palabrasTitulo = extraerPalabrasIndexables(titulo)
        val palabrasArtista = extraerPalabrasIndexables(artista)
        val palabrasGenero = extraerPalabrasIndexables(genero)
        val todasPalabras = palabrasTitulo + palabrasArtista + palabrasGenero

        var sumaTokens = 0
        var coincidentes = 0
        var coincidioTitulo = false
        var coincidioArtista = false

        for (tok in tokens) {
            var mejorTok = 0
            var enTitulo = false
            var enArtista = false

            if (tok in palabrasTitulo) {
                mejorTok = 100
                enTitulo = true
            }
            if (tok in palabrasArtista) {
                mejorTok = 100
                enArtista = true
            }
            if (mejorTok < 75 && tok.length >= 2) {
                if (palabrasTitulo.any { it.startsWith(tok) }) {
                    mejorTok = 75
                    enTitulo = true
                }
                if (palabrasArtista.any { it.startsWith(tok) }) {
                    mejorTok = 75
                    enArtista = true
                }
            }
            if (mejorTok == 0 && tok.length == 1) {
                if (palabrasTitulo.any { it.startsWith(tok) }) {
                    mejorTok = 60
                    enTitulo = true
                }
                if (palabrasArtista.any { it.startsWith(tok) }) {
                    mejorTok = 60
                    enArtista = true
                }
            }
            if (mejorTok < 65 && tok.length >= 2 && palabrasGenero.any { it == tok || it.startsWith(tok) }) {
                mejorTok = 65
            }
            if (mejorTok < 55) {
                val syns = SINONIMOS[tok]
                if (syns != null && syns.any { sin ->
                        todasPalabras.any { it == sin || (sin.length >= 4 && it.startsWith(sin)) }
                    }
                ) {
                    mejorTok = 55
                }
            }
            // Subcadenas internas solo para tokens >= 4 letras para evitar falsos positivos tipo "rew" en "screwed"
            if (mejorTok < 30 && tok.length >= 4) {
                if (palabrasTitulo.any { it.contains(tok) }) {
                    mejorTok = 30
                    enTitulo = true
                }
                if (palabrasArtista.any { it.contains(tok) }) {
                    mejorTok = 30
                    enArtista = true
                }
            }

            if (mejorTok > 0) {
                coincidentes += 1
                sumaTokens += mejorTok
                if (enTitulo) coincidioTitulo = true
                if (enArtista) coincidioArtista = true
            }
        }

        val minimoRequerido = if (tokens.size <= 2) {
            tokens.size
        } else {
            maxOf(2, (tokens.size * 2 + 1) / 3)
        }
        if (coincidentes < minimoRequerido) return 0

        var total = sumaTokens
        if (coincidentes == tokens.size && tokens.size >= 2) {
            total += 80
        }
        if (coincidioTitulo && coincidioArtista) {
            total += 90
        }
        val frase = tokens.joinToString(" ")
        if (frase.isNotEmpty() && (
                palabrasTitulo.joinToString(" ").contains(frase) ||
                    palabrasArtista.joinToString(" ").contains(frase)
                )
        ) {
            total += 85
        }

        val pideMixLargo = tokens.any { it in setOf("mix", "set", "podcast", "session") }
        total += when {
            duracionMs in 45_000L..960_000L -> 45
            duracionMs > 960_000L -> if (pideMixLargo) 45 else 15
            else -> 0
        }
        return total
    }
}

// Analizador JSON puro para respuestas de catálogos públicos sin stubs de Android (CAT-1, CAT-6, CAT-8)
object CatalogoJsonParser {

    private const val DURACION_MUESTRA_MS = 30_000L
    const val DURACION_COMPLETA_MIN_MS = 45_000L
    private val PREFIJO_TRACK_RE = Regex("^\\d{1,3}[\\s._-]+")
    private val MULTI_ESPACIO_RE = Regex("\\s+")

    fun parsear(rawJson: String, generoRespaldo: String = "En línea"): List<PistaRemota> {
        val raiz = LectorJsonPuro(rawJson).leerRaizObjeto() ?: return emptyList()
        if (raiz["tracks"] is List<*>) {
            return parsearListaNubePropia(raiz["tracks"] as List<*>, generoRespaldo)
        }
        val arregloResultados = raiz["results"] as? List<*>
        val arregloDatos = raiz["data"] as? List<*>
        val listaCruda = arregloResultados ?: arregloDatos ?: return emptyList()

        return listaCruda.mapNotNull { elemento ->
            val obj = elemento as? Map<*, *> ?: return@mapNotNull null
            mapearElemento(obj, generoRespaldo)
        }
    }

    // Analiza la respuesta del endpoint protegido propio de catálogo libre de derechos (/v1/catalog)
    fun parsearCatalogoNubePropia(rawJson: String, generoRespaldo: String = "Creative Commons"): List<PistaRemota> {
        val raiz = LectorJsonPuro(rawJson).leerRaizObjeto() ?: return emptyList()
        val lista = raiz["tracks"] as? List<*> ?: return emptyList()
        return parsearListaNubePropia(lista, generoRespaldo)
    }

    // Analiza fuentes abiertas con licencias Creative Commons priorizando pistas de duración completa (CAT-6)
    fun parsearCatalogoAbiertoCc(rawJson: String, generoRespaldo: String = "Creative Commons"): List<PistaRemota> {
        val raiz = LectorJsonPuro(rawJson).leerRaizObjeto() ?: return emptyList()
        val listaCruda = raiz["results"] as? List<*> ?: return emptyList()
        val completas = mutableListOf<PistaRemota>()
        val cortas = mutableListOf<PistaRemota>()

        for (elemento in listaCruda) {
            val obj = elemento as? Map<*, *> ?: continue
            val titulo = (obj["title"] as? String)?.trim().orEmpty()
            val audioUrl = (obj["url"] as? String)?.trim().orEmpty()
            if (titulo.isEmpty() || !audioUrl.startsWith("https://", ignoreCase = true)) continue

            val artista = (obj["creator"] as? String)?.trim().orEmpty().ifEmpty { "Artista Creative Commons" }
            val duracionMs = (obj["duration"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
            val genres = obj["genres"] as? List<*>
            val tags = obj["tags"] as? List<*>
            val firstTag = (tags?.firstOrNull() as? Map<*, *>)?.get("name") as? String
            val rawGenero = (genres?.firstOrNull() as? String ?: firstTag).orEmpty()
            val genero = EtiquetadorGeneroCatalogo.resolverGenero(
                generoCrudo = rawGenero,
                etiquetasExtras = firstTag.orEmpty(),
                consultaOrigen = generoRespaldo,
                respaldo = generoRespaldo
            )

            val audioSet = obj["audio_set"] as? Map<*, *>
            val caratulaUrl = (obj["thumbnail"] as? String ?: audioSet?.get("thumbnail") as? String)
                ?.trim().orEmpty()
                .takeIf { it.startsWith("https://", ignoreCase = true) }
                .orEmpty()

            val licRaw = (obj["license"] as? String)?.trim().orEmpty().uppercase(Locale.ROOT)
            val licVer = (obj["license_version"] as? String)?.trim().orEmpty()
            val licencia = if (licRaw.isNotEmpty()) "CC $licRaw $licVer".trim() else "CC"
            val rawId = (obj["id"] as? String)?.trim().orEmpty()
            val idNum = (abs(rawId.hashCode().toLong()) * 31L + abs(titulo.hashCode().toLong())).coerceAtLeast(1L)

            val pista = PistaRemota(
                idRemoto = idNum,
                titulo = titulo,
                artista = artista,
                genero = genero,
                duracionMs = if (duracionMs > 0L) duracionMs else DURACION_MUESTRA_MS,
                audioUrl = audioUrl,
                caratulaUrl = caratulaUrl,
                licencia = licencia
            )
            if (duracionMs >= DURACION_COMPLETA_MIN_MS) completas += pista else cortas += pista
        }
        return if (completas.isNotEmpty()) completas else cortas
    }

    // Analiza listas directas de catálogo independiente abierto (formato arreglo raíz)
    fun parsearCatalogoIndependiente(rawJson: String, generoRespaldo: String = "Independiente"): List<PistaRemota> {
        val listaCruda = LectorJsonPuro(rawJson).leerRaizArreglo() ?: return emptyList()
        return listaCruda.mapNotNull { elemento ->
            val obj = elemento as? Map<*, *> ?: return@mapNotNull null
            val titulo = (obj["title"] as? String)?.trim().orEmpty()
            val audioUrl = (obj["stream_url"] as? String)?.trim().orEmpty()
            if (titulo.isEmpty() || !audioUrl.startsWith("https://", ignoreCase = true)) return@mapNotNull null

            val userObj = obj["user"] as? Map<*, *>
            val artista = (userObj?.get("username") as? String)?.trim().orEmpty().ifEmpty { "Artista Independiente" }
            val durSec = when (val raw = obj["duration"]) {
                is Number -> raw.toLong()
                is String -> raw.toLongOrNull() ?: 0L
                else -> 0L
            }
            val durMs = (durSec * 1000L).coerceAtLeast(0L)
            if (durMs > 0L && durMs < DURACION_COMPLETA_MIN_MS) return@mapNotNull null
            val caratulaUrl = (obj["artwork_url"] as? String ?: obj["thumb"] as? String)?.trim().orEmpty()
                .takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()
            val rawGenre = (obj["genre"] as? String).orEmpty()
            val genero = EtiquetadorGeneroCatalogo.resolverGenero(
                generoCrudo = rawGenre,
                etiquetasExtras = titulo,
                consultaOrigen = generoRespaldo,
                respaldo = generoRespaldo
            )
            val idNum = when (val rawId = obj["id"]) {
                is Number -> rawId.toLong()
                is String -> rawId.toLongOrNull() ?: abs(titulo.hashCode().toLong()).coerceAtLeast(1L)
                else -> abs(titulo.hashCode().toLong()).coerceAtLeast(1L)
            }
            PistaRemota(
                idRemoto = idNum.coerceAtLeast(1L),
                titulo = titulo,
                artista = artista,
                genero = genero,
                duracionMs = if (durMs > 0L) durMs else DURACION_MUESTRA_MS,
                audioUrl = audioUrl,
                caratulaUrl = caratulaUrl,
                licencia = "CC / Libre"
            )
        }
    }

    // Analiza catálogos de redes abiertas descentralizadas descartando bloqueadas o cortas (CAT-8)
    fun parsearCatalogoRedAbierta(
        rawJson: String,
        prefijoStreamHttps: String,
        sufijoStream: String = "",
        generoRespaldo: String = "Independiente"
    ): List<PistaRemota> {
        if (!prefijoStreamHttps.startsWith("https://", ignoreCase = true)) return emptyList()
        val raiz = LectorJsonPuro(rawJson).leerRaizObjeto() ?: return emptyList()
        val lista = raiz["data"] as? List<*> ?: return emptyList()
        return lista.mapNotNull { elemento ->
            val obj = elemento as? Map<*, *> ?: return@mapNotNull null
            if (obj["is_streamable"] == false || obj["is_stream_gated"] == true) return@mapNotNull null

            val rawId = (obj["id"] as? String)?.trim().orEmpty()
            val titulo = (obj["title"] as? String)?.trim().orEmpty()
            if (rawId.isEmpty() || rawId.any { it.isWhitespace() } || titulo.isEmpty()) return@mapNotNull null

            val durSeg = (obj["duration"] as? Number)?.toLong() ?: 0L
            val durMs = (durSeg * 1_000L).coerceAtLeast(0L)
            if (durMs < DURACION_COMPLETA_MIN_MS) return@mapNotNull null

            val audioUrl = "$prefijoStreamHttps$rawId$sufijoStream"
            if (!audioUrl.startsWith("https://", ignoreCase = true)) return@mapNotNull null

            val userObj = obj["user"] as? Map<*, *>
            val artista = (userObj?.get("name") as? String ?: userObj?.get("handle") as? String)
                ?.trim().orEmpty().ifEmpty { "Artista Independiente" }

            val artObj = obj["artwork"] as? Map<*, *>
            val caratulaUrl = listOf("480x480", "1000x1000", "150x150")
                .firstNotNullOfOrNull { clave -> (artObj?.get(clave) as? String)?.trim() }
                ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                .orEmpty()

            val rawGenre = (obj["genre"] as? String).orEmpty()
            val extras = listOf(
                obj["mood"] as? String,
                obj["tags"] as? String,
                titulo
            ).filterNotNull().joinToString(" ")
            val genero = EtiquetadorGeneroCatalogo.resolverGenero(
                generoCrudo = rawGenre,
                etiquetasExtras = extras,
                consultaOrigen = generoRespaldo,
                respaldo = generoRespaldo
            )

            val rawLic = (obj["license"] as? String)?.trim().orEmpty().lowercase(Locale.ROOT)
            val licencia = when {
                rawLic.contains("creative") || rawLic.startsWith("cc") -> "CC"
                rawLic.contains("public") -> "Dominio Público"
                else -> "Streaming Libre"
            }

            val idNum = (abs(rawId.hashCode().toLong()) * 31L + abs(titulo.hashCode().toLong())).coerceAtLeast(1L)
            PistaRemota(
                idRemoto = idNum,
                titulo = titulo,
                artista = artista,
                genero = genero,
                duracionMs = durMs,
                audioUrl = audioUrl,
                caratulaUrl = caratulaUrl,
                licencia = licencia
            )
        }
    }

    // Extrae registros de búsqueda en repositorios históricos libres de derechos (CAT-8)
    fun parsearBusquedaRepositorioAbierto(rawJson: String): List<ItemRepositorioAbierto> {
        val raiz = LectorJsonPuro(rawJson).leerRaizObjeto() ?: return emptyList()
        val resp = raiz["response"] as? Map<*, *> ?: return emptyList()
        val docs = resp["docs"] as? List<*> ?: return emptyList()
        return docs.mapNotNull { docRaw ->
            val doc = docRaw as? Map<*, *> ?: return@mapNotNull null
            val ident = (doc["identifier"] as? String)?.trim().orEmpty()
            if (ident.isEmpty() || ident.any { it.isWhitespace() }) return@mapNotNull null
            val titulo = extraerTextoPlano(doc["title"]).ifEmpty { ident }
            val creador = extraerTextoPlano(doc["creator"]).ifEmpty { "Artista Creative Commons" }
            val etiquetas = listOf(
                extraerTextoPlano(doc["subject"]),
                extraerTextoPlano(doc["genre"]),
                titulo
            ).filter { it.isNotEmpty() }.joinToString(" ")
            val licRaw = extraerTextoPlano(doc["licenseurl"]).lowercase(Locale.ROOT)
            val licencia = when {
                licRaw.contains("publicdomain") || licRaw.contains("zero") -> "Dominio Público"
                licRaw.contains("creativecommons") -> "CC"
                else -> "Dominio Libre"
            }
            ItemRepositorioAbierto(
                identificador = ident,
                titulo = titulo,
                creador = creador,
                etiquetas = etiquetas,
                licencia = licencia
            )
        }
    }

    // Extrae pistas MP3 reproducibles (>= 45 s) del catálogo de metadatos de un ítem abierto (CAT-8)
    fun parsearArchivosRepositorioAbierto(
        rawJson: String,
        urlBaseDescargaHttps: String,
        urlCaratulaHttps: String,
        item: ItemRepositorioAbierto,
        generoRespaldo: String,
        maxPorItem: Int = 2
    ): List<PistaRemota> {
        if (!urlBaseDescargaHttps.startsWith("https://", ignoreCase = true) || maxPorItem <= 0) return emptyList()
        val raiz = LectorJsonPuro(rawJson).leerRaizObjeto() ?: return emptyList()
        val files = raiz["files"] as? List<*> ?: return emptyList()
        val baseLimpia = urlBaseDescargaHttps.trimEnd('/')
        val caratulaSegura = urlCaratulaHttps.takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()
        val salida = mutableListOf<PistaRemota>()
        val titulosVistos = HashSet<String>()

        for (fileRaw in files) {
            if (salida.size >= maxPorItem) break
            val file = fileRaw as? Map<*, *> ?: continue
            val nombre = (file["name"] as? String)?.trim().orEmpty()
            if (nombre.isEmpty() || nombre.startsWith("_") || !nombre.endsWith(".mp3", ignoreCase = true)) continue

            val durMs = parsearDuracionSegundosATextoMs(file["length"] as? String)
            if (durMs < DURACION_COMPLETA_MIN_MS) continue

            val tituloCrudo = (file["title"] as? String)?.trim().orEmpty()
            val tituloLimpio = if (tituloCrudo.isNotEmpty()) {
                tituloCrudo
            } else {
                limpiarNombrePista(nombre)
            }
            val claveTitulo = EtiquetadorGeneroCatalogo.normalizarTexto(tituloLimpio)
            if (claveTitulo.isEmpty() || !titulosVistos.add(claveTitulo)) continue

            val artista = (file["artist"] as? String ?: file["creator"] as? String)
                ?.trim().orEmpty().ifEmpty { item.creador }

            val audioUrl = "$baseLimpia/${codificarRutaPorcentual(nombre)}"
            if (!audioUrl.startsWith("https://", ignoreCase = true)) continue

            val genero = EtiquetadorGeneroCatalogo.resolverGenero(
                generoCrudo = item.etiquetas,
                etiquetasExtras = "$tituloLimpio ${item.titulo}",
                consultaOrigen = generoRespaldo,
                respaldo = generoRespaldo
            )
            val idNum = (abs(item.identificador.hashCode().toLong()) * 31L + abs(nombre.hashCode().toLong())).coerceAtLeast(1L)
            salida += PistaRemota(
                idRemoto = idNum,
                titulo = tituloLimpio,
                artista = artista,
                genero = genero,
                duracionMs = durMs,
                audioUrl = audioUrl,
                caratulaUrl = caratulaSegura,
                licencia = item.licencia
            )
        }
        return salida
    }

    private fun extraerTextoPlano(raw: Any?): String = when (raw) {
        is String -> raw.trim()
        is List<*> -> raw.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }.joinToString(" ")
        else -> ""
    }

    private fun parsearDuracionSegundosATextoMs(raw: String?): Long {
        val limpio = raw?.trim().orEmpty()
        if (limpio.isEmpty()) return 0L
        limpio.toDoubleOrNull()?.let { seg -> return (seg * 1_000.0).toLong().coerceAtLeast(0L) }
        val partes = limpio.split(":").mapNotNull { it.toDoubleOrNull() }
        val segTotales = when (partes.size) {
            2 -> partes[0] * 60.0 + partes[1]
            3 -> partes[0] * 3600.0 + partes[1] * 60.0 + partes[2]
            else -> 0.0
        }
        return (segTotales * 1_000.0).toLong().coerceAtLeast(0L)
    }

    private fun limpiarNombrePista(nombreArchivo: String): String {
        val sinCarpeta = nombreArchivo.substringAfterLast('/')
        val sinExt = sinCarpeta.replace(Regex("\\.mp3$", RegexOption.IGNORE_CASE), "")
        val sinNum = PREFIJO_TRACK_RE.replace(sinExt, "")
        return sinNum.replace('_', ' ').replace(MULTI_ESPACIO_RE, " ").trim()
    }

    private fun codificarRutaPorcentual(rutaRelativa: String): String =
        rutaRelativa.split('/').joinToString("/") { segmento ->
            val sb = StringBuilder()
            for (b in segmento.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xFF
                val seguro = (c in 'A'.code..'Z'.code) ||
                    (c in 'a'.code..'z'.code) ||
                    (c in '0'.code..'9'.code) ||
                    c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
                if (seguro) {
                    sb.append(c.toChar())
                } else {
                    sb.append('%')
                    sb.append(c.toString(16).uppercase(Locale.ROOT).padStart(2, '0'))
                }
            }
            sb.toString()
        }

    private fun parsearListaNubePropia(lista: List<*>, generoRespaldo: String): List<PistaRemota> =
        lista.mapNotNull { elemento ->
            val obj = elemento as? Map<*, *> ?: return@mapNotNull null
            val titulo = (obj["title"] as? String)?.trim().orEmpty()
            val audioUrl = (obj["stream_url"] as? String ?: obj["audio_url"] as? String)?.trim().orEmpty()
            if (titulo.isEmpty() || !audioUrl.startsWith("https://", ignoreCase = true)) return@mapNotNull null

            val artista = (obj["artist"] as? String)?.trim().orEmpty().ifEmpty { "Artista Creative Commons" }
            val genero = (obj["genre"] as? String)?.trim().orEmpty().ifEmpty { generoRespaldo }
            val durMs = (obj["duration_ms"] as? Number)?.toLong()?.coerceAtLeast(1_000L) ?: DURACION_COMPLETA_MIN_MS
            val caratulaUrl = (obj["artwork_url"] as? String)?.trim().orEmpty()
                .takeIf { it.startsWith("https://", ignoreCase = true) }.orEmpty()
            val lic = (obj["license"] as? String)?.trim().orEmpty().ifEmpty { "CC" }
            val rawId = (obj["id"] as? String)?.trim().orEmpty()
            val idNum = (abs(rawId.hashCode().toLong()) * 31L + abs(audioUrl.hashCode().toLong())).coerceAtLeast(1L)

            PistaRemota(
                idRemoto = idNum,
                titulo = titulo,
                artista = artista,
                genero = genero,
                duracionMs = durMs,
                audioUrl = audioUrl,
                caratulaUrl = caratulaUrl,
                licencia = lic
            )
        }

    private fun mapearElemento(obj: Map<*, *>, generoRespaldo: String): PistaRemota? {
        val titulo = (obj["trackName"] as? String ?: obj["title"] as? String)?.trim().orEmpty()
        if (titulo.isEmpty()) return null

        val audioUrl = (obj["previewUrl"] as? String ?: obj["preview"] as? String)?.trim().orEmpty()
        if (!audioUrl.startsWith("https://", ignoreCase = true)) return null

        val artistaObj = obj["artist"] as? Map<*, *>
        val artista = (
            obj["artistName"] as? String
                ?: artistaObj?.get("name") as? String
                ?: ""
            ).trim().ifEmpty { "Artista desconocido" }

        val idRaw = (obj["trackId"] as? Number ?: obj["id"] as? Number)?.toLong()
            ?: (abs(titulo.hashCode().toLong()) * 31L + abs(artista.hashCode().toLong())).coerceAtLeast(1L)

        val genero = (obj["primaryGenreName"] as? String)?.trim().orEmpty()
            .ifEmpty { generoRespaldo.ifBlank { "En línea" } }

        val albumObj = obj["album"] as? Map<*, *>
        val artDirecto = (obj["artworkUrl100"] as? String)?.trim().orEmpty()
            .replace("100x100bb", "600x600bb")
        val artAlbum = (albumObj?.get("cover_big") as? String
            ?: albumObj?.get("cover_medium") as? String)?.trim().orEmpty()
        val caratulaUrl = artDirecto.ifEmpty { artAlbum }
            .takeIf { it.startsWith("https://", ignoreCase = true) }
            .orEmpty()

        return PistaRemota(
            idRemoto = idRaw,
            titulo = titulo,
            artista = artista,
            genero = genero,
            duracionMs = DURACION_MUESTRA_MS,
            audioUrl = audioUrl,
            caratulaUrl = caratulaUrl,
            licencia = "Muestra 30s"
        )
    }

    private class LectorJsonPuro(private val text: String) {
        private var idx = 0

        fun leerRaizObjeto(): Map<String, Any?>? {
            saltarEspacios()
            return leerObjeto()
        }

        fun leerRaizArreglo(): List<Any?>? {
            saltarEspacios()
            return leerArreglo()
        }

        private fun saltarEspacios() {
            while (idx < text.length && text[idx].isWhitespace()) idx += 1
        }

        private fun leerValor(): Any? {
            saltarEspacios()
            if (idx >= text.length) return null
            return when (text[idx]) {
                '{' -> leerObjeto()
                '[' -> leerArreglo()
                '"' -> leerCadena()
                't' -> if (text.startsWith("true", idx)) { idx += 4; true } else null
                'f' -> if (text.startsWith("false", idx)) { idx += 5; false } else null
                'n' -> if (text.startsWith("null", idx)) { idx += 4; null } else null
                else -> leerNumero()
            }
        }

        private fun leerObjeto(): Map<String, Any?>? {
            if (idx >= text.length || text[idx] != '{') return null
            idx += 1
            val mapa = linkedMapOf<String, Any?>()
            while (idx < text.length) {
                saltarEspacios()
                if (idx >= text.length) return null
                if (text[idx] == '}') {
                    idx += 1
                    return mapa
                }
                val clave = leerCadena() ?: return null
                saltarEspacios()
                if (idx >= text.length || text[idx] != ':') return null
                idx += 1
                val valor = leerValor()
                mapa[clave] = valor
                saltarEspacios()
                when {
                    idx < text.length && text[idx] == ',' -> idx += 1
                    idx < text.length && text[idx] == '}' -> Unit
                    else -> return null
                }
            }
            return null
        }

        private fun leerArreglo(): List<Any?>? {
            if (idx >= text.length || text[idx] != '[') return null
            idx += 1
            val lista = mutableListOf<Any?>()
            while (idx < text.length) {
                saltarEspacios()
                if (idx >= text.length) return null
                if (text[idx] == ']') {
                    idx += 1
                    return lista
                }
                lista += leerValor()
                saltarEspacios()
                when {
                    idx < text.length && text[idx] == ',' -> idx += 1
                    idx < text.length && text[idx] == ']' -> Unit
                    else -> return null
                }
            }
            return null
        }

        private fun leerCadena(): String? {
            if (idx >= text.length || text[idx] != '"') return null
            idx += 1
            val sb = StringBuilder()
            while (idx < text.length) {
                val ch = text[idx]
                if (ch == '"') {
                    idx += 1
                    return sb.toString()
                }
                if (ch == '\\' && idx + 1 < text.length) {
                    idx += 1
                    when (val esc = text[idx]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> if (idx + 4 < text.length) {
                            val hex = text.substring(idx + 1, idx + 5).toIntOrNull(16)
                            if (hex != null) {
                                sb.append(hex.toChar())
                                idx += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
                idx += 1
            }
            return null
        }

        private fun leerNumero(): Number? {
            val inicio = idx
            while (idx < text.length && text[idx] in "-+0123456789.eE") idx += 1
            if (idx == inicio) return null
            val token = text.substring(inicio, idx)
            return token.toLongOrNull() ?: token.toDoubleOrNull()
        }
    }
}

// Coordina consultas al catálogo remoto, caché local de respaldo e IDs negativos sin colisión (CAT-2, CAT-3)
class RepositorioCatalogoEnLinea(
    private val remoto: CatalogoRemotoPort,
    private val cache: CacheCatalogoStore
) {
    fun buscarPistas(
        termino: String,
        limite: Int = 24,
        forzarRed: Boolean = false
    ): ResultadoCatalogo {
        val clave = normalizarClave(termino)
        if (clave.isEmpty()) return ResultadoCatalogo.Exito(emptyList(), desdeCache = true)

        val enCacheFresco = if (!forzarRed) cache.cargarFresco(clave)?.takeIf { it.isNotEmpty() } else null
        if (enCacheFresco != null) {
            return ResultadoCatalogo.Exito(enCacheFresco, desdeCache = true)
        }

        val resultado = try {
            remoto.buscar(termino.trim(), limite.coerceIn(1, 50))
        } catch (_: Exception) {
            ResultadoCatalogo.ErrorRed("Sin conexión al catálogo musical en línea.")
        }

        return when (resultado) {
            is ResultadoCatalogo.Exito -> {
                if (resultado.pistas.isNotEmpty()) {
                    cache.guardar(clave, resultado.pistas)
                }
                resultado
            }
            is ResultadoCatalogo.ErrorRed -> {
                val respaldo = cache.cargar(clave)?.takeIf { it.isNotEmpty() }
                if (respaldo != null) {
                    ResultadoCatalogo.Exito(respaldo, desdeCache = true)
                } else {
                    resultado
                }
            }
        }
    }

    fun comoAudioModels(pistas: List<PistaRemota>): List<AudioModel> = pistas.map { pista ->
        AudioModel(
            ruta = pista.audioUrl,
            titulo = pista.titulo,
            duracion = pista.duracionMs.coerceAtLeast(1_000L).toString(),
            albumId = 0L,
            id = -abs(pista.idRemoto).coerceAtLeast(1L),
            artista = pista.artista,
            genero = pista.genero,
            caratulaUrl = pista.caratulaUrl,
            esRemota = true,
            licencia = pista.licencia
        )
    }

    companion object {
        private val DIACRITICOS_RE = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val ESPACIOS_RE = Regex("\\s+")

        fun normalizarClave(raw: String): String = EtiquetadorGeneroCatalogo.normalizarTexto(raw)
    }
}

// Intercala resultados de múltiples fuentes y ordena búsquedas específicas por relevancia y duración (CAT-6, CAT-8, CAT-9)
object AgregadorCatalogoMultifuente {

    private fun firmaPista(pista: PistaRemota): String =
        "${EtiquetadorGeneroCatalogo.normalizarTexto(pista.titulo)}|${EtiquetadorGeneroCatalogo.normalizarTexto(pista.artista)}"

    private fun insertarOActualizarCompleta(
        salida: MutableList<PistaRemota>,
        urlsVistas: HashSet<String>,
        indicePorFirma: HashMap<String, Int>,
        pista: PistaRemota
    ) {
        val urlNorm = pista.audioUrl.trim()
        if (urlNorm.isEmpty()) return
        val firma = firmaPista(pista)
        val idxPrev = indicePorFirma[firma]
        if (idxPrev != null) {
            val prev = salida[idxPrev]
            if (prev.duracionMs < CatalogoJsonParser.DURACION_COMPLETA_MIN_MS &&
                pista.duracionMs >= CatalogoJsonParser.DURACION_COMPLETA_MIN_MS &&
                urlsVistas.add(urlNorm)
            ) {
                salida[idxPrev] = pista
            }
            return
        }
        if (!urlsVistas.add(urlNorm)) return
        indicePorFirma[firma] = salida.size
        salida += pista
    }

    fun intercalarSinDuplicados(
        listasPorFuente: List<List<PistaRemota>>,
        limite: Int
    ): List<PistaRemota> {
        val tope = limite.coerceAtLeast(1)
        val completasPorFuente = listasPorFuente.map { lista ->
            lista.filter { it.duracionMs >= CatalogoJsonParser.DURACION_COMPLETA_MIN_MS }
        }
        val elegibles = if (completasPorFuente.any { it.isNotEmpty() }) {
            completasPorFuente
        } else {
            listasPorFuente
        }

        val resultado = ArrayList<PistaRemota>(tope)
        val urlsVistas = HashSet<String>()
        val indicePorFirma = HashMap<String, Int>()
        val maxLen = elegibles.maxOfOrNull { it.size } ?: 0

        for (i in 0 until maxLen) {
            for (fuente in elegibles) {
                val pista = fuente.getOrNull(i) ?: continue
                insertarOActualizarCompleta(resultado, urlsVistas, indicePorFirma, pista)
                if (resultado.size >= tope) return resultado
            }
        }
        return resultado
    }

    fun clasificarResultadosBusqueda(
        listasPorFuente: List<List<PistaRemota>>,
        consulta: String,
        limite: Int
    ): List<PistaRemota> {
        val tope = limite.coerceAtLeast(1)
        val unicas = ArrayList<PistaRemota>()
        val urlsVistas = HashSet<String>()
        val indicePorFirma = HashMap<String, Int>()
        val maxLen = listasPorFuente.maxOfOrNull { it.size } ?: 0

        for (i in 0 until maxLen) {
            for (fuente in listasPorFuente) {
                val pista = fuente.getOrNull(i) ?: continue
                insertarOActualizarCompleta(unicas, urlsVistas, indicePorFirma, pista)
            }
        }

        val evaluadas = unicas.map { pista ->
            pista to BuscadorMusicalInteligente.puntuarPista(
                titulo = pista.titulo,
                artista = pista.artista,
                genero = pista.genero,
                duracionMs = pista.duracionMs,
                query = consulta
            )
        }
        val completasCoincidentes = evaluadas
            .filter { (p, s) -> s > 0 && p.duracionMs >= CatalogoJsonParser.DURACION_COMPLETA_MIN_MS }
            .sortedByDescending { it.second }
            .map { it.first }
        val muestrasCoincidentes = evaluadas
            .filter { (p, s) -> s > 0 && p.duracionMs < CatalogoJsonParser.DURACION_COMPLETA_MIN_MS }
            .sortedByDescending { it.second }
            .map { it.first }

        val coincidentes = completasCoincidentes + muestrasCoincidentes
        if (coincidentes.isNotEmpty()) return coincidentes.take(tope)

        return unicas
            .filter { it.duracionMs >= CatalogoJsonParser.DURACION_COMPLETA_MIN_MS }
            .ifEmpty { unicas }
            .take(tope)
    }
}

// Combina y filtra listas locales y remotas por origen, título, artista o género sin duplicados (CAT-4, CAT-9)
object CombinadorBiblioteca {

    fun combinarYFiltrar(
        locales: List<AudioModel>,
        remotas: List<AudioModel>,
        filtro: FiltroFuenteBiblioteca,
        query: String
    ): List<AudioModel> {
        val base = when (filtro) {
            FiltroFuenteBiblioteca.LOCAL -> locales
            FiltroFuenteBiblioteca.EN_LINEA -> remotas
            FiltroFuenteBiblioteca.TODO -> fusionarSinDuplicados(locales, remotas)
        }

        if (query.isBlank()) return base
        return base.mapNotNull { cancion ->
            val durMs = cancion.duracion.toLongOrNull() ?: 0L
            val pts = BuscadorMusicalInteligente.puntuarPista(
                titulo = cancion.titulo,
                artista = cancion.artista,
                genero = cancion.genero,
                duracionMs = durMs,
                query = query
            )
            if (pts <= 0) {
                null
            } else {
                Triple(cancion, pts, durMs >= CatalogoJsonParser.DURACION_COMPLETA_MIN_MS)
            }
        }
            .sortedWith(
                compareByDescending<Triple<AudioModel, Int, Boolean>> { it.second }
                    .thenByDescending { it.third }
                    .thenBy { it.first.esRemota }
            )
            .map { it.first }
    }

    fun fusionarSinDuplicados(
        primarias: List<AudioModel>,
        secundarias: List<AudioModel>
    ): List<AudioModel> {
        val salida = ArrayList<AudioModel>(primarias.size + secundarias.size)
        val vistasIds = HashSet<Long>()
        val indicePorFirma = HashMap<String, Int>()

        fun registrar(item: AudioModel) {
            if (item.id != 0L && !vistasIds.add(item.id)) return
            val firma = "${normalizar(item.titulo)}|${normalizar(item.artista)}"
            val idxPrev = indicePorFirma[firma]
            if (idxPrev != null) {
                val prevDur = salida[idxPrev].duracion.toLongOrNull() ?: 0L
                val nuevaDur = item.duracion.toLongOrNull() ?: 0L
                if (prevDur < CatalogoJsonParser.DURACION_COMPLETA_MIN_MS &&
                    nuevaDur >= CatalogoJsonParser.DURACION_COMPLETA_MIN_MS
                ) {
                    salida[idxPrev] = item
                }
                return
            }
            indicePorFirma[firma] = salida.size
            salida += item
        }

        primarias.forEach(::registrar)
        secundarias.forEach(::registrar)
        return salida
    }

    private fun normalizar(texto: String): String = EtiquetadorGeneroCatalogo.normalizarTexto(texto)
}
