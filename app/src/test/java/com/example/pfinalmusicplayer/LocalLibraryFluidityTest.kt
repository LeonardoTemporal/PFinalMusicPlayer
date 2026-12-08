package com.example.pfinalmusicplayer

import androidx.recyclerview.widget.ListUpdateCallback
import com.example.pfinalmusicplayer.library.Antirrebote
import com.example.pfinalmusicplayer.library.Cancelable
import com.example.pfinalmusicplayer.library.CargadorUltimoResultado
import com.example.pfinalmusicplayer.library.DiferenciasEnSegundoPlano
import com.example.pfinalmusicplayer.library.Programador
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

// Pruebas de fluidez y consulta asíncrona de biblioteca: consulta y diferencias fuera del hilo de la
// interfaz con solo el resultado más reciente, y búsqueda con pausa de escritura
class LocalLibraryFluidityTest {

    // Ejecutor manual: guarda las tareas para correrlas cuando y en el orden que decida la prueba
    private class EjecutorManual : Executor {
        val tareas = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            tareas.addLast(command)
        }
    }

    // Hilo principal simulado: acumula lo publicado hasta que la prueba lo drena
    private class HiloPrincipalManual {
        private val pendientes = ArrayDeque<Runnable>()
        val publicar: (Runnable) -> Unit = { pendientes.addLast(it) }
        fun drenar() {
            while (pendientes.isNotEmpty()) pendientes.removeFirst().run()
        }
    }

    // Programador con reloj falso para probar la pausa de escritura sin esperar tiempo real
    private class ProgramadorFalso : Programador {
        private class Tarea(val vence: Long, val accion: () -> Unit) {
            var cancelada = false
        }

        private var ahora = 0L
        private val tareas = mutableListOf<Tarea>()

        override fun programar(retrasoMs: Long, tarea: () -> Unit): Cancelable {
            val nueva = Tarea(ahora + retrasoMs, tarea)
            tareas += nueva
            return Cancelable { nueva.cancelada = true }
        }

        fun avanzar(ms: Long) {
            ahora += ms
            val vencidas = tareas.filter { it.vence <= ahora }
            tareas.removeAll(vencidas)
            vencidas.filterNot { it.cancelada }.forEach { it.accion() }
        }
    }

    // Registra las operaciones que el diff entrega a la lista
    private class RegistroCambios : ListUpdateCallback {
        val cambios = mutableListOf<String>()
        override fun onInserted(position: Int, count: Int) { cambios += "+$position/$count" }
        override fun onRemoved(position: Int, count: Int) { cambios += "-$position/$count" }
        override fun onMoved(fromPosition: Int, toPosition: Int) { cambios += "m$fromPosition>$toPosition" }
        override fun onChanged(position: Int, count: Int, payload: Any?) { cambios += "~$position/$count" }
    }

    // LIB-1
    @Test
    fun lib1_laConsultaCorreFueraDelHiloDeLaInterfazYSoloSeAplicaLaMasReciente() {
        val ejecutor = EjecutorManual()
        val principal = HiloPrincipalManual()
        val cargador = CargadorUltimoResultado<List<String>>(ejecutor, principal.publicar)
        var consultas = 0
        val aplicadas = mutableListOf<List<String>>()

        cargador.cargar({ consultas++; listOf("vieja") }, { aplicadas += it })
        cargador.cargar({ consultas++; listOf("nueva") }, { aplicadas += it })
        assertEquals("Nada se consulta en el hilo que pide la carga", 0, consultas)

        // La recarga más reciente termina primero y la anterior llega tarde
        ejecutor.tareas.removeLast().run()
        ejecutor.tareas.removeFirst().run()
        principal.drenar()

        assertEquals(2, consultas)
        assertEquals(listOf(listOf("nueva")), aplicadas)
    }

    // LIB-1
    @Test
    fun lib1_unaConsultaQueFallaNoCierraLaAppNiCambiaLaLista() {
        val ejecutor = EjecutorManual()
        val principal = HiloPrincipalManual()
        val cargador = CargadorUltimoResultado<List<String>>(ejecutor, principal.publicar)
        var aplicada = false
        var falla: Exception? = null

        cargador.cargar({ throw SecurityException("permiso revocado") }, { aplicada = true }, { falla = it })
        ejecutor.tareas.removeFirst().run()
        principal.drenar()

        assertFalse(aplicada)
        assertTrue(falla is SecurityException)
    }

    // LIB-2
    @Test
    fun lib2_elFiltroSeAplicaUnaVezConElUltimoTexto250msDespues() {
        assertEquals(250L, Antirrebote.ESPERA_BUSQUEDA_MS)
        val programador = ProgramadorFalso()
        val aplicados = mutableListOf<String>()
        val antirrebote = Antirrebote<String>(Antirrebote.ESPERA_BUSQUEDA_MS, programador) { aplicados += it }

        antirrebote.enviar("d")
        programador.avanzar(100)
        antirrebote.enviar("dr")
        programador.avanzar(100)
        antirrebote.enviar("dri")
        programador.avanzar(249)
        assertTrue("Aún no termina la pausa de escritura", aplicados.isEmpty())

        programador.avanzar(1)
        assertEquals(listOf("dri"), aplicados)
    }

    // LIB-2
    @Test
    fun lib2_borrarElBuscadorTambienEsperaLaPausa() {
        val programador = ProgramadorFalso()
        val aplicados = mutableListOf<String>()
        val antirrebote = Antirrebote<String>(Antirrebote.ESPERA_BUSQUEDA_MS, programador) { aplicados += it }

        antirrebote.enviar("rock")
        programador.avanzar(250)
        antirrebote.enviar("")
        programador.avanzar(100)
        assertEquals(listOf("rock"), aplicados)

        programador.avanzar(150)
        assertEquals(listOf("rock", ""), aplicados)
    }

    // LIB-3
    @Test
    fun lib3_lasDiferenciasSeCalculanEnSegundoPlanoYSoloSeAplicaLaMasReciente() {
        val ejecutor = EjecutorManual()
        val principal = HiloPrincipalManual()
        val diferencias = DiferenciasEnSegundoPlano<String>(ejecutor, principal.publicar, mismoElemento = { a, b -> a == b })
        val registro = RegistroCambios()

        diferencias.enviar(listOf("a", "b"), registro)
        diferencias.enviar(listOf("a", "b", "c"), registro)
        assertTrue("Nada se aplica en el hilo que pide el cambio", registro.cambios.isEmpty() && diferencias.lista.isEmpty())

        ejecutor.tareas.removeLast().run()
        ejecutor.tareas.removeFirst().run()
        principal.drenar()

        assertEquals(listOf("a", "b", "c"), diferencias.lista)
        assertEquals(listOf("+0/3"), registro.cambios)
    }

    // LIB-3
    @Test
    fun lib3_laListaSeActualizaAntesDeAvisarLosCambios() {
        val ejecutor = EjecutorManual()
        val principal = HiloPrincipalManual()
        val diferencias = DiferenciasEnSegundoPlano<String>(ejecutor, principal.publicar, mismoElemento = { a, b -> a == b })
        var tamanoAlAvisar = -1
        val destino = object : ListUpdateCallback {
            override fun onInserted(position: Int, count: Int) { tamanoAlAvisar = diferencias.lista.size }
            override fun onRemoved(position: Int, count: Int) = Unit
            override fun onMoved(fromPosition: Int, toPosition: Int) = Unit
            override fun onChanged(position: Int, count: Int, payload: Any?) = Unit
        }
        var aplicadaAntes = emptyList<String>()

        diferencias.enviar(listOf("x"), destino) { aplicadaAntes = it }
        ejecutor.tareas.removeFirst().run()
        principal.drenar()

        assertEquals(listOf("x"), aplicadaAntes)
        assertEquals(1, tamanoAlAvisar)
    }
}
