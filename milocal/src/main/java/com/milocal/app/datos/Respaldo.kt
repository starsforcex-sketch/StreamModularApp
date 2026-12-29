package com.milocal.app.datos

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Copia de seguridad completa en un solo archivo JSON.
 *
 * Guarda **todo**: los productos (con su foto, su categoría y su historial de stock) y
 * todas las ventas con sus líneas. Al restaurar en un teléfono nuevo la app queda igual
 * que antes: mismos precios, mismo stock, mismas ventas y mismos totales por día.
 *
 * Las ventas restauradas no vuelven a descontar stock (el stock que se restaura ya es el
 * actual) y no se duplican si la copia se restaura dos veces.
 */
object Respaldo {

    private const val VERSION = 2
    private const val MAXIMO_FOTO = 400_000

    data class Resultado(
        val importados: Int = 0,
        val actualizados: Int = 0,
        val ventas: Int = 0,
        val error: String? = null
    )

    /** Nombre sugerido del archivo: milocal-2026-12-29.json */
    fun nombreArchivo(): String {
        val hoy = java.time.LocalDate.now().toString()
        return "milocal-$hoy.json"
    }

    // ------------------------------------------------------------------ guardar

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
            p.categoria?.let { o.put("categoria", it) }
            val foto = p.foto?.let { fotoABase64(it) }
            if (foto != null) o.put("foto_base64", foto)

            val historial = JSONArray()
            dao.movimientos(p.id, limite = 500).forEach { m ->
                val d = JSONObject()
                d.put("fecha", m.fechaMs)
                d.put("tipo", m.tipo.name)
                d.put("delta", m.delta)
                d.put("quedan", m.quedan)
                m.nota?.let { d.put("nota", it) }
                historial.put(d)
            }
            if (historial.length() > 0) o.put("historial", historial)
            productos.put(o)
        }
        raiz.put("productos", productos)

        val ventas = JSONArray()
        dao.ventasEntre(0L, Long.MAX_VALUE).groupBy { it.grupo }.forEach { (grupo, lineas) ->
            val o = JSONObject()
            o.put("grupo", grupo)
            o.put("fecha", lineas.first().fechaMs)
            o.put("pago", lineas.first().pago.name)
            o.put("anulada", lineas.all { it.anulada })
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

    // ---------------------------------------------------------------- restaurar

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
                val categoria = o.optString("categoria", "").takeIf { it.isNotBlank() }

                val previo = existentes[LocalDb.buscable(nombre)]
                val idProducto: Long
                if (previo == null) {
                    val nuevo = Producto(
                        nombre = nombre,
                        precioCentavos = precio,
                        stock = stock,
                        controlaStock = controla,
                        foto = foto,
                        vendidos = vendidos,
                        minimo = minimo,
                        categoria = categoria
                    )
                    idProducto = dao.insertarProducto(nuevo, ahora)
                    importados++
                } else {
                    // Si el producto ya existe, la copia manda: se pisa con lo respaldado.
                    val actualizado = previo.copy(
                        precioCentavos = precio,
                        stock = stock,
                        controlaStock = controla,
                        minimo = minimo,
                        vendidos = vendidos,
                        categoria = categoria ?: previo.categoria,
                        foto = foto ?: previo.foto
                    )
                    dao.actualizarProducto(actualizado, ahora)
                    idProducto = previo.id
                    actualizados++
                }

                // Historial de stock del producto (no cambia el stock, es sólo el registro).
                val historial = o.optJSONArray("historial")
                if (historial != null && historial.length() > 0) {
                    dao.borrarMovimientos(idProducto)
                    for (k in 0 until historial.length()) {
                        val m = historial.getJSONObject(k)
                        val tipo = TipoMovimiento.entries
                            .firstOrNull { it.name == m.optString("tipo") } ?: TipoMovimiento.AJUSTE
                        dao.anotarMovimientoEn(
                            productoId = idProducto,
                            fechaMs = m.optLong("fecha", ahora),
                            tipo = tipo,
                            delta = m.optInt("delta", 0),
                            quedan = m.optInt("quedan", 0),
                            nota = m.optString("nota", "").takeIf { it.isNotBlank() }
                        )
                    }
                }
            }

            // ------------------------------------------------------------- ventas
            var ventasImportadas = 0
            val ventas = raiz.optJSONArray("ventas")
            if (ventas != null && ventas.length() > 0) {
                // Para no duplicar si se restaura dos veces: fecha + total de cada venta.
                val yaEstan = dao.ventasEntre(0L, Long.MAX_VALUE)
                    .groupBy { it.grupo }
                    .map { (_, lineas) -> "${lineas.first().fechaMs}|${lineas.sumOf { it.totalCentavos }}" }
                    .toMutableSet()

                for (i in 0 until ventas.length()) {
                    val o = ventas.getJSONObject(i)
                    val fecha = o.optLong("fecha", 0L)
                    val pago = FormaPago.desde(o.optString("pago", "EFECTIVO"))
                    val anulada = o.optBoolean("anulada", false)
                    val items = o.optJSONArray("items") ?: continue

                    val lineas = mutableListOf<Triple<String, Int, Long>>()
                    for (j in 0 until items.length()) {
                        val d = items.getJSONObject(j)
                        val nombreProducto = d.optString("producto", "").trim()
                        val cantidad = d.optInt("cantidad", 0)
                        val precioUnitario = d.optLong("precio_centavos", 0L)
                        if (nombreProducto.isEmpty() || cantidad <= 0) continue
                        lineas += Triple(nombreProducto, cantidad, precioUnitario)
                    }
                    if (lineas.isEmpty()) continue

                    val total = lineas.sumOf { it.second * it.third }
                    val clave = "$fecha|$total"
                    if (clave in yaEstan) continue

                    dao.insertarVentaRespaldo(fecha, pago, anulada, lineas)
                    yaEstan += clave
                    ventasImportadas++
                }
            }

            Resultado(
                importados = importados,
                actualizados = actualizados,
                ventas = ventasImportadas
            )
        } catch (e: Exception) {
            Resultado(error = "No pude leer la copia: ${e.message}")
        }
    }

    // ------------------------------------------------------------------ fotos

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
