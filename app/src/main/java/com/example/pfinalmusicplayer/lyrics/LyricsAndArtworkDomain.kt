package com.example.pfinalmusicplayer.lyrics

// Verso cronológico extraído de una pista sincronizada
data class LineaLetra(
    val tiempoMs: Long,
    val texto: String
)

// Datos de entrada necesarios para consultar letras o carátulas sin acoplar detalles de Android
data class ConsultaMetadatosPista(
    val claveCache: String,
    val titulo: String,
    val artista: String,
    val duracionMs: Long,
    val rutaLocal: String = ""
)

// Limpia nombres de archivo MP3, etiquetas de video/calidad y extrae Artista - Título cuando falta artista (LYR-7)
object NormalizadorConsultaLetras {

    private val EXTENSION_RE = Regex("\\.(mp3|m4a|flac|wav|ogg|aac)$", RegexOption.IGNORE_CASE)
    private val PREFIJO_PISTA_RE = Regex("^\\s*\\d{1,3}\\s*[-._)]\\s*")
    private val ETIQUETAS_RUIDO_RE = Regex(
        "\\s*[(\\[](?:official\\s*(?:music\\s*)?(?:video|audio|lyric\\s*video)|lyric(?:s)?(?:\\s*video)?|video\\s*oficial|letra(?:\\s*oficial)?|audio\\s*oficial|hd|hq|4k|remastered(?:\\s*\\d{4})?|version\\s*\\d+|radio\\s*edit|\\d{2,3}\\s*kbps)[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val FEAT_RE = Regex("\\s*[(\\[]?\\b(?:feat\\.?|ft\\.?)(?:\\s+|\\.)[^)\\]-]+[)\\]]?", RegexOption.IGNORE_CASE)
    private val ESPACIOS_RE = Regex("\\s+")

    data class ParLimpio(val titulo: String, val artista: String)

    fun limpiar(tituloCrudo: String, artistaCrudo: String): ParLimpio {
        var baseTitulo = tituloCrudo.trim()
            .replace(EXTENSION_RE, "")
            .replace('_', ' ')
            .replace(PREFIJO_PISTA_RE, "")
            .replace(ETIQUETAS_RUIDO_RE, "")
            .replace(FEAT_RE, "")
            .replace(ESPACIOS_RE, " ")
            .trim()

        var baseArtista = artistaCrudo.trim()
        val artistaDesconocido = baseArtista.isEmpty() ||
            baseArtista.equals("Artista desconocido", ignoreCase = true) ||
            baseArtista.equals("<unknown>", ignoreCase = true) ||
            baseArtista.equals("Artista Creative Commons", ignoreCase = true)

        if (baseTitulo.contains(" - ")) {
            val partes = baseTitulo.split(" - ", limit = 2)
            val posibleArtista = partes[0].trim()
            val posibleTitulo = partes[1].trim()
            if (posibleArtista.isNotEmpty() && posibleTitulo.isNotEmpty()) {
                if (artistaDesconocido || posibleArtista.equals(baseArtista, ignoreCase = true)) {
                    baseArtista = posibleArtista
                    baseTitulo = posibleTitulo
                }
            }
        } else if (artistaDesconocido) {
            baseArtista = ""
        }

        return ParLimpio(
            titulo = baseTitulo.ifEmpty { tituloCrudo.trim() },
            artista = baseArtista
        )
    }
}

enum class TipoCacheLetras {
    SINCRONIZADA,
    TEXTO_PLANO,
    INSTRUMENTAL,
    NO_ENCONTRADA
}

data class EntradaCacheLetras(
    val tipo: TipoCacheLetras,
    val contenido: String
)

// Resultado validado del puerto de letras
sealed interface ResultadoLetras {
    data class Sincronizadas(
        val lineas: List<LineaLetra>,
        val desdeCache: Boolean,
        val lrcCrudo: String = ""
    ) : ResultadoLetras

    data class TextoPlano(
        val texto: String,
        val desdeCache: Boolean
    ) : ResultadoLetras

