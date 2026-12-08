package com.example.pfinalmusicplayer.library

// Decide qué hacer después de pedir el teclado del buscador tras un toque del oyente (LIB-4, LIB-5).
// Es lógica pura para probarla sin Android: la pantalla informa lo que ve y aplica el paso indicado.
object PoliticaTecladoBusqueda {

    // Intentos de pedir el teclado: el primero y hasta dos más si aún no aparece
    const val MAX_INTENTOS = 3

    // Pausa entre cada intento y la comprobación de si el teclado ya se ve (3 × 250 ms < 1 s)
    const val ESPERA_COMPROBACION_MS = 250L

    // Siguiente paso de la secuencia
    sealed interface Paso {
        // Pedir el teclado (de nuevo) y comprobar tras la pausa
        data object PedirTeclado : Paso

        // Se agotaron los intentos con un teclado físico conectado: avisar al oyente
        data object AvisarTecladoFisico : Paso

        // Nada más que hacer: el teclado ya se ve, el buscador perdió el foco o se agotaron los intentos
        data object Terminar : Paso
    }

    // intentosHechos: cuántas veces se pidió ya el teclado en esta secuencia (0 al empezar)
    fun siguiente(intentosHechos: Int, tecladoVisible: Boolean, buscadorEnfocado: Boolean, tecladoFisicoActivo: Boolean): Paso =
        when {
            tecladoVisible || !buscadorEnfocado -> Paso.Terminar
            intentosHechos < MAX_INTENTOS -> Paso.PedirTeclado
            tecladoFisicoActivo -> Paso.AvisarTecladoFisico
            else -> Paso.Terminar
        }
}
