package com.example.pfinalmusicplayer.dj

import com.example.pfinalmusicplayer.StudioPreset
import java.text.Normalizer
import java.util.Locale

// Adaptador determinista offline en español: controla biblioteca, audio, recomendaciones y consultas generales
class AdaptadorDjLocal : AsistenteMusicalPort {

    override fun interpretar(consulta: ConsultaDj): ResultadoDj {
        val limpio = normalizar(consulta.mensaje)
        if (limpio.isBlank()) {
            return ResultadoDj.Exito(CoordinadorAiDj.EJEMPLOS_USO, AccionDj.SoloResponder)
        }
        return interpretarCompuesta(consulta) ?: interpretarOrden(limpio, consulta)
    }

    // Interpreta una sola orden ya normalizada: de las reglas más específicas a la búsqueda de pista
    private fun interpretarOrden(limpio: String, consulta: ConsultaDj): ResultadoDj {
        val tokens = limpio.split(" ")

        interpretarAsesoriaYConversacion(limpio, tokens, consulta)?.let { return it }
        interpretarFuncionesEstudio(limpio, tokens, consulta)?.let { return it }
        interpretarBusquedaCatalogo(limpio, tokens)?.let { return it }
        interpretarRecomendacionYGenero(limpio, tokens, consulta)?.let { return it }
        interpretarPerfilAcustico(limpio, tokens)?.let { return it }
        interpretarGraves(limpio, tokens, consulta.gravesPorciento)?.let { return it }
        interpretarVelocidad(limpio, tokens)?.let { return it }
        interpretarModos(tokens, consulta)?.let { return it }
        interpretarTransporte(limpio, tokens)?.let { return it }
        interpretarInfoBiblioteca(limpio, tokens, consulta)?.let { return it }
        interpretarBusquedaPista(limpio, consulta)?.let { return it }

        return ResultadoDj.Exito(
            "No reconocí esa orden. ${CoordinadorAiDj.EJEMPLOS_USO}",
            AccionDj.SoloResponder
        )
    }

