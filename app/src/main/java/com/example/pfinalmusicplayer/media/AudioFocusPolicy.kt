package com.example.pfinalmusicplayer.media

// Eventos de audio del sistema en lenguaje propio, sin tipos de Android, para probarlos en JVM
enum class EventoAudio {
    PERDIDA_PERMANENTE, // otra app toma el audio indefinidamente
    PERDIDA_TEMPORAL,   // llamada o asistente de voz: el audio volverá
    AVISO_BREVE,        // notificación corta que pide sonar encima (Android 8+ atenúa solo)
    RECUPERADO,         // el sistema devuelve el audio
    AUDIFONOS_FUERA     // se desconectan audífonos o la salida externa
}

// Lo que el reproductor debe hacer ante un evento de audio
enum class ComandoAudio { NINGUNO, PAUSAR, ATENUAR, RESTAURAR_VOLUMEN, REANUDAR }

// Memoria mínima entre eventos: si se pausó por una interrupción temporal y si un aviso atenúa
data class EstadoFoco(
    val reanudarAlRecuperar: Boolean = false,
    val atenuadoPorAviso: Boolean = false
)

data class DecisionFoco(val estado: EstadoFoco, val comando: ComandoAudio)

// Reglas puras del foco de audio (MED-6..MED-9) y del volumen combinado con la voz de Velvet AI (MED-8)
object PoliticaFocoAudio {

    const val VOLUMEN_VOZ = 0.22f
    const val VOLUMEN_AVISO = 0.3f

    fun decidir(estado: EstadoFoco, evento: EventoAudio, sonando: Boolean): DecisionFoco = when (evento) {
        EventoAudio.PERDIDA_PERMANENTE,
        EventoAudio.AUDIFONOS_FUERA ->
            DecisionFoco(EstadoFoco(), if (sonando) ComandoAudio.PAUSAR else ComandoAudio.NINGUNO)
        EventoAudio.PERDIDA_TEMPORAL ->
            if (sonando) {
                DecisionFoco(estado.copy(reanudarAlRecuperar = true), ComandoAudio.PAUSAR)
            } else {
                DecisionFoco(estado, ComandoAudio.NINGUNO)
            }
        EventoAudio.AVISO_BREVE ->
            if (sonando) {
                DecisionFoco(estado.copy(atenuadoPorAviso = true), ComandoAudio.ATENUAR)
            } else {
                DecisionFoco(estado, ComandoAudio.NINGUNO)
            }
        EventoAudio.RECUPERADO -> when {
            estado.reanudarAlRecuperar -> DecisionFoco(EstadoFoco(), ComandoAudio.REANUDAR)
            estado.atenuadoPorAviso -> DecisionFoco(EstadoFoco(), ComandoAudio.RESTAURAR_VOLUMEN)
            else -> DecisionFoco(estado, ComandoAudio.NINGUNO)
        }
    }

    // La voz de Velvet AI y el aviso breve atenúan por separado: manda la atenuación más baja
    fun volumenEfectivo(vozHablando: Boolean, atenuadoPorAviso: Boolean): Float = minOf(
        if (vozHablando) VOLUMEN_VOZ else 1f,
        if (atenuadoPorAviso) VOLUMEN_AVISO else 1f
    )
}

// Puerto hacia el sistema de audio del dispositivo (foco y aviso de audífonos desconectados)
interface SistemaAudio {
    fun solicitarFoco(): Boolean
    fun liberarFoco()
    fun escucharAudifonos(activo: Boolean)
}

// Puerto hacia el reproductor único, para pausar o reanudar sin contarlo como acción del oyente
interface ReproductorFoco {
    fun estaSonando(): Boolean
    fun pausarPorSistema()
    fun reanudarPorSistema()
    fun aplicarVolumen(volumen: Float)
}

// Coordina foco de audio, audífonos y atenuación de voz sobre el reproductor único
class CoordinadorFocoAudio(
    private val sistema: SistemaAudio,
    private val reproductor: ReproductorFoco
) {
    private var estado = EstadoFoco()
    private var vozHablando = false

    // Antes de sonar pide el audio al sistema; si lo niega la pista queda en pausa (MED-10)
    fun antesDeSonar(): Boolean {
        val concedido = sistema.solicitarFoco()
        if (concedido) {
            estado = EstadoFoco()
            sistema.escucharAudifonos(true)
            aplicarVolumen()
        }
        return concedido
    }

    // Pausa elegida por el oyente: olvida cualquier reanudación pendiente y libera el audio (MED-7)
    fun pausaDelOyente() {
        estado = estado.copy(reanudarAlRecuperar = false)
        sistema.escucharAudifonos(false)
        sistema.liberarFoco()
    }

    fun alEvento(evento: EventoAudio) {
        val decision = PoliticaFocoAudio.decidir(estado, evento, reproductor.estaSonando())
        estado = decision.estado
        when (decision.comando) {
            ComandoAudio.PAUSAR -> {
                reproductor.pausarPorSistema()
                sistema.escucharAudifonos(false)
                // Solo una interrupción temporal conserva el foco para reanudar al recuperarlo
                if (!estado.reanudarAlRecuperar) sistema.liberarFoco()
            }
            ComandoAudio.REANUDAR -> {
                reproductor.reanudarPorSistema()
                sistema.escucharAudifonos(true)
            }
            ComandoAudio.ATENUAR,
            ComandoAudio.RESTAURAR_VOLUMEN,
            ComandoAudio.NINGUNO -> Unit
        }
        aplicarVolumen()
    }

    // La voz de Velvet AI pide atenuar la música mientras lee la respuesta
    fun vozHablando(activa: Boolean) {
        vozHablando = activa
        aplicarVolumen()
    }

    private fun aplicarVolumen() {
        reproductor.aplicarVolumen(PoliticaFocoAudio.volumenEfectivo(vozHablando, estado.atenuadoPorAviso))
    }
}
