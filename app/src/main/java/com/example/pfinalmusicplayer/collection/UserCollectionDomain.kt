package com.example.pfinalmusicplayer.collection

import com.example.pfinalmusicplayer.AudioModel
import java.text.Normalizer
import java.util.Locale

// Playlist personalizada creada por el oyente con soporte mixto para pistas locales y de la nube
data class ListaReproduccionUsuario(
    val id: String,
    val nombre: String,
    val pistas: List<AudioModel>,
    val creadaEnMs: Long
)

// Puerto de persistencia de favoritos y playlists sin acoplamiento al sistema operativo ni librerías externas
interface AlmacenColeccionStore {
    fun cargarJson(): String?
    fun guardarJson(json: String)
}

// Gestor puro de favoritos y playlists personalizadas (FAV-1..FAV-3)
class GestorColeccionMusical(
    private val store: AlmacenColeccionStore,
    private val relojMs: () -> Long = { System.currentTimeMillis() }
) {
    private val favoritos = mutableListOf<AudioModel>()
    private val listas = mutableListOf<ListaReproduccionUsuario>()
    private var secuenciaLista = 1L

    init {
        recargar()
    }

    fun recargar() {
        favoritos.clear()
        listas.clear()
        val crudo = store.cargarJson()?.takeIf { it.isNotBlank() } ?: return
        val estado = SerializadorColeccionPuro.deserializar(crudo) ?: return
        favoritos.addAll(estado.first)
        listas.addAll(estado.second)
        secuenciaLista = (listas.size + 1).toLong()
    }

    fun obtenerFavoritos(): List<AudioModel> = favoritos.toList()

    fun obtenerListas(): List<ListaReproduccionUsuario> = listas.toList()

    fun esFavorita(cancion: AudioModel): Boolean =
        favoritos.any { mismaCancion(it, cancion) }

    // Alterna favorito conservando metadatos completos de nube o dispositivo; devuelve true si quedó marcada
    fun alternarFavorito(cancion: AudioModel): Boolean {
        val idx = favoritos.indexOfFirst { mismaCancion(it, cancion) }
        val nuevoEstado = if (idx >= 0) {
            favoritos.removeAt(idx)
            false
        } else {
            favoritos.add(0, cancion)
            true
        }
        persistir()
        return nuevoEstado
    }

    fun establecerFavorito(cancion: AudioModel, activo: Boolean): Boolean {
        val yaEsta = esFavorita(cancion)
        if (activo && !yaEsta) {
            favoritos.add(0, cancion)
            persistir()
        } else if (!activo && yaEsta) {
            favoritos.removeAll { mismaCancion(it, cancion) }
            persistir()
        }
        return activo
    }

    fun crearLista(nombreCrudo: String, pistasIniciales: List<AudioModel> = emptyList()): ListaReproduccionUsuario? {
        val limpio = nombreCrudo.trim().take(60)
        if (limpio.isEmpty()) return null
        val sinDuplicados = mutableListOf<AudioModel>()
        pistasIniciales.forEach { p ->
            if (sinDuplicados.none { mismaCancion(it, p) }) sinDuplicados += p
        }
        val ahora = relojMs()
        val idUnico = "pl_${ahora}_${secuenciaLista++}"
        val nueva = ListaReproduccionUsuario(
            id = idUnico,
            nombre = limpio,
            pistas = sinDuplicados,
            creadaEnMs = ahora
        )
        listas.add(0, nueva)
        persistir()
        return nueva
    }

    fun eliminarLista(idLista: String): Boolean {
        val eliminada = listas.removeAll { it.id == idLista }
        if (eliminada) persistir()
        return eliminada
    }

    fun agregarALista(idLista: String, cancion: AudioModel): Boolean {
        val idx = listas.indexOfFirst { it.id == idLista }
        if (idx < 0) return false
        val actual = listas[idx]
        if (actual.pistas.any { mismaCancion(it, cancion) }) return false
        listas[idx] = actual.copy(pistas = actual.pistas + cancion)
        persistir()
        return true
    }

    fun quitarDeLista(idLista: String, cancion: AudioModel): Boolean {
        val idx = listas.indexOfFirst { it.id == idLista }
        if (idx < 0) return false
        val actual = listas[idx]
        val filtradas = actual.pistas.filterNot { mismaCancion(it, cancion) }
        if (filtradas.size == actual.pistas.size) return false
        listas[idx] = actual.copy(pistas = filtradas)
        persistir()
        return true
    }

    fun obtenerLista(idLista: String): ListaReproduccionUsuario? =
        listas.firstOrNull { it.id == idLista }

    private fun persistir() {
        store.guardarJson(SerializadorColeccionPuro.serializar(favoritos, listas))
    }

    companion object {
        private val DIACRITICOS_RE = Regex("\\p{InCombiningDiacriticalMarks}+")

        fun mismaCancion(a: AudioModel, b: AudioModel): Boolean {
            if (a.id != 0L && b.id != 0L && a.id == b.id) return true
            if (a.ruta.isNotBlank() && b.ruta.isNotBlank() && a.ruta.equals(b.ruta, ignoreCase = true)) return true
            val firmaA = "${normalizar(a.titulo)}|${normalizar(a.artista)}"
            val firmaB = "${normalizar(b.titulo)}|${normalizar(b.artista)}"
            return a.titulo.isNotBlank() && firmaA == firmaB
        }

        private fun normalizar(s: String): String {
            val sinTildes = DIACRITICOS_RE.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "")
            return sinTildes.lowercase(Locale.ROOT).trim()
        }
    }
}