    // Orden compuesta («pausa y sube los graves», «pausa, sube los graves»): ejecuta todas las partes en
    // orden solo si cada una empieza con un verbo y se reconoce; si no, la frase se interpreta completa (AIDJ-26)
    private fun interpretarCompuesta(consulta: ConsultaDj): ResultadoDj? {
        val partes = SEPARADOR_CLAUSULAS_RE.split(consulta.mensaje)
            .map { normalizar(it) }
            .flatMap { it.split(CONECTORES_RE) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (partes.size !in 2..MAX_PARTES_COMPUESTAS) return null
        if (partes.any { it.substringBefore(' ') !in VERBOS_INICIO_ORDEN }) return null

        val exitos = partes.map { interpretarOrden(it, consulta) }
            .filterIsInstance<ResultadoDj.Exito>()
            .filter { it.accion != AccionDj.SoloResponder }
        if (exitos.size != partes.size) return null

        val acciones = exitos.flatMap { listOf(it.accion) + it.accionesAdicionales }
        return ResultadoDj.Exito(
            textoRespuesta = exitos.joinToString(" ") { it.textoRespuesta },
            accion = acciones.first(),
            accionesAdicionales = acciones.drop(1)
        )
    }

    // Funciones del estudio que también ofrece la nube: letra, carátula HD, espectro y favoritos (AIDJ-25)
    private fun interpretarFuncionesEstudio(limpio: String, tokens: List<String>, consulta: ConsultaDj): ResultadoDj? {
        val mencionaFuncion = tokens.any { it in PALABRAS_FUNCION_ESTUDIO || it.startsWith("favorit") } ||
            limpio.contains("onda suave") || limpio.contains("onda en vivo")
        if (!mencionaFuncion) return null
        // «pon La Letra Perdida» pide una pista de la biblioteca, no abrir la letra
        pistaPedidaPorTitulo(limpio, consulta)?.let { return it }

        val apagar = contieneVerbo(tokens, VERBOS_CERRAR)
        if (tokens.any { it == "letra" || it == "letras" || it == "lyrics" || it == "karaoke" } &&
            !limpio.contains("sin letra")
        ) {
            if (apagar) {
                return ResultadoDj.Exito("La letra se cierra con el botón de su panel.", AccionDj.SoloResponder)
            }
            return ResultadoDj.Exito("Abriendo la letra sincronizada.", AccionDj.MostrarLetraSincronizada)
        }
        if (tokens.any { it == "caratula" || it == "portada" }) {
            val restaurar = tokens.any { it in VERBOS_RESTAURAR }
            val texto = if (restaurar) "Restaurando la portada original." else "Buscando la carátula en alta definición."
            return ResultadoDj.Exito(texto, AccionDj.GestionarCaratulaHd(restaurarOriginal = restaurar))
        }
        if (tokens.any { it == "espectro" || it == "visualizador" } ||
            limpio.contains("onda suave") || limpio.contains("onda en vivo")
        ) {
            val suave = apagar || tokens.any { it == "suave" || it == "simple" }
            val texto = if (suave) "Onda suave activada." else "Espectro en vivo activado."
            return ResultadoDj.Exito(texto, AccionDj.AlternarEspectro(fftVivo = !suave))
        }
        return interpretarFavorito(limpio, tokens)
    }

    // Guarda o quita la canción actual de Favoritos; «pon mis favoritas» o «la lista de favoritos» se refieren
    // a la colección y no a la pista que suena, así que no cambian nada (AIDJ-25)
    private fun interpretarFavorito(limpio: String, tokens: List<String>): ResultadoDj? {
        if (tokens.none { it.startsWith("favorit") }) return null
        val quitar = tokens.any { it in VERBOS_QUITAR_FAVORITO }
        val agregar = tokens.any { it in VERBOS_AGREGAR_FAVORITO } ||
            (tokens.any { it in VERBOS_PONER_EN_FAVORITOS } && DESTINO_FAVORITOS_RE.containsMatchIn(limpio))
        if (!quitar && !agregar) return null

        val hablaDeLaPista = tokens.any { it in REFERENCIAS_PISTA_ACTUAL }
        val hablaDeLaColeccion = tokens.any { it in REFERENCIAS_COLECCION } ||
            (tokens.contains("mis") && !LUGAR_FAVORITOS_RE.containsMatchIn(limpio))
        if (hablaDeLaColeccion && !hablaDeLaPista) return null

        val texto = if (quitar) "Quité la canción de Favoritos." else "Guardé la canción en Favoritos."
        return ResultadoDj.Exito(texto, AccionDj.AlternarFavoritoActual(activo = !quitar))
    }

    // Pista de la biblioteca pedida por un título que contiene palabras de funciones («La Letra Perdida»)
    private fun pistaPedidaPorTitulo(limpio: String, consulta: ConsultaDj): ResultadoDj? {
        val prefijo = DISPARADORES_PISTA.firstOrNull { limpio.startsWith("$it ") } ?: return null
        val termino = limpio.removePrefix(prefijo).trim()
        val palabrasPropias = termino.split(" ").filter { it !in PALABRAS_VACIAS_TITULO && it !in PALABRAS_FUNCION_ESTUDIO }
        if (palabrasPropias.isEmpty()) return null
        val pista = consulta.canciones
            .mapNotNull { cancion -> puntearCoincidencia(cancion, termino)?.takeIf { it >= 3 }?.let { it to cancion } }
            .maxByOrNull { it.first }
            ?.second
            ?: return null
        return ResultadoDj.Exito(
            "Reproduciendo \"${pista.titulo}\" de ${pista.artista}.",
            AccionDj.ReproducirPista(pista.indice)
        )
    }

    // Búsqueda en el catálogo en línea con el término en medio («busca lofi en el catálogo en línea») (AIDJ-25)
    private fun interpretarBusquedaCatalogo(limpio: String, tokens: List<String>): ResultadoDj? {
        val mencionaCatalogo = tokens.any { it == "catalogo" || it == "online" } || limpio.contains("en linea")
        if (!mencionaCatalogo) return null
        // «recomiéndame algo parecido del catálogo» lo resuelve la recomendación, que conoce los géneros
        if (tokens.any { it in VERBOS_RECOMENDACION } || EXPRESIONES_SIMILITUD.any { limpio.contains(it) }) return null

        var termino = " $limpio "
        FRASES_CATALOGO.forEach { termino = termino.replace(" $it ", " ") }
        termino = termino.trim()
        val disparador = DISPARADORES_BUSQUEDA_CATALOGO.firstOrNull { termino == it || termino.startsWith("$it ") }
        if (disparador != null) termino = termino.removePrefix(disparador).trim()
        termino = termino.split(" ").dropWhile { it in RELLENO_INICIAL_CATALOGO }.joinToString(" ")
        if (termino.isBlank()) return null

        return ResultadoDj.Exito(
            "Buscando \"$termino\" en el catálogo en línea para reproducirlo.",
            AccionDj.BuscarEnCatalogoEnLinea(termino, true)
        )
    }

    private fun interpretarAsesoriaYConversacion(
        limpio: String,
        tokens: List<String>,
        consulta: ConsultaDj
    ): ResultadoDj? {
        if (tokens.any { it == "ayuda" || it == "comandos" } ||
            limpio.contains("que puedes hacer") ||
            limpio.contains("como funcionas") ||
            limpio.contains("quien eres")
        ) {
            return ResultadoDj.Exito(
                "Soy Velvet DJ. Puedo reproducir tu música, recomendar canciones o explorar nuevos géneros en línea, ajustar los 5 filtros del ecualizador/graves, activar aleatorio o velocidad y leer respuestas en voz alta.",
                AccionDj.SoloResponder
            )
        }

        val pideConsejoPerfil = limpio.contains("que perfil") ||
            limpio.contains("que ecualizador") ||
            limpio.contains("que eq") ||
            limpio.contains("perfil me recomiendas") ||
            limpio.contains("mejorar el sonido") ||
            limpio.contains("mejora el sonido")
        if (pideConsejoPerfil) {
            val actual = consulta.canciones.getOrNull(consulta.indiceActual)
            val sugerencia = when {
                limpio.contains("estudiar") || limpio.contains("dormir") || limpio.contains("leer") || limpio.contains("concentrar") ->
                    "Para estudiar o relajarte te sugiero el perfil Nocturno con graves bajos (15–25 %) para que no fatigue el oído."
                limpio.contains("fiesta") || limpio.contains("entrenar") || limpio.contains("gym") || limpio.contains("baile") ->
                    "Para energía o fiesta te conviene el perfil Bajos con refuerzo entre 60 % y 80 %."
                limpio.contains("voz") || limpio.contains("cant") || limpio.contains("podcast") || limpio.contains("acust") ->
                    "Si quieres priorizar voces claras e instrumentos suaves, prueba el perfil Vocal."
                actual != null -> {
                    val g = normalizar(actual.genero)
                    when {
                        g.contains("rock") || g.contains("metal") ->
                            "Para \"${actual.titulo}\" (${actual.genero}) va ideal el perfil Rock para destacar guitarras y batería."
                        g.contains("electr") || g.contains("dance") || g.contains("hip") ->
                            "Para \"${actual.titulo}\" te recomiendo el perfil Bajos alrededor del 55 %."
                        else ->
                            "Para \"${actual.titulo}\" puedes probar Pop (equilibrado) o Nocturno si buscas un sonido más cálido."
                    }
                }
                else -> "Para escucha versátil te recomiendo Pop, o Nocturno si buscas suavidad. Dime \"perfil rock\" o \"perfil bajos\" cuando quieras aplicarlo."
            }
            return ResultadoDj.Exito(sugerencia, AccionDj.SoloResponder)
        }

        if (tokens.any { it in SALUDOS } && tokens.size <= 4) {
            val extra = consulta.canciones.getOrNull(consulta.indiceActual)
                ?.let { " Ahora suena \"${it.titulo}\" de ${it.artista}." }
                .orEmpty()
            return ResultadoDj.Exito(
                "¡Hola! Estoy listo para controlar tu música o recomendarte temas por género.$extra ¿Qué te gustaría escuchar?",
                AccionDj.SoloResponder
            )
        }
        return null
    }

    private fun interpretarRecomendacionYGenero(
        limpio: String,
        tokens: List<String>,
        consulta: ConsultaDj
    ): ResultadoDj? {
        val esBusquedaDirectaEnLinea = DISPARADORES_CATALOGO.any { limpio.startsWith("$it ") }
        if (esBusquedaDirectaEnLinea) {
            val prefijo = DISPARADORES_CATALOGO.first { limpio.startsWith("$it ") }
            val termino = limpio.removePrefix(prefijo).trim()
            if (termino.isNotBlank()) {
                return ResultadoDj.Exito(
                    "Buscando \"$termino\" en el catálogo en línea para reproducirlo.",
                    AccionDj.BuscarEnCatalogoEnLinea(termino, true)
                )
            }
        }

        val pideRecomendacion = tokens.any { it in VERBOS_RECOMENDACION } ||
            EXPRESIONES_SIMILITUD.any { limpio.contains(it) } ||
            (tokens.any { it in MARCAS_CATALOGO } && detectarGeneroEnTexto(limpio, tokens) != null)
        if (!pideRecomendacion) return null

        val actual = consulta.canciones.getOrNull(consulta.indiceActual)
        val generoExplicitado = detectarGeneroEnTexto(limpio, tokens)
        val pideMismoEstilo = EXPRESIONES_SIMILITUD.any { limpio.contains(it) } ||
            limpio.contains("de ese") ||
            limpio.contains("de este")

        val objetivoGenero = when {
            generoExplicitado != null -> generoExplicitado
            pideMismoEstilo && actual != null ->
                actual.genero.takeIf { it.isNotBlank() }?.let { normalizar(it) }
                    ?: inferirEstiloDesdePista(actual)
            actual != null ->
                actual.genero.takeIf { it.isNotBlank() }?.let { normalizar(it) }
                    ?: inferirEstiloDesdePista(actual)
            else -> "chill electronic"
        }

        val candidataLocal = buscarOtraPistaCompatible(consulta, objetivoGenero, actual)
        if (candidataLocal != null) {
            val detalleGenero = candidataLocal.genero.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            return ResultadoDj.Exito(
                "Te recomiendo \"${candidataLocal.titulo}\" de ${candidataLocal.artista}$detalleGenero. La pongo ahora.",
                AccionDj.ReproducirPista(candidataLocal.indice)
            )
        }

        val terminoBusqueda = construirConsultaCatalogo(objetivoGenero, actual, pideMismoEstilo && generoExplicitado == null)
        val consejoPreset = sugerirEtiquetaPreset(objetivoGenero)
        val descripcion = if (actual != null && pideMismoEstilo && generoExplicitado == null) {
            val etiquetaGenero = actual.genero.ifBlank { objetivoGenero }
            "Solo veo esa pista en este momento; busco música de estilo $etiquetaGenero en el catálogo en línea (va muy bien con perfil $consejoPreset)."
        } else {
            "Busco recomendaciones de $objetivoGenero en el catálogo en línea (te sugiero acompañarlo con perfil $consejoPreset)."
        }
        return ResultadoDj.Exito(
            descripcion,
            AccionDj.BuscarEnCatalogoEnLinea(terminoBusqueda, true)
        )
    }

    private fun buscarOtraPistaCompatible(
        consulta: ConsultaDj,
        objetivoGenero: String,
        actual: CancionResumen?
    ): CancionResumen? {
        val otras = consulta.canciones.filter { it.indice != consulta.indiceActual }
        if (otras.isEmpty()) return null

        val claves = expandirSinónimosGenero(objetivoGenero)
        val porGenero = otras.firstOrNull { pista ->
            val g = normalizar(pista.genero)
            g.isNotBlank() && claves.any { g.contains(it) }
        }
        if (porGenero != null) return porGenero

        if (actual != null && actual.artista.isNotBlank() && !actual.artista.equals("Artista desconocido", ignoreCase = true)) {
            val artistaNorm = normalizar(actual.artista)
            otras.firstOrNull { normalizar(it.artista).contains(artistaNorm) }?.let { return it }
        }

        return otras.firstOrNull { pista ->
            val combinado = "${normalizar(pista.titulo)} ${normalizar(pista.artista)}"
            claves.any { combinado.contains(it) }
        }
    }

    private fun construirConsultaCatalogo(
        objetivoGenero: String,
        actual: CancionResumen?,
        porSimilitud: Boolean
    ): String {
        if (porSimilitud && actual != null) {
            val generoValido = actual.genero.trim()
                .takeIf { it.isNotEmpty() && !it.equals("En línea", ignoreCase = true) }
            val artistaValido = actual.artista.trim()
                .takeIf { it.isNotEmpty() && !it.equals("Artista desconocido", ignoreCase = true) }
            if (generoValido != null) return "$generoValido music"
            if (artistaValido != null) return artistaValido
        }
        return MAPA_CONSULTA_GENERO[objetivoGenero] ?: objetivoGenero
    }

    private fun detectarGeneroEnTexto(limpio: String, tokens: List<String>): String? {
        if (tokens.contains("rock")) return "rock"
        if (tokens.contains("pop")) return "pop"
        if (tokens.any { it.startsWith("electr") || it == "dance" || it == "edm" || it == "techno" || it == "house" }) return "electronic"
        if (tokens.any { it == "jazz" || it == "blues" }) return "jazz"
        if (tokens.any {
                it == "lofi" || it == "chill" || it.startsWith("relaj") || it == "relax" || it == "estudiar" ||
                    it == "ambient" || it == "tranquila" || it == "tranquilo" || it.startsWith("calma") || it == "suave"
            }
        ) return "lofi chill"
        if (tokens.any { it.startsWith("latin") || it == "reggaeton" || it == "salsa" || it == "cumbia" || it == "bachata" }) return "latin"
        if (tokens.any { it.startsWith("clasic") || it == "piano" || it == "instrumental" }) return "classical"
        if (limpio.contains("hip hop") || tokens.contains("rap") || tokens.contains("trap")) return "hip hop"
        if (tokens.any { it == "indie" || it == "alternativo" || it == "alternativa" }) return "indie"
        if (tokens.any { it == "fiesta" || it == "entrenar" || it == "energia" || it == "gym" }) return "dance"
        return null
    }

    private fun inferirEstiloDesdePista(pista: CancionResumen): String {
        val combinado = normalizar("${pista.titulo} ${pista.artista} ${pista.genero}")
        return detectarGeneroEnTexto(combinado, combinado.split(" "))
            ?: pista.artista.takeIf { !it.equals("Artista desconocido", ignoreCase = true) }?.let { normalizar(it) }
            ?: "electronic chill"
    }

    private fun expandirSinónimosGenero(objetivo: String): List<String> = when (objetivo) {
        "electronic" -> listOf("electr", "dance", "edm", "house", "techno", "synth")
        "lofi chill" -> listOf("lofi", "chill", "ambient", "relax", "study")
        "classical" -> listOf("clasic", "classical", "piano", "instrumental", "soundtrack")
        "latin" -> listOf("latin", "urbano", "pop latino", "salsa", "reggaeton")
        else -> objetivo.split(" ").filter { it.length >= 3 }
    }

    private fun sugerirEtiquetaPreset(genero: String): String = when {
        genero.contains("rock") || genero.contains("indie") -> "Rock"
        genero.contains("electr") || genero.contains("dance") || genero.contains("hip") -> "Bajos"
        genero.contains("lofi") || genero.contains("clas") || genero.contains("jazz") -> "Nocturno"
        else -> "Pop"
    }

    private fun interpretarPerfilAcustico(limpio: String, tokens: List<String>): ResultadoDj? {
        val esAjusteGraves = tokens.any { it == "graves" || it == "bajos" } &&
            (NUMERO_RE.containsMatchIn(limpio) || tokens.any { it in VERBOS_AJUSTE_GRAVES })
        if (esAjusteGraves) return null

        val preset = when {
            tokens.any { it == "plano" || it == "flat" } -> StudioPreset.FLAT
            tokens.any { it == "rock" } -> StudioPreset.ROCK
            tokens.any { it == "pop" } -> StudioPreset.POP
            tokens.any { it == "vocal" || it == "voz" || it == "voces" || it == "vocales" } -> StudioPreset.VOCAL
            tokens.any { it == "nocturno" || it == "noche" } -> StudioPreset.NIGHT
            limpio == "bajos" || limpio == "pon bajos" || limpio == "activa bajos" ||
                (tokens.any { it == "bajos" || it == "bass" } && tokens.any { it in MARCAS_PERFIL }) -> StudioPreset.BASS
            else -> null
        } ?: return null

        return ResultadoDj.Exito(
            "Listo: activé el perfil acústico ${preset.label}.",
            AccionDj.AplicarPerfilAcustico(preset)
        )
    }

    private fun interpretarGraves(limpio: String, tokens: List<String>, actual: Int): ResultadoDj? {
        if (!tokens.any { it == "graves" || it == "bajos" || it == "bass" }) return null
        val numero = NUMERO_RE.find(limpio)?.groupValues?.get(1)?.toIntOrNull()
        val objetivo = when {
            numero != null -> numero.coerceIn(0, 100)
            tokens.any { it in VERBOS_SUBIR } -> (actual + PASO_GRAVES).coerceIn(0, 100)
            tokens.any { it in VERBOS_BAJAR } -> (actual - PASO_GRAVES).coerceIn(0, 100)
            else -> return null
        }
        return ResultadoDj.Exito(
            "Refuerzo de graves ajustado al $objetivo %.",
            AccionDj.AjustarGraves(objetivo)
        )
    }

    private fun interpretarVelocidad(limpio: String, tokens: List<String>): ResultadoDj? {
        val pideVelocidad = tokens.any { it == "velocidad" || it == "rapido" || it == "lento" } ||
            VELOCIDAD_EXPLICITA_RE.containsMatchIn(limpio)
        if (!pideVelocidad) return null

        val velocidad = when {
            limpio.contains("0.75") || tokens.contains("lento") -> 0.75f
            limpio.contains("1.25") -> 1.25f
            limpio.contains("1.5") || tokens.contains("rapido") -> 1.5f
            limpio.contains("1.0") || tokens.contains("1x") || tokens.contains("normal") -> 1.0f
            else -> return null
        }
        return ResultadoDj.Exito(
            "Velocidad ajustada a ${velocidad}x.",
            AccionDj.CambiarVelocidad(velocidad)
        )
    }

    private fun interpretarModos(tokens: List<String>, consulta: ConsultaDj): ResultadoDj? {
        val explicito = when {
            contieneVerbo(tokens, VERBOS_DESACTIVAR) -> false
            tokens.any { it in VERBOS_ACTIVAR } -> true
            else -> null
        }
        if (tokens.any { it == "aleatorio" || it == "shuffle" }) {
            val activo = explicito ?: !consulta.aleatorioActivo
            val texto = if (activo) "Modo aleatorio activado." else "Modo aleatorio desactivado."
            return ResultadoDj.Exito(texto, AccionDj.AlternarAleatorio(activo))
        }
        if (tokens.any { it == "repetir" || it == "repite" || it == "repeticion" || it == "bucle" || it == "repeat" }) {
            val activo = explicito ?: !consulta.repetirActivo
            val texto = if (activo) "Repetición de pista activada." else "Repetición de pista desactivada."
            return ResultadoDj.Exito(texto, AccionDj.AlternarRepetir(activo))
        }
        return null
    }

    private fun interpretarTransporte(limpio: String, tokens: List<String>): ResultadoDj? {
        return when {
            contieneVerbo(tokens, VERBOS_PAUSAR) ->
                ResultadoDj.Exito("Música en pausa.", AccionDj.Pausar)
            // «ponla otra vez» reinicia la pista; «otra» sola sigue siendo la siguiente canción
            REINICIO_PISTA.any { limpio.contains(it) } ->
                ResultadoDj.Exito("La pongo desde el principio.", AccionDj.SaltarPosicion(posicionMs = 0L))
            tokens.any { it in VERBOS_REANUDAR } ->
                ResultadoDj.Exito("Reanudando la reproducción.", AccionDj.Reanudar)
            tokens.any { it in VERBOS_SIGUIENTE } ->
                ResultadoDj.Exito("Pasando a la siguiente canción.", AccionDj.Siguiente)
            tokens.any { it in VERBOS_ANTERIOR } ->
                ResultadoDj.Exito("Volviendo a la canción anterior.", AccionDj.Anterior)
            else -> null
        }
    }

    private fun interpretarInfoBiblioteca(limpio: String, tokens: List<String>, consulta: ConsultaDj): ResultadoDj? {
        if (limpio.contains("que suena") || limpio.contains("que cancion") || tokens.contains("actual") ||
            limpio.contains("esta sonando") || limpio.contains("estoy escuchando") || limpio.contains("que escucho")
        ) {
            val pista = consulta.canciones.getOrNull(consulta.indiceActual)
            val msg = if (pista == null) {
                "No hay canciones cargadas en la cola todavía."
            } else {
                val genero = pista.genero.takeIf { it.isNotBlank() }?.let { ", género $it" }.orEmpty()
                "Suena \"${pista.titulo}\" de ${pista.artista}$genero con perfil ${consulta.perfilAcustico.label}."
            }
            return ResultadoDj.Exito(msg, AccionDj.SoloResponder)
        }
        if (limpio.contains("cuantas canciones") || limpio.contains("que generos") || limpio.contains("lista")) {
            val total = consulta.canciones.size
            val muestra = consulta.canciones.take(3).joinToString(", ") { "\"${it.titulo}\"" }
            val msg = if (total == 0) {
                "No hay canciones cargadas todavía."
            } else {
                "Hay $total pistas en cola ($muestra). También puedes pedirme buscar más géneros en línea."
            }
            return ResultadoDj.Exito(msg, AccionDj.SoloResponder)
        }
        return null
    }

    private fun interpretarBusquedaPista(limpio: String, consulta: ConsultaDj): ResultadoDj? {
        val prefijo = DISPARADORES_PISTA.firstOrNull { limpio == it || limpio.startsWith("$it ") }
        val termino = if (prefijo != null) limpio.removePrefix(prefijo).trim() else limpio
        val esPeticionPista = prefijo != null

        if (consulta.canciones.isEmpty() && esPeticionPista) {
            return ResultadoDj.Exito(
                "No hay canciones guardadas en el dispositivo para reproducir.",
                AccionDj.SoloResponder
            )
        }
        if (termino.isBlank()) {
            return if (esPeticionPista) {
                ResultadoDj.Exito(CoordinadorAiDj.EJEMPLOS_USO, AccionDj.SoloResponder)
            } else null
        }

        val mejor = mejorCoincidencia(consulta.canciones, termino)

        if (mejor != null) {
            return ResultadoDj.Exito(
                "Reproduciendo \"${mejor.titulo}\" de ${mejor.artista}.",
                AccionDj.ReproducirPista(mejor.indice)
            )
        }
        if (!esPeticionPista) return null

        val muestra = consulta.canciones.take(2).joinToString(", ") { "\"${it.titulo}\"" }
        val extra = if (muestra.isNotEmpty()) " Disponibles: $muestra." else ""
        return ResultadoDj.Exito(
            "No encontré \"$termino\" en tu biblioteca.$extra ${CoordinadorAiDj.EJEMPLOS_USO}",
            AccionDj.SoloResponder
        )
    }

    // Coincidencia por título o artista; si no hay, prueba «título de artista» y luego solo el artista (AIDJ-1)
    private fun mejorCoincidencia(canciones: List<CancionResumen>, termino: String): CancionResumen? {
        canciones.mapNotNull { cancion -> puntearCoincidencia(cancion, termino)?.let { it to cancion } }
            .maxByOrNull { it.first }
            ?.let { return it.second }

        for (separador in SEPARADOR_ARTISTA_RE.findAll(termino)) {
            val titulo = termino.substring(0, separador.range.first).trim()
            val artista = termino.substring(separador.range.last + 1).trim()
            if (titulo.isEmpty() || artista.isEmpty()) continue
            canciones.mapNotNull { cancion -> puntearTituloYArtista(cancion, titulo, artista)?.let { it to cancion } }
                .maxByOrNull { it.first }
                ?.let { return it.second }
        }
        return null
    }

    // Título y artista se comparan por palabras completas; el artista nombrado pesa más que un título parcial,
    // y un artículo («la de X», «algo de X») no cuenta como título
    private fun puntearTituloYArtista(cancion: CancionResumen, titulo: String, artista: String): Int? {
        val tituloPista = normalizar(cancion.titulo)
        val artistaPista = normalizar(cancion.artista)
        val tituloUtil = titulo.split(" ").any { it !in PALABRAS_VACIAS_TITULO }
        val puntosTitulo = when {
            !tituloUtil -> 0
            tituloPista == titulo -> 3
            tituloPista.startsWith("$titulo ") -> 2
            " $tituloPista ".contains(" $titulo ") -> 1
            else -> 0
        }
        val coincideArtista = artistaPista == artista || " $artistaPista ".contains(" $artista ")
        return when {
            puntosTitulo > 0 && coincideArtista -> puntosTitulo + 4
            coincideArtista -> 3
            puntosTitulo > 0 -> puntosTitulo
            else -> null
        }
    }

    // «para» es verbo si antes solo hay muletillas («para la música», «oye, para la música»);
    // tras otra palabra es preposición («ecualiza para voces») (AIDJ-1)
    private fun contieneVerbo(tokens: List<String>, verbos: Set<String>): Boolean =
        tokens.withIndex().any { (i, token) ->
            token in verbos && (token != "para" || tokens.take(i).all { it in MULETILLAS })
        }

    private fun puntearCoincidencia(cancion: CancionResumen, query: String): Int? {
        val titulo = normalizar(cancion.titulo)
        val artista = normalizar(cancion.artista)
        return when {
            titulo == query -> 5
            titulo.startsWith(query) -> 4
            titulo.contains(query) -> 3
            artista == query -> 2
            artista.contains(query) -> 1
            else -> null
        }
    }

    private fun normalizar(texto: String): String {
        val sinTildes = SIN_DIACRITICOS_RE.replace(Normalizer.normalize(texto, Normalizer.Form.NFD), "")
        val sinSignos = NO_ALFANUM_RE.replace(sinTildes.lowercase(Locale.ROOT).replace(',', '.'), " ")
        // El punto solo se conserva como separador decimal («1.25x»); el de fin de frase estorba a los tokens
        return PUNTO_NO_DECIMAL_RE.replace(sinSignos, " ")
            .replace(ESPACIOS_RE, " ")
            .trim()
    }

    private companion object {
        const val PASO_GRAVES = 20
        val SIN_DIACRITICOS_RE = Regex("\\p{InCombiningDiacriticalMarks}+")
        val NO_ALFANUM_RE = Regex("[^a-z0-9.\\s]")
        val ESPACIOS_RE = Regex("\\s+")
        val NUMERO_RE = Regex("\\b(\\d{1,3})\\b")
        val VELOCIDAD_EXPLICITA_RE = Regex("\\b(?:0\\.75x?|1\\.0x?|1\\.25x?|1\\.5x?|1x)\\b")
        val MARCAS_PERFIL = setOf("perfil", "modo", "ecualizador", "eq")
        val SALUDOS = setOf("hola", "buenas", "hey", "saludos", "ole")
        val VERBOS_RECOMENDACION = setOf(
            "recomienda", "recomiendame", "recomendacion", "recomiendes",
            "sugiere", "sugiereme", "sugerencia", "descubre", "descubrir", "sorprendeme"
        )
        val EXPRESIONES_SIMILITUD = listOf(
            "parecida", "parecido", "similar", "similares", "mismo genero", "ese genero", "este genero", "algo como"
        )
        val MARCAS_CATALOGO = setOf("algo", "musica", "canciones", "pistas", "temas")
        val DISPARADORES_CATALOGO = listOf(
            "busca en linea", "buscar en linea", "en catalogo", "catalogo", "explora"
        )
        val MAPA_CONSULTA_GENERO = mapOf(
            "rock" to "rock classics",
            "pop" to "pop hits",
            "electronic" to "electronic dance",
            "jazz" to "jazz instrumental",
            "lofi chill" to "lofi chill beats",
            "latin" to "latin pop",
            "classical" to "ludovico einaudi piano",
            "hip hop" to "hip hop instrumental",
            "indie" to "indie alternative",
            "dance" to "electronic dance"
        )
        val VERBOS_SUBIR = setOf("sube", "aumenta", "mas", "eleva", "arriba")
        val VERBOS_BAJAR = setOf("baja", "reduce", "menos", "disminuye", "abajo")
        val VERBOS_AJUSTE_GRAVES = VERBOS_SUBIR + VERBOS_BAJAR
        val VERBOS_ACTIVAR = setOf("activa", "enciende", "pon", "habilita", "on")
        val VERBOS_DESACTIVAR = setOf("desactiva", "quita", "apaga", "deten", "para", "off")
        val VERBOS_PAUSAR = setOf("pausa", "pausar", "deten", "detener", "para")
        val VERBOS_REANUDAR = setOf("reanuda", "reanudar", "continua", "sigue", "play")
        val VERBOS_SIGUIENTE = setOf("siguiente", "proxima", "proximo", "salta", "adelanta", "otra")
        val VERBOS_ANTERIOR = setOf("anterior", "previa", "previo", "atras", "regresa")
        val DISPARADORES_PISTA = listOf(
            "quiero escuchar", "quiero oir", "reproduce", "escuchar", "escucha", "ponme", "busca", "toca", "pon"
        )

        // Órdenes compuestas y funciones del estudio (AIDJ-25, AIDJ-26)
        const val MAX_PARTES_COMPUESTAS = 4
        val CONECTORES_RE = Regex("\\s+(?:y\\s+luego|y\\s+despues|luego|despues|y)\\s+")
        val SEPARADOR_ARTISTA_RE = Regex("\\s(?:de|del|por|by)\\s")
        val SEPARADOR_CLAUSULAS_RE = Regex("[,;.](?!\\d)|(?<!\\d)[,;.]")
        val PUNTO_NO_DECIMAL_RE = Regex("(?<!\\d)\\.|\\.(?!\\d)")
        val MULETILLAS = setOf(
            "oye", "ya", "por", "favor", "porfa", "porfavor", "mejor", "bueno", "ahora", "ahorita", "ok", "okay",
            "va", "hey", "pues", "eh", "a", "ver", "y", "entonces", "velvet", "dj", "asistente"
        )
        val PALABRAS_FUNCION_ESTUDIO = setOf(
            "letra", "letras", "lyrics", "karaoke", "caratula", "portada", "espectro", "visualizador"
        )
        val PALABRAS_VACIAS_TITULO = setOf(
            "la", "lo", "el", "los", "las", "un", "una", "uno", "unos", "unas", "esa", "ese", "eso", "esta", "este",
            "esto", "algo", "alguna", "alguno", "otra", "otro", "cualquier", "cualquiera", "mi", "mis", "tu", "tus",
            "su", "sus", "musica", "cancion", "canciones", "tema", "temas", "pista", "pistas", "en", "de", "del", "a",
            "hd", "alta", "definicion", "vivo"
        )
        val REINICIO_PISTA = listOf("otra vez", "de nuevo", "desde el principio", "desde el inicio", "desde cero")
        val VERBOS_CERRAR = VERBOS_DESACTIVAR + setOf("cierra", "oculta", "esconde")
        val VERBOS_RESTAURAR = setOf("restaura", "restaurar", "original", "quita", "quitar", "elimina")
        val VERBOS_QUITAR_FAVORITO = setOf(
            "quita", "quitala", "quitar", "elimina", "eliminala", "eliminar", "borra", "borrala", "borrar",
            "saca", "sacala", "sacar"
        )
        val VERBOS_AGREGAR_FAVORITO = setOf(
            "agrega", "agregala", "agregar", "anade", "anadela", "anadir", "guarda", "guardala", "guardar",
            "marca", "marcala", "marcar"
        )
        val VERBOS_PONER_EN_FAVORITOS = setOf("pon", "ponla", "mete", "metela")
        val REFERENCIAS_PISTA_ACTUAL = setOf(
            "esta", "este", "esto", "actual", "cancion", "tema", "pista", "ponla", "metela", "agregala", "guardala",
            "marcala", "anadela", "quitala", "sacala", "borrala", "eliminala"
        )
        val REFERENCIAS_COLECCION = setOf("lista", "listas", "playlist", "playlists", "coleccion", "todas", "todos")
        val DESTINO_FAVORITOS_RE = Regex("\\b(?:en|a|como) (?:mis )?favorit")
        val LUGAR_FAVORITOS_RE = Regex("\\b(?:en|a|como|de) mis favorit")
        val RELLENO_INICIAL_CATALOGO = setOf(
            "quiero", "dame", "algo", "de", "del", "la", "lo", "el", "los", "las", "un", "una", "unos", "unas",
            "musica", "canciones", "temas", "pistas", "por", "favor", "porfa", "oye", "escuchar", "oir"
        )
        val FRASES_CATALOGO = listOf(
            "en el catalogo en linea", "del catalogo en linea", "en el catalogo", "del catalogo", "en catalogo",
            "al catalogo", "catalogo en linea", "catalogo", "en linea", "online"
        )
        val DISPARADORES_BUSQUEDA_CATALOGO = listOf(
            "quiero escuchar", "busca", "buscame", "buscar", "encuentra", "explora", "reproduce", "ponme", "pon", "toca",
            "dame"
        )
        val VERBOS_INICIO_ORDEN = VERBOS_PAUSAR + VERBOS_REANUDAR + VERBOS_SIGUIENTE + VERBOS_ANTERIOR +
            VERBOS_ACTIVAR + VERBOS_CERRAR + VERBOS_AJUSTE_GRAVES + VERBOS_RECOMENDACION + VERBOS_AGREGAR_FAVORITO +
            VERBOS_QUITAR_FAVORITO + VERBOS_PONER_EN_FAVORITOS +
            setOf(
                "quiero", "reproduce", "ponme", "toca", "busca", "escucha", "muestra", "ensena", "abre",
                "ecualiza", "cambia", "repite", "salta", "restaura", "dame"
            )
    }
}
