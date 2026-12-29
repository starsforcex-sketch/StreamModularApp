package com.milocal.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Fotos de los productos.
 *
 * Se guardan dentro de la app, ya achicadas a 900 px: una foto de cámara sin tocar
 * pesa 4-5 MB y con 50 productos se llenaría el teléfono.
 */
object Fotos {

    fun archivoTemporal(contexto: Context): File {
        val carpeta = File(contexto.cacheDir, "fotos_tmp").apply { mkdirs() }
        return File(carpeta, "foto_${System.currentTimeMillis()}.jpg")
    }

    fun uriParaCamara(contexto: Context, archivo: File): Uri =
        FileProvider.getUriForFile(contexto, contexto.packageName + ".archivos", archivo)

    /** Copia la imagen elegida (cámara o galería) a la carpeta privada de la app. */
    fun guardar(contexto: Context, origen: Uri): String? {
        return try {
            val escala = calcularEscala(contexto, origen, MAXIMO_PX)
            val opciones = BitmapFactory.Options().apply { inSampleSize = escala }
            val mapa = contexto.contentResolver.openInputStream(origen)?.use { entrada ->
                BitmapFactory.decodeStream(entrada, null, opciones)
            } ?: return null
            val carpeta = File(contexto.filesDir, "fotos").apply { mkdirs() }
            val destino = File(carpeta, "producto_${System.currentTimeMillis()}.jpg")
            FileOutputStream(destino).use { salida ->
                mapa.compress(Bitmap.CompressFormat.JPEG, 85, salida)
            }
            mapa.recycle()
            destino.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun borrar(ruta: String?) {
        if (ruta.isNullOrBlank()) return
        runCatching { File(ruta).delete() }
    }

    private fun calcularEscala(contexto: Context, origen: Uri, maximo: Int): Int {
        val opciones = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            contexto.contentResolver.openInputStream(origen)?.use {
                BitmapFactory.decodeStream(it, null, opciones)
            }
        }
        if (opciones.outWidth <= 0) return 1
        var escala = 1
        while (opciones.outWidth / (escala * 2) >= maximo) escala *= 2
        return escala
    }

    private const val MAXIMO_PX = 900
}
