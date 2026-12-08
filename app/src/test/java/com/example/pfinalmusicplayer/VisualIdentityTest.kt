package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.ui.ContrasteVelvet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.min

// Pruebas de identidad visual y contraste: acento legible, paneles iguales en modo
// oscuro del sistema y vistas propias dibujadas con tokens
class VisualIdentityTest {

    private val fondoApp = 0xFF0D0E1A.toInt()
    private val fondoAmbiental = 0xFF2A1F3A.toInt()

    private fun archivo(ruta: String): File = listOf(File("src/main/$ruta"), File("app/src/main/$ruta"))
        .firstOrNull { it.exists() } ?: File("src/main/$ruta")

    // Tono HSV en grados, para comprobar que el ajuste conserva el color reconocible de la portada
    private fun tono(color: Int): Float {
        val r = (color shr 16 and 0xFF) / 255f
        val g = (color shr 8 and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val delta = max - minOf(r, g, b)
        if (delta == 0f) return 0f
        val h = when (max) {
            r -> 60f * (((g - b) / delta) % 6f)
            g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        return (h + 360f) % 360f
    }

    // UI-1
    @Test
    fun ui1_acentosDePortadaOscurosSeAclaranHastaContrasteLegibleConservandoElTono() {
        val portadas = listOf(0xFF1E3A8A, 0xFF7F1D1D, 0xFF3B0764, 0xFF14532D, 0xFF111111, 0xFF404040).map { it.toInt() }

        for (original in portadas) {
            val legible = ContrasteVelvet.acentoLegible(original, fondoApp, fondoAmbiental)

            val contraste = min(ContrasteVelvet.contraste(legible, fondoApp), ContrasteVelvet.contraste(legible, fondoAmbiental))
            assertTrue("Contraste insuficiente para ${Integer.toHexString(original)}: $contraste", contraste >= 4.5)
            assertEquals("Debe ser opaco", 0xFF, legible ushr 24)
            if (tono(original) != 0f || original == 0xFF7F1D1D.toInt()) {
                val diferencia = abs(tono(legible) - tono(original)).let { min(it, 360f - it) }
                assertTrue("El tono cambió $diferencia° para ${Integer.toHexString(original)}", diferencia <= 12f)
            }
        }
    }

    // UI-1
    @Test
    fun ui1_unAcentoYaLegibleSeConservaIgual() {
        val verdeEstudio = 0xFF22C55E.toInt()

        assertEquals(verdeEstudio, ContrasteVelvet.acentoLegible(verdeEstudio, fondoApp, fondoAmbiental))
        assertEquals(21.0, ContrasteVelvet.contraste(0xFFFFFFFF.toInt(), 0xFF000000.toInt()), 0.01)
    }

    // UI-2
    @Test
    fun ui2_losPanelesUsanLaMismaSuperficieConElModoOscuroDelSistema() {
        val temaNoche = archivo("res/values-night/themes.xml")
        val temaBase = archivo("res/values/themes.xml").readText()

        assertTrue(temaBase.contains("bottomSheetDialogTheme"))
        assertTrue(
            "values-night no debe redefinir el tema sin los paneles del estudio",
            !temaNoche.exists() || temaNoche.readText().contains("bottomSheetDialogTheme")
        )
    }

    // UI-3
    @Test
    fun ui3_vinilOndaYAuroraSeDibujanConTokensYTrazosEnDp() {
        val vistas = listOf(
            "java/com/example/pfinalmusicplayer/VinylDiscView.kt",
            "java/com/example/pfinalmusicplayer/AudioWaveformView.kt",
            "java/com/example/pfinalmusicplayer/visualizer/AuroraShaderView.kt"
        )
        val colorFijo = Regex("""0x[Ff]{2}[0-9A-Fa-f]{6}""")
        val trazoEnPixeles = Regex("""strokeWidth\s*=\s*[0-9.]+f""")

        for (ruta in vistas) {
            val codigo = archivo(ruta).readText()
            assertFalse("$ruta tiene colores fijos: ${colorFijo.findAll(codigo).map { it.value }.toList()}", colorFijo.containsMatchIn(codigo))
            assertFalse("$ruta tiene trazos en píxeles fijos", trazoEnPixeles.containsMatchIn(codigo))
            assertTrue("$ruta debe leer colores de R.color", codigo.contains("R.color."))
        }
    }

    // UI-2: Material reemplaza el fondo del panel por su propia forma pintada con backgroundTint; con un tinte
    // transparente los paneles dejaban ver el reproductor detrás (visto en emulador el 2026-12-05)
    @Test
    fun ui2_losPanelesPintanSuSuperficieOpacaConElTokenDeSuperficie() {
        val estilo = Regex("""<style name="Widget\.PFinalMusicPlayer\.BottomSheet"[\s\S]*?</style>""")
            .find(archivo("res/values/themes.xml").readText())?.value.orEmpty()
        val tinte = Regex("""<item name="backgroundTint">([^<]*)</item>""").find(estilo)?.groupValues?.get(1)
        assertEquals("@color/velvet_surface", tinte)
    }

    // UI-8: el lanzador, la información de la app y las notificaciones toman la etiqueta de la aplicación
    @Test
    fun ui8_laAppSeMuestraConElNombreVelvet() {
        val nombre = Regex("""<string name="app_name">([^<]*)</string>""")
            .find(archivo("res/values/strings.xml").readText())?.groupValues?.get(1)
        assertEquals("Velvet", nombre)

        val manifiesto = archivo("AndroidManifest.xml").readText()
        val etiquetas = Regex("""android:label="([^"]*)"""").findAll(manifiesto).map { it.groupValues[1] }.toList()
        assertEquals("Solo la aplicación declara etiqueta y la toma de app_name", listOf("@string/app_name"), etiquetas)
    }
}
