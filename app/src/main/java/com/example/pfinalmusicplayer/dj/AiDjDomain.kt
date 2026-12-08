package com.example.pfinalmusicplayer.dj

import com.example.pfinalmusicplayer.StudioPreset

// Resumen liviano de una pista local o remota que entra por el puerto del asistente musical
data class CancionResumen(
    val indice: Int,
    val titulo: String,
    val artista: String,
    val duracionMs: Long,
    val genero: String = "",
    val esRemota: Boolean = false
)

// Turno previo del historial para mantener contexto multiturno en la conversación
data class TurnoConversacionDj(
    val rolUsuario: Boolean,
    val texto: String
)

// Pista completa sugerida y pre-validada desde el catálogo en línea para reproducción inmediata
data class PistaCatalogoSugerida(
    val idRemoto: String,
    val titulo: String,
    val artista: String,
    val album: String,
    val genero: String,
    val duracionMs: Long,
    val urlAudio: String,
    val urlCaratula: String,
    val licencia: String = "CC"
)

// Estado instantáneo del reproductor enviado al asistente musical sin exponer detalles de Android
data class ConsultaDj(
    val mensaje: String,
    val indiceActual: Int,
    val canciones: List<CancionResumen>,
    val reproduciendo: Boolean,
    val aleatorioActivo: Boolean,
    val repetirActivo: Boolean,
    val velocidad: Float,
    val perfilAcustico: StudioPreset,
    val gravesPorciento: Int,
    val posicionActualMs: Long = 0L,
    val duracionActualMs: Long = 0L,
    val gananciasBandasDb: List<Int> = listOf(0, 0, 0, 0, 0),
    val tieneCaratulaPersonalizada: Boolean = false,
    val historial: List<TurnoConversacionDj> = emptyList()
)

// Conjunto cerrado de acciones de dominio permitidas sobre el reproductor y el estudio acústico
sealed interface AccionDj {
    data class ReproducirPista(val indice: Int) : AccionDj
    data object Pausar : AccionDj
    data object Reanudar : AccionDj
    data object Siguiente : AccionDj
    data object Anterior : AccionDj
    data class AlternarAleatorio(val activo: Boolean) : AccionDj
    data class AlternarRepetir(val activo: Boolean) : AccionDj
    data class CambiarVelocidad(val velocidad: Float) : AccionDj
    data class AplicarPerfilAcustico(val perfil: StudioPreset) : AccionDj
    data class AjustarGraves(val porciento: Int) : AccionDj
    data class AjustarBandasEq(val gananciasDb: List<Int>) : AccionDj
    data class SaltarPosicion(val posicionMs: Long? = null, val deltaMs: Long? = null) : AccionDj
    data object MostrarLetraSincronizada : AccionDj
    data class GestionarCaratulaHd(val restaurarOriginal: Boolean = false) : AccionDj
    data class AlternarEspectro(val fftVivo: Boolean = true) : AccionDj
    data class AlternarFavoritoActual(val activo: Boolean = true) : AccionDj
    data class BuscarEnCatalogoEnLinea(
        val termino: String,
        val reproducirInmediato: Boolean = true,
        val pistasPrebuscadas: List<PistaCatalogoSugerida> = emptyList()
    ) : AccionDj
    data class AccionDesconocida(val codigo: String) : AccionDj
    data object SoloResponder : AccionDj
}

// Errores semánticos del puerto de diálogo musical
enum class ErrorDj {
    ENTRADA_INVALIDA,
    SALIDA_INVALIDA,
    NO_DISPONIBLE,
    LIMITE_EXCEDIDO,
    TIEMPO_AGOTADO,
    SIN_RED,
    CANCELADA,
    FALLO_INTERNO
}