// Serializador JSON puro en Kotlin sin dependencias de Android para pruebas JVM directas
object SerializadorColeccionPuro {

    fun serializar(
        favoritos: List<AudioModel>,
        listas: List<ListaReproduccionUsuario>
    ): String {
        val favsJson = favoritos.joinToString(",", "[", "]") { serializarCancion(it) }
        val listasJson = listas.joinToString(",", "[", "]") { pl ->
            val pistasJson = pl.pistas.joinToString(",", "[", "]") { serializarCancion(it) }
            """{"id":"${esc(pl.id)}","nombre":"${esc(pl.nombre)}","creadaEnMs":${pl.creadaEnMs},"pistas":$pistasJson}"""
        }
        return """{"favoritos":$favsJson,"listas":$listasJson}"""
    }

    fun deserializar(rawJson: String): Pair<List<AudioModel>, List<ListaReproduccionUsuario>>? {
        val raiz = LectorJson(rawJson).leerRaizObjeto() ?: return null
        val favs = (raiz["favoritos"] as? List<*>)
            ?.mapNotNull { mapearCancion(it as? Map<*, *>) }
            .orEmpty()
        val listas = (raiz["listas"] as? List<*>)
            ?.mapNotNull { item ->
                val obj = item as? Map<*, *> ?: return@mapNotNull null
                val id = (obj["id"] as? String)?.trim().orEmpty()
                val nombre = (obj["nombre"] as? String)?.trim().orEmpty()
                if (id.isEmpty() || nombre.isEmpty()) return@mapNotNull null
                val creada = (obj["creadaEnMs"] as? Number)?.toLong() ?: 0L
                val pistas = (obj["pistas"] as? List<*>)
                    ?.mapNotNull { mapearCancion(it as? Map<*, *>) }
                    .orEmpty()
                ListaReproduccionUsuario(id = id, nombre = nombre, pistas = pistas, creadaEnMs = creada)
            }
            .orEmpty()
        return favs to listas
    }

    private fun serializarCancion(c: AudioModel): String =
        """{"ruta":"${esc(c.ruta)}","titulo":"${esc(c.titulo)}","duracion":"${esc(c.duracion)}","albumId":${c.albumId},"id":${c.id},"artista":"${esc(c.artista)}","genero":"${esc(c.genero)}","caratulaUrl":"${esc(c.caratulaUrl)}","esRemota":${c.esRemota},"licencia":"${esc(c.licencia)}"}"""

    private fun mapearCancion(obj: Map<*, *>?): AudioModel? {
        if (obj == null) return null
        val titulo = (obj["titulo"] as? String)?.trim().orEmpty()
        val ruta = (obj["ruta"] as? String)?.trim().orEmpty()
        if (titulo.isEmpty() && ruta.isEmpty()) return null
        return AudioModel(
            ruta = ruta,
            titulo = titulo.ifEmpty { "Sin título" },
            duracion = (obj["duracion"] as? String)?.trim().orEmpty().ifEmpty { "0" },
            albumId = (obj["albumId"] as? Number)?.toLong() ?: 0L,
            id = (obj["id"] as? Number)?.toLong() ?: 0L,
            artista = (obj["artista"] as? String)?.trim().orEmpty().ifEmpty { "Artista desconocido" },
            genero = (obj["genero"] as? String)?.trim().orEmpty(),
            caratulaUrl = (obj["caratulaUrl"] as? String)?.trim().orEmpty(),
            esRemota = obj["esRemota"] as? Boolean ?: ruta.startsWith("https://", ignoreCase = true),
            licencia = (obj["licencia"] as? String)?.trim().orEmpty()
        )
    }

    private fun esc(s: String): String = buildString(s.length + 4) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private class LectorJson(private val text: String) {
        private var idx = 0

        fun leerRaizObjeto(): Map<String, Any?>? {
            saltarEspacios()
            return leerObjeto()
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
                if (text[idx] == '}') { idx += 1; return mapa }
                val clave = leerCadena() ?: return null
                saltarEspacios()
                if (idx >= text.length || text[idx] != ':') return null
                idx += 1
                mapa[clave] = leerValor()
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
                if (text[idx] == ']') { idx += 1; return lista }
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
                if (ch == '"') { idx += 1; return sb.toString() }
                if (ch == '\\' && idx + 1 < text.length) {
                    idx += 1
                    when (val e = text[idx]) {
                        '"', '\\', '/' -> sb.append(e)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> if (idx + 4 < text.length) {
                            text.substring(idx + 1, idx + 5).toIntOrNull(16)?.let {
                                sb.append(it.toChar())
                                idx += 4
                            }
                        }
                        else -> sb.append(e)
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
