package com.example.pfinalmusicplayer

import com.example.pfinalmusicplayer.library.PoliticaTecladoBusqueda
import com.example.pfinalmusicplayer.library.PoliticaTecladoBusqueda.Paso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Pruebas de apertura y política del teclado de búsqueda: el buscador pide el teclado como acción directa
// del oyente, reintenta brevemente y avisa si un teclado físico lo impide
class SearchKeyboardTest {

    private fun fuente(ruta: String): String = listOf(File("src/main/$ruta"), File("app/src/main/$ruta"))
        .firstOrNull { it.exists() }?.readText()
        ?: error("No se encontró $ruta desde ${File(".").absolutePath}")

    // LIB-4
    @Test
    fun lib4_sinTecladoVisibleSePideDeNuevoHastaTresIntentos() {
        assertEquals(Paso.PedirTeclado, PoliticaTecladoBusqueda.siguiente(0, tecladoVisible = false, buscadorEnfocado = true, tecladoFisicoActivo = false))
        assertEquals(Paso.PedirTeclado, PoliticaTecladoBusqueda.siguiente(1, tecladoVisible = false, buscadorEnfocado = true, tecladoFisicoActivo = false))
        assertEquals(Paso.PedirTeclado, PoliticaTecladoBusqueda.siguiente(2, tecladoVisible = false, buscadorEnfocado = true, tecladoFisicoActivo = false))
        assertEquals(Paso.Terminar, PoliticaTecladoBusqueda.siguiente(3, tecladoVisible = false, buscadorEnfocado = true, tecladoFisicoActivo = false))
    }

    // LIB-4
    @Test
    fun lib4_losReintentosCabenEnMenosDeUnSegundo() {
        val total = PoliticaTecladoBusqueda.ESPERA_COMPROBACION_MS * PoliticaTecladoBusqueda.MAX_INTENTOS
        assertEquals(3, PoliticaTecladoBusqueda.MAX_INTENTOS)
        assertTrue("Los tres intentos y su comprobación tardan $total ms", total < 1_000L)
    }

    // LIB-4
    @Test
    fun lib4_conTecladoVisibleOSinFocoNoSeInsiste() {
        assertEquals(Paso.Terminar, PoliticaTecladoBusqueda.siguiente(1, tecladoVisible = true, buscadorEnfocado = true, tecladoFisicoActivo = true))
        assertEquals(Paso.Terminar, PoliticaTecladoBusqueda.siguiente(1, tecladoVisible = false, buscadorEnfocado = false, tecladoFisicoActivo = true))
        assertEquals(Paso.Terminar, PoliticaTecladoBusqueda.siguiente(3, tecladoVisible = false, buscadorEnfocado = false, tecladoFisicoActivo = true))
    }

    // LIB-4: el teclado se pide como acción directa (nunca como petición implícita que el sistema puede ignorar)
    // y el toque del oyente arranca la secuencia de intentos, también en el primer toque que solo enfoca
    @Test
    fun lib4_laPantallaPrincipalPideElTecladoDeFormaDirectaConReintentos() {
        val main = fuente("java/com/example/pfinalmusicplayer/MainActivity.kt")
        assertFalse("MainActivity no debe pedir el teclado con SHOW_IMPLICIT", main.contains("SHOW_IMPLICIT"))
        assertTrue("MainActivity debe decidir los intentos con PoliticaTecladoBusqueda", main.contains("PoliticaTecladoBusqueda.siguiente("))
        assertTrue("El foco del buscador debe arrancar la secuencia de intentos", Regex("""setOnFocusChangeListener[\s\S]{0,200}iniciarPedidoTeclado\(""").containsMatchIn(main))
        assertTrue("Los intentos pendientes se cancelan al salir de la pantalla", Regex("""override fun onPause\(\)[\s\S]{0,400}cancelarPedidoTeclado\(""").containsMatchIn(main))
    }

    // LIB-5
    @Test
    fun lib5_siSeAgotanLosIntentosConTecladoFisicoSeAvisa() {
        assertEquals(Paso.AvisarTecladoFisico, PoliticaTecladoBusqueda.siguiente(3, tecladoVisible = false, buscadorEnfocado = true, tecladoFisicoActivo = true))
        assertEquals(Paso.PedirTeclado, PoliticaTecladoBusqueda.siguiente(2, tecladoVisible = false, buscadorEnfocado = true, tecladoFisicoActivo = true))
    }

    // LIB-5: el aviso existe en español en los recursos y la pantalla lo usa
    @Test
    fun lib5_elAvisoDeTecladoFisicoEstaEnEspanolEnLosRecursos() {
        val aviso = Regex("""<string name="lib_hardware_keyboard_hint">([^<]*)</string>""")
            .find(fuente("res/values/strings.xml"))?.groupValues?.get(1).orEmpty()
        assertTrue("Falta el aviso lib_hardware_keyboard_hint", aviso.isNotBlank())
        assertTrue("El aviso debe nombrar el teclado físico y el teclado en pantalla: $aviso", aviso.contains("teclado físico") && aviso.contains("teclado en pantalla"))
        assertTrue(fuente("java/com/example/pfinalmusicplayer/MainActivity.kt").contains("R.string.lib_hardware_keyboard_hint"))
    }
}