// Avisos al oyente en español sin jerga técnica; los fallos invitan a reintentar la misma instrucción (AIDJ-7, AIDJ-15)
object AvisosDj {
    const val MUCHAS_PETICIONES = "Velvet AI recibió muchas peticiones seguidas. Espera unos segundos y toca Reintentar."
    const val NO_DISPONIBLE = "Velvet AI no está disponible en este momento. Toca Reintentar en un momento."
    const val TIEMPO_AGOTADO = "Velvet AI tardó demasiado en responder. Toca Reintentar."
    const val SIN_CONEXION = "No hay conexión con Velvet AI. Revisa tu internet y toca Reintentar."
    const val RESPUESTA_ININTELIGIBLE = "Velvet AI respondió algo que no pude entender. Toca Reintentar."
    const val ACCESO_RECHAZADO = "Velvet AI rechazó el acceso de esta app. Revisa la configuración del asistente y toca Reintentar."
    const val FALLO_INTERNO = "Algo salió mal al procesar tu petición. Toca Reintentar."
    const val CANCELADA = "Consulta cancelada."
}

// Respuesta validable entregada por cualquier adaptador del asistente
sealed interface ResultadoDj {
    data class Exito(
        val textoRespuesta: String,
        val accion: AccionDj,
        val accionesAdicionales: List<AccionDj> = emptyList(),
        val sugerencias: List<String> = emptyList(),
        // Acciones propuestas que el validador descartó por inválidas o por exceder el tope (AIDJ-3)
        val accionesOmitidas: List<AccionDj> = emptyList()
    ) : ResultadoDj

    data class Fallo(val error: ErrorDj, val mensajeUsuario: String) : ResultadoDj
}

// Puerto de dominio propietario de las consultas al asistente; los adaptadores se acoplan a él
fun interface AsistenteMusicalPort {
    fun interpretar(consulta: ConsultaDj): ResultadoDj
}

// Contrato que ejecuta acciones validadas sobre el reproductor y el estudio acústico activos
interface ReproductorDjControl {
    fun reproducirIndice(indice: Int)
    fun pausar()
    fun reanudar()
    fun siguiente()
    fun anterior()
    fun establecerAleatorio(activo: Boolean)
    fun establecerRepetir(activo: Boolean)
    fun establecerVelocidad(velocidad: Float)
    fun aplicarPerfilAcustico(perfil: StudioPreset)
    fun ajustarGraves(porciento: Int)
    fun aplicarBandasEq(gananciasDb: List<Int>) {}
    fun saltarPosicion(posicionMs: Long?, deltaMs: Long?) {}
    fun mostrarLetra() {}
    fun gestionarCaratulaHd(restaurarOriginal: Boolean) {}
    fun alternarEspectro(fftVivo: Boolean) {}
    fun establecerFavoritoActual(activo: Boolean) {}
    fun buscarYReproducirEnLinea(termino: String, reproducirInmediato: Boolean) {}
    fun reproducirPistasSugeridas(
        termino: String,
        pistas: List<PistaCatalogoSugerida>,
        reproducirInmediato: Boolean
    ) {
        buscarYReproducirEnLinea(termino, reproducirInmediato)
    }
}

// Valida toda respuesta cruda del puerto antes de permitir cambios sobre la reproducción
object ValidadorResultadoDj {

    val VELOCIDADES_VALIDAS = setOf(0.75f, 1.0f, 1.25f, 1.5f)
    private const val MAX_POSICION_MS = 7_200_000L
    private const val MAX_DELTA_MS = 600_000L
    // Tope de acciones por turno; las válidas que lo exceden se informan como omitidas
    const val MAX_ACCIONES_POR_TURNO = 4

    // Valida cada acción por separado: se conservan las válidas y se omiten las demás;
    // solo se rechaza la respuesta completa si ninguna acción es válida (AIDJ-3)
    fun validar(consulta: ConsultaDj, crudo: ResultadoDj): ResultadoDj {
        if (crudo !is ResultadoDj.Exito) return crudo
        if (crudo.textoRespuesta.isBlank()) {
            return ResultadoDj.Fallo(ErrorDj.SALIDA_INVALIDA, "El asistente devolvió una respuesta vacía.")
        }

        val propuestas = (listOf(crudo.accion) + crudo.accionesAdicionales).distinct()
        val (validas, invalidas) = propuestas.partition { esAccionValida(consulta, it) }
        if (validas.isEmpty()) {
            return ResultadoDj.Fallo(
                ErrorDj.SALIDA_INVALIDA,
                "Se rechazó una orden fuera de rango o no reconocida sin alterar la música."
            )
        }
        val aplicables = validas.take(MAX_ACCIONES_POR_TURNO)
        return crudo.copy(
            accion = aplicables.first(),
            accionesAdicionales = aplicables.drop(1),
            // Validar dos veces (híbrido y coordinador) no debe borrar lo omitido en la primera (AIDJ-17)
            accionesOmitidas = crudo.accionesOmitidas + invalidas + validas.drop(MAX_ACCIONES_POR_TURNO)
        )
    }

