package com.example.pfinalmusicplayer

import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

// Pruebas del sistema visual aplicado y caché de carátulas: sistema visual
// aplicado en todas las pantallas y carátulas en línea que se reintentan tras un fallo
class VisualSystemAppliedTest {

    private val android = "http://schemas.android.com/apk/res/android"

    private fun raizMain(): File = listOf(File("src/main"), File("app/src/main")).first { it.exists() }

    private fun layouts(): List<File> = raizMain().resolve("res").listFiles { f -> f.isDirectory && f.name.startsWith("layout") }
        .orEmpty().flatMap { it.listFiles { f -> f.extension == "xml" }.orEmpty().toList() }

    private fun elementos(archivo: File): List<Element> {
        val fabrica = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val nodos = fabrica.newDocumentBuilder().parse(archivo).getElementsByTagName("*")
        return (0 until nodos.length).map { nodos.item(it) as Element }
    }

    private fun Element.attr(nombre: String): String = getAttributeNS(android, nombre)

    // Botón de icono: ImageButton, o ImageView/MaterialButton sin texto que el oyente puede tocar
    private fun esBotonDeIcono(e: Element): Boolean {
        val tipo = e.tagName.substringAfterLast('.')
        // En este proyecto los clics se asignan desde Kotlin: un id btn* o un fondo con ripple también lo delatan
        val tocable = e.attr("clickable") == "true" || e.attr("onClick").isNotEmpty() ||
            e.attr("id").startsWith("@+id/btn") || e.attr("background").contains("selectableItemBackground")
        return when (tipo) {
            "ImageButton" -> true
            "ImageView", "ShapeableImageView" -> tocable
            "MaterialButton" -> e.attr("text").isEmpty() && e.getAttribute("app:icon").isNotEmpty()
            else -> false
        }
    }

    private fun dp(valor: String): Int? = when {
        valor == "@dimen/touch_target" -> 48
        valor.endsWith("dp") -> valor.removeSuffix("dp").toFloatOrNull()?.toInt()
        else -> null
    }

    // Un tamaño fijo debe medir 48 dp; 0dp (peso o restricciones) y match_parent crecen con su contenedor;
    // wrap_content necesita un mínimo de 48 dp (un mínimo no agranda un tamaño fijo)
    private fun alMenos48(e: Element, eje: String): Boolean {
        val valor = e.attr("layout_$eje")
        val medida = dp(valor)
        val minimo = dp(e.attr(if (eje == "width") "minWidth" else "minHeight"))
        return when {
            valor == "match_parent" || valor == "0dp" -> true
            medida != null -> medida >= 48
            else -> minimo != null && minimo >= 48
        }
    }

    // UI-5
    @Test
    fun ui5_cadaBotonDeIconoTieneAreaTactilDe48dp() {
        val pequenos = layouts().flatMap { archivo ->
            elementos(archivo).filter(::esBotonDeIcono)
                .filterNot { alMenos48(it, "width") && alMenos48(it, "height") }
                .map { "${archivo.parentFile.name}/${archivo.name}#${it.attr("id").ifEmpty { it.tagName }}" }
        }
        assertTrue("Botones de icono menores a 48 dp: $pequenos", pequenos.isEmpty())
    }

    // UI-6
    @Test
    fun ui6_lasDescripcionesAccesiblesVienenDeRecursosEnEspanol() {
        val faltantes = mutableListOf<String>()
        val literales = mutableListOf<String>()
        for (archivo in layouts()) {
            for (e in elementos(archivo)) {
                val descripcion = e.attr("contentDescription")
                val donde = "${archivo.parentFile.name}/${archivo.name}#${e.attr("id").ifEmpty { e.tagName }}"
                if (descripcion.isNotEmpty() && !descripcion.startsWith("@string/") && !descripcion.startsWith("@null")) {
                    literales += donde
                }
                if (esBotonDeIcono(e) && descripcion.isEmpty() && e.attr("importantForAccessibility") != "no") {
                    faltantes += donde
                }
            }
        }
        assertTrue("Descripciones escritas directamente: $literales", literales.isEmpty())
        assertTrue("Botones de icono sin descripción: $faltantes", faltantes.isEmpty())
    }

