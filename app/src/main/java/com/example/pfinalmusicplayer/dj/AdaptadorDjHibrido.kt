package com.example.pfinalmusicplayer.dj

// Adaptador híbrido: prioriza la nube y, si no está disponible, responde con el motor local del teléfono
// avisándolo en la respuesta; el oyente puede desactivar ese respaldo (AIDJ-7, AIDJ-12, AIDJ-24)
class AdaptadorDjHibrido(
    private val local: AsistenteMusicalPort,
    private val remoto: AsistenteMusicalPort?,
    private val remotoActivo: () -> Boolean,
    private val permitirRespaldoLocal: () -> Boolean = { true }
) : AsistenteMusicalPort {

    override fun interpretar(consulta: ConsultaDj): ResultadoDj {
        val nube = remoto?.takeIf { remotoActivo() }
            ?: return if (permitirRespaldoLocal()) {
                responderConMotorLocal(consulta)
            } else {
                ResultadoDj.Fallo(
                    ErrorDj.NO_DISPONIBLE,
                    "El asistente está en modo nube exclusivo, pero no hay una URL o token configurado."
                )
            }

        val crudoRemoto = try {
            nube.interpretar(consulta)
        } catch (_: Exception) {
            ResultadoDj.Fallo(
                ErrorDj.NO_DISPONIBLE,
                "No se pudo completar la consulta en la nube en este momento."
            )
        }

        return when (val validado = ValidadorResultadoDj.validar(consulta, crudoRemoto)) {
            is ResultadoDj.Exito -> validado
            // Una consulta cancelada se descarta: no tiene sentido responderla con el motor local (AIDJ-14)
            is ResultadoDj.Fallo ->
                if (validado.error == ErrorDj.CANCELADA || !permitirRespaldoLocal()) validado
                else responderConMotorLocal(consulta)
        }
    }

    // Respuesta del motor local marcada para que el oyente sepa que no viene de la nube (AIDJ-24)
    private fun responderConMotorLocal(consulta: ConsultaDj): ResultadoDj =
        when (val respaldo = local.interpretar(consulta)) {
            is ResultadoDj.Exito -> respaldo.copy(textoRespuesta = "$AVISO_RESPALDO_LOCAL ${respaldo.textoRespuesta}")
            is ResultadoDj.Fallo -> respaldo
        }

    companion object {
        const val AVISO_RESPALDO_LOCAL = "(Respaldo local)"
    }
}

// Estado que muestra el panel del asistente: nube, respaldo local o sin asistente (AIDJ-24)
enum class ModoAsistenteDj { NUBE, RESPALDO_LOCAL, SIN_ASISTENTE }

object IndicadorModoDj {
    // La nube solo cuenta con URL HTTPS y token; si la última respuesta vino del motor local, se muestra el respaldo
    fun resolver(config: ConfigDjRemoto?, ultimaRespuestaFueLocal: Boolean): ModoAsistenteDj {
        val nubeConfigurada = config != null && config.activo && config.appToken.isNotBlank() &&
            config.baseUrl.trim().startsWith("https://", ignoreCase = true)
        val respaldoPermitido = config?.respaldoLocalPermitido ?: true
        return when {
            nubeConfigurada && !ultimaRespuestaFueLocal -> ModoAsistenteDj.NUBE
            respaldoPermitido -> ModoAsistenteDj.RESPALDO_LOCAL
            else -> ModoAsistenteDj.SIN_ASISTENTE
        }
    }

    fun esRespuestaLocal(texto: String): Boolean = texto.startsWith(AdaptadorDjHibrido.AVISO_RESPALDO_LOCAL)
}