    private fun esAccionValida(consulta: ConsultaDj, accion: AccionDj): Boolean = when (accion) {
        is AccionDj.ReproducirPista -> accion.indice in consulta.canciones.indices
        is AccionDj.CambiarVelocidad -> accion.velocidad in VELOCIDADES_VALIDAS
        is AccionDj.AplicarPerfilAcustico -> accion.perfil != StudioPreset.CUSTOM
        is AccionDj.AjustarGraves -> accion.porciento in 0..100
        is AccionDj.AjustarBandasEq ->
            accion.gananciasDb.size == 5 && accion.gananciasDb.all { it in -12..12 }
        is AccionDj.SaltarPosicion ->
            (accion.posicionMs != null && accion.posicionMs in 0L..MAX_POSICION_MS) ||
                (accion.deltaMs != null && accion.deltaMs in -MAX_DELTA_MS..MAX_DELTA_MS)
        is AccionDj.BuscarEnCatalogoEnLinea ->
            accion.termino.isNotBlank() && accion.termino.length <= 120
        is AccionDj.AccionDesconocida -> false
        is AccionDj.Pausar,
        is AccionDj.Reanudar,
        is AccionDj.Siguiente,
        is AccionDj.Anterior,
        is AccionDj.AlternarAleatorio,
        is AccionDj.AlternarRepetir,
        is AccionDj.MostrarLetraSincronizada,
        is AccionDj.GestionarCaratulaHd,
        is AccionDj.AlternarEspectro,
        is AccionDj.AlternarFavoritoActual,
        is AccionDj.SoloResponder -> true
    }
}

// Caso de uso principal: valida la entrada, consulta al puerto, verifica la salida y aplica la acción
class CoordinadorAiDj(
    private val puerto: AsistenteMusicalPort,
    private val control: ReproductorDjControl
) {
    // Interpreta y aplica en el mismo hilo; el panel usa TurnoDj para separar ambas fases
    fun procesar(consulta: ConsultaDj): ResultadoDj {
        val validado = interpretar(consulta)
        if (validado is ResultadoDj.Exito) aplicar(validado)
        return validado
    }

    // Fase 1 (hilo de trabajo): consulta y valida sin tocar la reproducción; nunca lanza excepciones (AIDJ-15)
    fun interpretar(consulta: ConsultaDj): ResultadoDj {
        if (consulta.mensaje.isBlank()) {
            return ResultadoDj.Exito(EJEMPLOS_USO, AccionDj.SoloResponder)
        }
        return try {
            ValidadorResultadoDj.validar(consulta, puerto.interpretar(consulta))
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            ResultadoDj.Fallo(ErrorDj.CANCELADA, AvisosDj.CANCELADA)
        } catch (_: Exception) {
            ResultadoDj.Fallo(ErrorDj.FALLO_INTERNO, AvisosDj.FALLO_INTERNO)
        }
    }

    // Fase 2 (hilo principal): aplica las acciones validadas; una acción que falla no detiene a las demás.
    // Devuelve las acciones que fallaron al aplicarse (AIDJ-15, AIDJ-17)
    fun aplicar(resultado: ResultadoDj.Exito): List<AccionDj> {
        val acciones = (listOf(resultado.accion) + resultado.accionesAdicionales)
            .distinct()
            .take(ValidadorResultadoDj.MAX_ACCIONES_POR_TURNO)
        return acciones.filter { accion ->
            try {
                aplicarAccion(accion)
                false
            } catch (_: Exception) {
                true
            }
        }
    }

    private fun aplicarAccion(accion: AccionDj) {
        when (accion) {
            is AccionDj.ReproducirPista -> control.reproducirIndice(accion.indice)
            is AccionDj.Pausar -> control.pausar()
            is AccionDj.Reanudar -> control.reanudar()
            is AccionDj.Siguiente -> control.siguiente()
            is AccionDj.Anterior -> control.anterior()
            is AccionDj.AlternarAleatorio -> control.establecerAleatorio(accion.activo)
            is AccionDj.AlternarRepetir -> control.establecerRepetir(accion.activo)
            is AccionDj.CambiarVelocidad -> control.establecerVelocidad(accion.velocidad)
            is AccionDj.AplicarPerfilAcustico -> control.aplicarPerfilAcustico(accion.perfil)
            is AccionDj.AjustarGraves -> control.ajustarGraves(accion.porciento)
            is AccionDj.AjustarBandasEq -> control.aplicarBandasEq(accion.gananciasDb)
            is AccionDj.SaltarPosicion -> control.saltarPosicion(accion.posicionMs, accion.deltaMs)
            is AccionDj.MostrarLetraSincronizada -> control.mostrarLetra()
            is AccionDj.GestionarCaratulaHd -> control.gestionarCaratulaHd(accion.restaurarOriginal)
            is AccionDj.AlternarEspectro -> control.alternarEspectro(accion.fftVivo)
            is AccionDj.AlternarFavoritoActual -> control.establecerFavoritoActual(accion.activo)
            is AccionDj.BuscarEnCatalogoEnLinea -> if (accion.pistasPrebuscadas.isNotEmpty()) {
                control.reproducirPistasSugeridas(accion.termino, accion.pistasPrebuscadas, accion.reproducirInmediato)
            } else {
                control.buscarYReproducirEnLinea(accion.termino, accion.reproducirInmediato)
            }
            is AccionDj.AccionDesconocida,
            is AccionDj.SoloResponder -> Unit
        }
    }

    companion object {
        const val EJEMPLOS_USO =
            "Prueba con ejemplos como: \"pon synthwave libre de derechos\", \"ecualiza para audífonos\", \"muestra la letra\" o \"graves al 75%\"."
    }
}

