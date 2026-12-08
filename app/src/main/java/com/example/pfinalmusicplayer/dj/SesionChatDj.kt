package com.example.pfinalmusicplayer.dj

// Burbuja renderizable en la interfaz del estudio conversacional
data class MensajeChatUi(
    val id: Long,
    val esUsuario: Boolean,
    val texto: String,
    val etiquetasAcciones: List<String> = emptyList(),
    val sugerencias: List<String> = emptyList(),
    val esError: Boolean = false,
    val ordenOriginalReintento: String = ""
)

// Mantiene la conversación viva al cerrar o rotar el panel durante la misma sesión de la app
object SesionChatDj {

    private var nextId = 1L
    val mensajes: MutableList<MensajeChatUi> = mutableListOf()
    val historialTurnos: MutableList<TurnoConversacionDj> = mutableListOf()
    var vozActiva: Boolean = false

    fun nuevoId(): Long = nextId++

    fun registrarTurno(rolUsuario: Boolean, texto: String) {
        val limpio = texto.trim().take(400)
        if (limpio.isEmpty()) return
        historialTurnos += TurnoConversacionDj(rolUsuario = rolUsuario, texto = limpio)
        while (historialTurnos.size > 10) {
            historialTurnos.removeAt(0)
        }
    }

    fun agregarMensaje(mensaje: MensajeChatUi) {
        mensajes += mensaje
        while (mensajes.size > 40) {
            mensajes.removeAt(0)
        }
    }

    fun limpiar() {
        mensajes.clear()
        historialTurnos.clear()
    }
}