    data class Instrumental(val desdeCache: Boolean) : ResultadoLetras

    data class NoEncontradas(val desdeCache: Boolean) : ResultadoLetras

    data class ErrorRed(val mensaje: String) : ResultadoLetras
}

// Puerto propietario del dominio para obtener letras de canciones sin nombres de proveedor
fun interface LetrasPort {
    fun obtenerLetras(consulta: ConsultaMetadatosPista): ResultadoLetras
}

// Puerto de almacenamiento en caché sin conexión para evitar consultas repetidas
interface CacheLetrasStore {
    fun cargar(clave: String): EntradaCacheLetras?
    fun guardar(clave: String, entrada: EntradaCacheLetras)
}

// Imagen descargada opcionalmente en alta resolución para pistas locales
data class CaratulaRemota(
    val bytesImagen: ByteArray,
    val fuente: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CaratulaRemota) return false
        return fuente == other.fuente && bytesImagen.contentEquals(other.bytesImagen)
    }

    override fun hashCode(): Int = 31 * bytesImagen.contentHashCode() + fuente.hashCode()
}

// Puerto propietario del dominio para enriquecer carátulas locales desde red
fun interface CaratulaRemotaPort {
    fun buscarCaratula(consulta: ConsultaMetadatosPista): CaratulaRemota?
}

// Analizador puro de archivos y bloques de texto LRC (mm:ss.xx / mm:ss.xxx y marcas múltiples)
object LrcParser {

    private val MARCA_TIEMPO_RE = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")

    fun parsear(lrcCrudo: String): List<LineaLetra> {
        if (lrcCrudo.isBlank()) return emptyList()
        val extraidas = mutableListOf<LineaLetra>()

        for (lineaBruta in lrcCrudo.lineSequence()) {
            val marcas = MARCA_TIEMPO_RE.findAll(lineaBruta).toList()
            if (marcas.isEmpty()) continue
            val textoLimpio = MARCA_TIEMPO_RE.replace(lineaBruta, "").trim()
            if (textoLimpio.isEmpty()) continue

            for (marca in marcas) {
                val mins = marca.groupValues[1].toLongOrNull() ?: continue
                val segs = marca.groupValues[2].toLongOrNull() ?: continue
                val fracc = normalizarMilisegundos(marca.groupValues.getOrNull(3).orEmpty())
                val totalMs = mins * 60_000L + segs * 1_000L + fracc
                extraidas += LineaLetra(totalMs, textoLimpio)
            }
        }
        return extraidas.sortedBy { it.tiempoMs }
    }

    // Devuelve el índice de la línea activa cuyo tiempo es <= posicionMs, o -1 antes de empezar
    fun indiceActivo(lineas: List<LineaLetra>, posicionMs: Long): Int {
        if (lineas.isEmpty() || posicionMs < lineas.first().tiempoMs) return -1
        var candidato = 0
        for (idx in lineas.indices) {
            if (lineas[idx].tiempoMs <= posicionMs) {
                candidato = idx
            } else {
                break
            }
        }
        return candidato
    }

    private fun normalizarMilisegundos(raw: String): Long = when (raw.length) {
        0 -> 0L
        1 -> (raw.toLongOrNull() ?: 0L) * 100L
        2 -> (raw.toLongOrNull() ?: 0L) * 10L
        else -> raw.take(3).toLongOrNull() ?: 0L
    }
}