// Resultado de intentar aplicar un turno del asistente sobre la reproducción
enum class AplicacionTurno { CANCELADO, NADA_QUE_APLICAR, APLICADO, CON_FALLAS }

// Lo que el asistente realmente hizo en un turno: aplicado, omitido por inválido y fallido al aplicarse
data class InformeTurnoDj(
    val aplicadas: List<AccionDj>,
    val omitidas: List<AccionDj>,
    val fallidas: List<AccionDj>
) {
    val completo: Boolean get() = omitidas.isEmpty() && fallidas.isEmpty()
}

// Describe acciones en español llano para el oyente y para el historial del asistente
object DescripcionAccionDj {

    fun describir(accion: AccionDj, canciones: List<CancionResumen>): String? = when (accion) {
        is AccionDj.ReproducirPista ->
            canciones.getOrNull(accion.indice)?.let { "reproducir «${it.titulo}»" } ?: "reproducir una pista que no existe"
        is AccionDj.Pausar -> "pausar"
        is AccionDj.Reanudar -> "reanudar"
        is AccionDj.Siguiente -> "pasar a la siguiente"
        is AccionDj.Anterior -> "volver a la anterior"
        is AccionDj.AlternarAleatorio -> if (accion.activo) "activar aleatorio" else "desactivar aleatorio"
        is AccionDj.AlternarRepetir -> if (accion.activo) "activar repetir" else "desactivar repetir"
        is AccionDj.CambiarVelocidad -> "cambiar la velocidad a ${formatearVelocidad(accion.velocidad)}x"
        is AccionDj.AplicarPerfilAcustico -> "aplicar el perfil ${accion.perfil.label}"
        is AccionDj.AjustarGraves -> "poner los graves al ${accion.porciento} %"
        is AccionDj.AjustarBandasEq -> "ajustar el ecualizador"
        is AccionDj.SaltarPosicion -> "mover la posición de la pista"
        is AccionDj.MostrarLetraSincronizada -> "mostrar la letra"
        is AccionDj.GestionarCaratulaHd ->
            if (accion.restaurarOriginal) "restaurar la carátula original" else "buscar la carátula HD"
        is AccionDj.AlternarEspectro -> "cambiar el visualizador"
        is AccionDj.AlternarFavoritoActual ->
            if (accion.activo) "marcar la canción como favorita" else "quitar la canción de favoritas"
        is AccionDj.BuscarEnCatalogoEnLinea -> "buscar «${accion.termino}» en el catálogo"
        is AccionDj.AccionDesconocida -> "una orden que no reconozco"
        is AccionDj.SoloResponder -> null
    }

