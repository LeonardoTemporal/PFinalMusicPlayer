package com.example.pfinalmusicplayer.library

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListUpdateCallback
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

// Ejecuta una consulta fuera del hilo de la interfaz y entrega solo el resultado de la petición más reciente (LIB-1)
class CargadorUltimoResultado<T>(
    private val ejecutor: Executor,
    private val publicar: (Runnable) -> Unit
) {
    private val generacion = AtomicInteger(0)

    fun cargar(consulta: () -> T, alTerminar: (T) -> Unit, alFallar: (Exception) -> Unit = {}) {
        val mia = generacion.incrementAndGet()
        ejecutor.execute {
            val resultado: Result<T> = try {
                Result.success(consulta())
            } catch (e: Exception) {
                Result.failure(e)
            }
            publicar(Runnable {
                // Una recarga posterior deja obsoleta esta respuesta
                if (mia != generacion.get()) return@Runnable
                resultado.fold(alTerminar) { error -> alFallar(error as? Exception ?: RuntimeException(error)) }
            })
        }
    }
}

// Tarea programada que puede cancelarse antes de ejecutarse
fun interface Cancelable {
    fun cancelar()
}

// Programa tareas con retraso (Handler en la app, reloj falso en pruebas)
fun interface Programador {
    fun programar(retrasoMs: Long, tarea: () -> Unit): Cancelable
}

// Aplica una acción una sola vez con el último valor, tras una pausa sin cambios (LIB-2)
class Antirrebote<T>(
    private val esperaMs: Long,
    private val programador: Programador,
    private val accion: (T) -> Unit
) {
    private var pendiente: Cancelable? = null

    fun enviar(valor: T) {
        pendiente?.cancelar()
        pendiente = programador.programar(esperaMs) { accion(valor) }
    }

    fun cancelar() {
        pendiente?.cancelar()
        pendiente = null
    }

    companion object {
        // Pausa de escritura del buscador de la biblioteca
        const val ESPERA_BUSQUEDA_MS = 250L
    }
}

// Calcula diferencias de listas fuera del hilo de la interfaz y aplica solo las del cambio más reciente (LIB-3)
class DiferenciasEnSegundoPlano<T>(
    ejecutor: Executor,
    publicar: (Runnable) -> Unit,
    private val mismoElemento: (T, T) -> Boolean,
    inicial: List<T> = emptyList()
) {
    private val cargador = CargadorUltimoResultado<DiffUtil.DiffResult>(ejecutor, publicar)

    // Lista actualmente aplicada (la que ve el oyente)
    var lista: List<T> = inicial.toList()
        private set

    // contenidoCambiado obliga a redibujar todas las filas (por ejemplo, cuando cambió la pista activa)
    fun enviar(
        nueva: List<T>,
        destino: ListUpdateCallback,
        contenidoCambiado: Boolean = false,
        alAplicar: (List<T>) -> Unit = {}
    ) {
        val previa = lista
        val copia = nueva.toList()
        cargador.cargar(
            consulta = {
                DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                    override fun getOldListSize(): Int = previa.size
                    override fun getNewListSize(): Int = copia.size
                    override fun areItemsTheSame(o: Int, n: Int): Boolean = mismoElemento(previa[o], copia[n])
                    override fun areContentsTheSame(o: Int, n: Int): Boolean =
                        !contenidoCambiado && previa[o] == copia[n]
                })
            },
            alTerminar = { diff ->
                lista = copia
                // La lista se actualiza antes de avisar los cambios para que la vista lea datos consistentes
                alAplicar(copia)
                diff.dispatchUpdatesTo(destino)
            }
        )
    }
}

// Programador real sobre un Handler del hilo principal
class ProgramadorHandler(private val handler: android.os.Handler) : Programador {
    override fun programar(retrasoMs: Long, tarea: () -> Unit): Cancelable {
        val ejecutable = Runnable { tarea() }
        handler.postDelayed(ejecutable, retrasoMs)
        return Cancelable { handler.removeCallbacks(ejecutable) }
    }
}
