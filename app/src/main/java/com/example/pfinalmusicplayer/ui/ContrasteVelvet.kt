package com.example.pfinalmusicplayer.ui

import kotlin.math.pow

// Contraste WCAG sobre colores ARGB en Kotlin puro (sin android.graphics) para probarlo en JVM
object ContrasteVelvet {

    private const val BLANCO = 0xFFFFFFFF.toInt()
    private const val OPACO = 0xFF000000.toInt()

    // Luminancia relativa WCAG 2.x de un color sRGB
    fun luminancia(color: Int): Double {
        fun lineal(canal: Int): Double {
            val c = canal / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lineal(color shr 16 and 0xFF) +
            0.7152 * lineal(color shr 8 and 0xFF) +
            0.0722 * lineal(color and 0xFF)
    }

    fun contraste(a: Int, b: Int): Double {
        val la = luminancia(a)
        val lb = luminancia(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    // Aclara el acento mezclándolo con blanco (lo que conserva su tono) solo lo necesario para
    // alcanzar el contraste mínimo contra todos los fondos dados (UI-1)
    fun acentoLegible(acento: Int, vararg fondos: Int, minimo: Double = 4.5): Int {
        val base = acento or OPACO
        fun cumple(color: Int) = fondos.all { contraste(color, it) >= minimo }
        if (cumple(base)) return base
        if (!cumple(BLANCO)) return BLANCO

        var bajo = 0.0
        var alto = 1.0
        repeat(24) {
            val medio = (bajo + alto) / 2
            if (cumple(mezclarConBlanco(base, medio))) alto = medio else bajo = medio
        }
        var resultado = mezclarConBlanco(base, alto)
        var t = alto
        while (!cumple(resultado) && t < 1.0) {
            t = (t + 0.01).coerceAtMost(1.0)
            resultado = mezclarConBlanco(base, t)
        }
        return resultado
    }

    private fun mezclarConBlanco(color: Int, t: Double): Int {
        fun canal(c: Int) = (c + (255 - c) * t).toInt().coerceIn(0, 255)
        return OPACO or (canal(color shr 16 and 0xFF) shl 16) or (canal(color shr 8 and 0xFF) shl 8) or canal(color and 0xFF)
    }
}