// Coordina caché local y puerto remoto de letras, sin almacenar errores ni bloquear reintentos
class RepositorioLetras(
    private val remoto: LetrasPort,
    private val cache: CacheLetrasStore
) {
    fun obtener(consulta: ConsultaMetadatosPista, forzarRed: Boolean = false): ResultadoLetras {
        if (!forzarRed) {
            cache.cargar(consulta.claveCache)?.let { guardada ->
                if (guardada.tipo != TipoCacheLetras.NO_ENCONTRADA) {
                    decodificarCache(guardada)?.let { return it }
                }
            }
        }

        val resultado = try {
            remoto.obtenerLetras(consulta)
        } catch (_: Exception) {
            ResultadoLetras.ErrorRed("No se pudo conectar para obtener la letra.")
        }

        codificarCache(resultado)?.let { cache.guardar(consulta.claveCache, it) }
        return resultado
    }

    fun guardarAsociacionManual(claveCache: String, resultado: ResultadoLetras) {
        if (claveCache.isBlank()) return
        codificarCache(resultado)?.let { cache.guardar(claveCache, it) }
    }

    private fun decodificarCache(entrada: EntradaCacheLetras): ResultadoLetras? = when (entrada.tipo) {
        TipoCacheLetras.SINCRONIZADA -> {
            val lineas = LrcParser.parsear(entrada.contenido)
            if (lineas.isEmpty()) null else ResultadoLetras.Sincronizadas(lineas, true, entrada.contenido)
        }
        TipoCacheLetras.TEXTO_PLANO ->
            if (entrada.contenido.isBlank()) null else ResultadoLetras.TextoPlano(entrada.contenido, true)
        TipoCacheLetras.INSTRUMENTAL -> ResultadoLetras.Instrumental(true)
        TipoCacheLetras.NO_ENCONTRADA -> null
    }

    private fun codificarCache(res: ResultadoLetras): EntradaCacheLetras? = when (res) {
        is ResultadoLetras.Sincronizadas -> EntradaCacheLetras(TipoCacheLetras.SINCRONIZADA, res.lrcCrudo)
        is ResultadoLetras.TextoPlano -> EntradaCacheLetras(TipoCacheLetras.TEXTO_PLANO, res.texto)
        is ResultadoLetras.Instrumental -> EntradaCacheLetras(TipoCacheLetras.INSTRUMENTAL, "")
        is ResultadoLetras.NoEncontradas -> null
        is ResultadoLetras.ErrorRed -> null
    }
}

// Coordina la búsqueda opcional de carátula HD con degradación segura ante fallos
class BuscadorCaratulaHd(private val puerto: CaratulaRemotaPort) {
    fun buscar(consulta: ConsultaMetadatosPista): CaratulaRemota? {
        if (consulta.titulo.isBlank()) return null
        return try {
            puerto.buscarCaratula(consulta)?.takeIf { it.bytesImagen.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }
}

// Estado del botón de carátula según si la pista usa una imagen personalizada o la original
enum class EstadoAccionCaratula {
    BUSCAR_HD,
    RESTAURAR_ORIGINAL
}

// Puerto de persistencia local para carátulas personalizadas descargadas
interface AlmacenCaratulaPersonalizada {
    fun tienePersonalizada(clave: String): Boolean
    fun guardarPersonalizada(clave: String, bytes: ByteArray): Boolean
    fun restaurarOriginal(clave: String): Boolean
}

// Gestiona el ciclo completo de aplicar una carátula HD y revertir a la portada original (LYR-6)
class GestorCaratulaPersonalizada(
    private val almacen: AlmacenCaratulaPersonalizada,
    private val buscador: BuscadorCaratulaHd
) {
    fun estadoActual(clave: String): EstadoAccionCaratula =
        if (clave.isNotBlank() && almacen.tienePersonalizada(clave)) {
            EstadoAccionCaratula.RESTAURAR_ORIGINAL
        } else {
            EstadoAccionCaratula.BUSCAR_HD
        }

    fun descargarYAplicar(consulta: ConsultaMetadatosPista): CaratulaRemota? {
        if (consulta.claveCache.isBlank()) return null
        val encontrada = buscador.buscar(consulta) ?: return null
        return if (almacen.guardarPersonalizada(consulta.claveCache, encontrada.bytesImagen)) {
            encontrada
        } else {
            null
        }
    }

    fun restaurar(clave: String): Boolean =
        clave.isNotBlank() && almacen.tienePersonalizada(clave) && almacen.restaurarOriginal(clave)
}
