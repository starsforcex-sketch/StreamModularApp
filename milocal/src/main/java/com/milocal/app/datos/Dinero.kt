package com.milocal.app.datos

import java.util.Locale

/**
 * Precios en centavos: se guarda y se suma con enteros, y sólo se formatea al mostrar.
 * Se usa Locale.US al formatear para que el separador decimal sea siempre el punto.
 */
object Dinero {

    /** "L 1,234.50" */
    fun formatear(centavos: Long): String =
        "L " + String.format(Locale.US, "%,.2f", centavos / 100.0)

    /** "1234.50" (para editar en un campo de texto). */
    fun aTexto(centavos: Long): String =
        String.format(Locale.US, "%.2f", centavos / 100.0)

    /**
     * Lee lo que escribió el usuario: acepta "25", "25.5", "25,50", "L 25" y espacios.
     * Devuelve null si no es un precio válido.
     */
    fun aCentavos(texto: String): Long? {
        val limpio = texto.trim()
            .replace(",", ".")
            .replace("L", "")
            .replace("l", "")
            .replace(" ", "")
        if (limpio.isEmpty()) return null
        val numero = limpio.toDoubleOrNull() ?: return null
        if (numero < 0 || numero > 9_999_999) return null
        return Math.round(numero * 100)
    }
}