    // UI-7
    @Test
    fun ui7_pantallasFondosYEstilosPorCodigoUsanSoloTokensDeColor() {
        val hex = Regex("\"#[0-9A-Fa-f]{6,8}\"")
        val res = raizMain().resolve("res")
        val fondos = res.resolve("drawable").listFiles { f -> f.name.startsWith("bg_") && f.extension == "xml" }.orEmpty().toList()
        val conColores = (layouts() + fondos).filter { hex.containsMatchIn(it.readText()) }
            .map { "${it.parentFile.name}/${it.name}" }
        assertTrue("Colores escritos directamente en XML: $conColores", conColores.isEmpty())

        val colorPorCodigo = Regex("\"#[0-9A-Fa-f]{6,8}\"\\.toColorInt\\(\\)")
        val kotlin = raizMain().resolve("java").walkTopDown().filter { it.extension == "kt" }
            .filter { colorPorCodigo.containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertTrue("Colores escritos directamente en Kotlin: $kotlin", kotlin.isEmpty())
    }

    // UI-9
    @Test
    fun ui9_reproductorCentraContadorYEscalaPortadaViniloYConsolaEnPantallasGrandes() {
        val layoutsAmplios = listOf(
            "res/layout-land/activity_music_player.xml",
            "res/layout-sw600dp/activity_music_player.xml",
            "res/layout-sw600dp-land/activity_music_player.xml"
        )
        for (ruta in layoutsAmplios) {
            val archivo = raizMain().resolve(ruta)
            val contador = elementos(archivo).first { it.attr("id") == "@+id/tvTrackCounter" }
            assertTrue("$ruta debe centrar tvTrackCounter", contador.attr("layout_gravity") == "center")
            val padre = contador.parentNode as Element
            assertTrue(
                "$ruta debe centrar tvTrackCounter respecto al ancho completo (match_parent), no en un hueco asimétrico 0dp",
                padre.attr("layout_width") == "match_parent" && padre.attr("layout_weight").isEmpty()
            )
        }

        val tabletLand = raizMain().resolve("res/layout-sw600dp-land/activity_music_player.xml")
        val nodosLand = elementos(tabletLand)
        val cover = nodosLand.first { it.attr("id") == "@+id/coverCard" }
        val vinyl = nodosLand.first { it.attr("id") == "@+id/vinylDisc" }
        val wave = nodosLand.first { it.attr("id") == "@+id/waveformView" }
        val playCard = nodosLand.first { it.attr("id") == "@+id/playPauseCard" }
        val consola = nodosLand.first { it.getAttribute("app:layout_constraintWidth_max").isNotEmpty() }
        assertTrue(cover.attr("layout_width") == "@dimen/player_cover_size")
        assertTrue(vinyl.attr("layout_width") == "@dimen/player_vinyl_size")
        assertTrue(wave.attr("layout_height") == "@dimen/player_waveform_height")
        assertTrue(playCard.attr("layout_width") == "@dimen/player_play_card_size")
        assertTrue(consola.getAttribute("app:layout_constraintWidth_max") == "@dimen/player_console_max_width")

        fun leerDimens(carpeta: String): Map<String, Int> {
            val f = raizMain().resolve("res/$carpeta/dimens.xml")
            assertTrue("Falta res/$carpeta/dimens.xml", f.exists())
            return elementos(f).filter { it.tagName == "dimen" }.associate {
                it.getAttribute("name") to it.textContent.trim().removeSuffix("dp").removeSuffix("sp").toFloat().toInt()
            }
        }
        val d600 = leerDimens("values-sw600dp")
        val d800 = leerDimens("values-sw800dp")
        val d960 = leerDimens("values-sw960dp")

        for (clave in listOf("player_cover_size", "player_vinyl_size", "player_console_max_width", "player_waveform_height", "player_play_card_size")) {
            val v600 = d600.getValue(clave)
            val v800 = d800.getValue(clave)
            val v960 = d960.getValue(clave)
            assertTrue("$clave debe crecer entre sw600dp ($v600), sw800dp ($v800) y sw960dp ($v960)", v600 < v800 && v800 < v960)
        }

        // Verificar proporción disco/portada y que portada + vinilo desplazado (1.375 * cover) quepan en la mitad izquierda (46%)
        val escalones = listOf(Triple("sw600dp", d600, 960), Triple("sw800dp", d800, 1280), Triple("sw960dp", d960, 1536))
        for ((nombre, mapa, anchoMinLand) in escalones) {
            val c = mapa.getValue("player_cover_size").toDouble()
            val v = mapa.getValue("player_vinyl_size").toDouble()
            val padH = mapa.getValue("player_land_padding_h").toDouble()
            val ratio = v / c
            assertTrue("Proporción vinilo/portada fuera de rango en $nombre: $ratio", ratio in 0.90..0.94)
            val anchoMitadIzq = (anchoMinLand - 2.0 * padH) * 0.46
            assertTrue("Portada + vinilo (${1.375 * c}dp) excede mitad izquierda (${anchoMitadIzq}dp) en $nombre", 1.375 * c <= anchoMitadIzq)
        }
    }

    // CAT-7
    @Test
    fun cat7_unaCaratulaQueNoSeDescargaNoQuedaGuardadaComoDefinitiva() {
        val codigo = raizMain().resolve("java/com/example/pfinalmusicplayer/AlbumArtHelper.kt").readText()
        val ramaError = Regex("""onError\s*=\s*\{(.*?)\n\s*\}""", RegexOption.DOT_MATCHES_ALL).find(codigo)?.groupValues?.get(1)
        assertTrue("No se encontró el manejo de error de la descarga", ramaError != null)
        assertTrue("El fallo no debe guardarse en la caché: $ramaError", ramaError?.contains("cache.put") == false)
    }
}