    fun describirLista(acciones: List<AccionDj>, canciones: List<CancionResumen>): String =
        acciones.mapNotNull { describir(it, canciones) }.distinct().joinToString(", ")

    private fun formatearVelocidad(v: Float): String =
        if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()
}

// Turno cancelable del asistente: se interpreta en segundo plano y se aplica en el hilo principal
// solo si el oyente no cerró el panel mientras tanto (AIDJ-14)
class TurnoDj(
    private val coordinador: CoordinadorAiDj,
    private val consulta: ConsultaDj
) {
    @Volatile
    var cancelado: Boolean = false
        private set

    private var resultado: ResultadoDj? = null

    // Informe del turno aplicado; nulo si no hubo nada que aplicar
    var informe: InformeTurnoDj? = null
        private set

    fun cancelar() {
        cancelado = true
    }

    fun interpretar(): ResultadoDj = coordinador.interpretar(consulta).also { resultado = it }

    fun aplicarSiVigente(resultado: ResultadoDj): AplicacionTurno {
        this.resultado = resultado
        if (cancelado) return AplicacionTurno.CANCELADO
        if (resultado !is ResultadoDj.Exito) return AplicacionTurno.NADA_QUE_APLICAR
        val fallidas = coordinador.aplicar(resultado)
        val propuestas = (listOf(resultado.accion) + resultado.accionesAdicionales).distinct()
        val reporte = InformeTurnoDj(
            aplicadas = propuestas.filter { it !in fallidas },
            omitidas = resultado.accionesOmitidas,
            fallidas = fallidas
        )
        informe = reporte
        return if (reporte.completo) AplicacionTurno.APLICADO else AplicacionTurno.CON_FALLAS
    }

    // Aviso en español cuando el turno quedó incompleto: qué se hizo y qué no (AIDJ-17)
    fun avisoParaOyente(): String? {
        val reporte = informe?.takeUnless { it.completo } ?: return null
        val hecho = DescripcionAccionDj.describirLista(reporte.aplicadas, consulta.canciones)
        val noHecho = DescripcionAccionDj.describirLista(reporte.omitidas + reporte.fallidas, consulta.canciones)
        return buildString {
            if (hecho.isNotEmpty()) append("Hice: ").append(hecho).append(". ")
            append("No pude: ").append(noHecho.ifEmpty { "parte de tu petición" }).append(". ")
            append("Toca Reintentar si quieres intentarlo de nuevo.")
        }
    }

    // Turno del asistente para el historial, con el resultado real primero para que quepa en el recorte (AIDJ-18)
    fun turnoParaHistorial(): TurnoConversacionDj? {
        if (cancelado) return null
        val nota = when (val r = resultado ?: return null) {
            is ResultadoDj.Fallo -> "[Resultado real del turno: no se completó (${r.mensajeUsuario})]"
            is ResultadoDj.Exito -> {
                val reporte = informe ?: return null
                val partes = listOf(
                    "hecho" to reporte.aplicadas,
                    "omitido" to reporte.omitidas,
                    "falló" to reporte.fallidas
                ).mapNotNull { (etiqueta, acciones) ->
                    DescripcionAccionDj.describirLista(acciones, consulta.canciones)
                        .takeIf { it.isNotEmpty() }
                        ?.let { "$etiqueta: $it" }
                }
                val resumen = if (partes.isEmpty()) "solo respuesta" else partes.joinToString("; ")
                "[Resultado real del turno: $resumen] ${r.textoRespuesta}"
            }
        }
        return TurnoConversacionDj(rolUsuario = false, texto = nota.take(LIMITE_TEXTO_HISTORIAL))
    }

    private companion object {
        const val LIMITE_TEXTO_HISTORIAL = 400
    }
}
