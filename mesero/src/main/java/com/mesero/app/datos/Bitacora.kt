package com.mesero.app.datos

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cuaderno chico donde la app anota por dónde va.
 * Sirve para saber en qué paso se cerró, sin necesidad de conectar el teléfono.
 */
object Bitacora {

    private const val MAXIMO_LINEAS = 200

    fun archivo(contexto: Context): File = File(contexto.filesDir, "bitacora.txt")

    fun archivoDeError(contexto: Context): File = File(contexto.filesDir, "ultimo-error.txt")

    fun anotar(contexto: Context, texto: String) {
        runCatching {
            val archivo = archivo(contexto)
            val hora = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            val nuevas = archivo.readLines().takeLast(MAXIMO_LINEAS - 1) + "$hora  $texto"
            archivo.writeText(nuevas.joinToString("\n"))
        }
    }

    fun leer(contexto: Context): String = runCatching {
        archivo(contexto).readText()
    }.getOrDefault("")

    fun anotarFalla(contexto: Context, error: Throwable) {
        runCatching {
            val detalle = buildString {
                appendLine("=== ${SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(Date())} ===")
                appendLine(error.toString())
                appendLine(error.stackTraceToString())
            }
            archivoDeError(contexto).writeText(detalle.take(20000))
            anotar(contexto, "FALLA: ${error.javaClass.simpleName}: ${error.message}")
        }
    }
}
