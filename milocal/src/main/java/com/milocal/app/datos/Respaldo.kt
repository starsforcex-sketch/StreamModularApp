package com.milocal.app.datos

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Copia de seguridad en un archivo.
 *
 * El archivo es un JSON legible: si algún día hay que recuperar los datos, se restaura
 * desde la propia app (Productos → Stock → Copia de seguridad → Restaurar).
 * Las fotos van adentro del archivo, así la copia sirve aunque se borre la app.
 */
object Respaldo {

    private const val VERSION = 1
    private const val MAXIMO_FOTO = 400_000

    data class Resultado(
        val importados: Int = 0,
        val actualizados: Int = 0,
        val error: String? = null
    )

    /** Nombre sugerido del archivo: milocal-2026-12-29.json */
    fun nombreArchivo(): String {
        val hoy = java.time.LocalDate.now().toString()
        return "milocal-$hoy.json"
    }

    fun construir(contexto: Context, dao: DaoLocal, nombreLocal: String): String {
        val raiz = JSONObject()
        raiz.put("app", "Mi Local")
        raiz.put("version", VERSION)
        raiz.put("local", nombreLocal)
        raiz.put("fecha", System.currentTimeMillis())

        val productos = JSONArray()
        dao.productos().forEach { p ->
            val o = JSONObject()
            o.put("nombre", p.nombre)
            o.put("precio_centavos", p.precioCentavos)
            o.put("stock", p.stock)
            o.put("controla_stock", p.controlaStock)
            o.put("minimo", p.minimo)
            o.put("vendidos", p.vendidos)
            val foto = p.foto?.let { fotoABase64(it) }
            if (foto != null) o.put("foto_base64", foto)
            productos.put(o)
        }
        raiz.put("productos", productos)

        // Las ventas y los movimientos van como archivo histórico: no se re-importan
        // (volver a cargarlas duplicaría la plata), pero quedan guardadas.
        val ventas = JSONArray()
        dao.ventasEntre(0L, Long.MAX_VALUE).groupBy { it.grupo }.forEach { (grupo, lineas) ->
            val o = JSONObject()
            o.put("grupo", grupo)
            o.put("fecha", lineas.first().fechaMs)
            o.put("pago", lineas.first().pago.name)
            o.put("total_centavos", lineas.sumOf { it.totalCentavos })
            val items = JSONArray()
            lineas.forEach { linea ->
                val d = JSONObject()
                d.put("producto", linea.productoNombre)
                d.put("cantidad", linea.cantidad)
                d.put("precio_centavos", linea.precioCentavos)
                items.put(d)
            }
            o.put("items", items)
            ventas.put(o)
        }
        raiz.put("ventas", ventas)
        return raiz.toString(2)
    }

    fun restaurar(contexto: Context, dao: DaoLocal, texto: String): Resultado {
        return try {
            val raiz = JSONObject(texto)
            val productos = raiz.optJSONArray("productos")
                ?: return Resultado(error = "Ese archivo no parece una copia de Mi Local")
            val existentes = dao.productos().associateBy { LocalDb.buscable(it.nombre) }
            var importados = 0
            var actualizados = 0
            val ahora = System.currentTimeMillis()

            for (i in 0 until productos.length()) {
                val o = productos.getJSONObject(i)
                val nombre = o.optString("nombre", "").trim()
                if (nombre.isEmpty()) continue

                val fotoBase64 = o.optString("foto_base64", "")
                val foto = if (fotoBase64.isNotEmpty()) guardarFoto(contexto, fotoBase64) else null

                val precio = o.optLong("precio_centavos", 0L)
                val stock = o.optInt("stock", 0)
                val controla = o.optBoolean("controla_stock", true)
                val minimo = o.optInt("minimo", 0)
                val vendidos = o.optInt("vendidos", 0)

                val previo = existentes[LocalDb.buscable(nombre)]
                if (previo == null) {
                    val nuevo = Producto(
                        nombre = nombre,
                        precioCentavos = precio,
                        stock = stock,
                        controlaStock = controla,
                        foto = foto,
                        vendidos = vendidos,
                        minimo = minimo
                    )
                    dao.insertarProducto(nuevo, ahora)
                    importados++
                } else {
                    val actualizado = previo.copy(
                        precioCentavos = precio,
                        stock = stock,
                        controlaStock = controla,
                        minimo = minimo,
                        foto = foto ?: previo.foto
                    )
                    dao.actualizarProducto(actualizado, ahora)
                    actualizados++
                }
            }
            Resultado(importados = importados, actualizados = actualizados)
        } catch (e: Exception) {
            Resultado(error = "No pude leer la copia: ${e.message}")
        }
    }

    private fun fotoABase64(ruta: String): String? = try {
        val archivo = File(ruta)
        if (!archivo.exists() || archivo.length() > MAXIMO_FOTO) {
            null
        } else {
            Base64.encodeToString(archivo.readBytes(), Base64.NO_WRAP)
        }
    } catch (e: Exception) {
        null
    }

    private fun guardarFoto(contexto: Context, base64: String): String? = try {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        val carpeta = File(contexto.filesDir, "fotos").apply { mkdirs() }
        val sufijo = java.util.UUID.randomUUID().toString().take(8)
        val destino = File(carpeta, "producto_${System.currentTimeMillis()}_$sufijo.jpg")
        destino.writeBytes(bytes)
        destino.absolutePath
    } catch (e: Exception) {
        null
    }
}
