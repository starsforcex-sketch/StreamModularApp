package com.streammodular.app.spec

/**
 * Última extracción de servidores tal cual ocurrió (HTTP, tamaño, de dónde salió la lista
 * y cuántos enlaces quedaron). Se muestra en la app desde "Diagnóstico" para poder arreglar
 * un sitio sin adivinar.
 */
object Diagnostico {

    @Volatile
    var ultimo: String = ""
        private set

    fun anotar(texto: String) {
        ultimo = texto
    }

    fun limpiar() {
        ultimo = ""
    }
}
