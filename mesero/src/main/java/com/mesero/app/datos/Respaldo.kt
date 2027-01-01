package com.mesero.app.datos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Copia de seguridad en un solo archivo de texto (JSON).
 * Guarda el menú, los complementos y las mesas cobradas con su detalle.
 */
object Respaldo {

    data class Resultado(
        val platos: Int = 0,
        val complementos: Int = 0,
        val pedidos: Int = 0,
        val error: String? = null
    )

    private const val VERSION = 1

    fun construir(contexto: Context, dao: DaoResto): String {
        val raiz = JSONObject()
        raiz.put("app", "mesero")
        raiz.put("version", VERSION)
        raiz.put("generado", System.currentTimeMillis())

        val platos = JSONArray()
        dao.platos().forEach { plato ->
            platos.put(
                JSONObject().apply {
                    put("nombre", plato.nombre)
                    put("precio", plato.precioCentavos)
                    put("categoria", plato.categoria ?: "")
                    put("orden", plato.orden)
                    put("foto", fotoEnBase64(plato.foto))
                }
            )
        }
        raiz.put("platos", platos)

        val complementos = JSONArray()
        dao.complementos().forEach { extra ->
            complementos.put(
                JSONObject().apply {
                    put("nombre", extra.nombre)
                    put("precio", extra.precioCentavos)
                    put("orden", extra.orden)
                }
            )
        }
        raiz.put("complementos", complementos)

        val pedidos = JSONArray()
        dao.todosLosPedidosCerrados().forEach { pedido ->
            val items = JSONArray()
            pedido.lineas.forEach { linea ->
                items.put(
                    JSONObject().apply {
                        put("nombre", linea.nombre)
                        put("precio", linea.precioCentavos)
                        put("cantidad", linea.cantidad)
                        put("extras", linea.complementos.joinToString(", ") { it.nombre })
                        put("extras_centavos", linea.complementosCentavos)
                        put("nota", linea.nota ?: "")
                    }
                )
            }
            pedidos.put(
                JSONObject().apply {
                    put("mesa", pedido.mesaNumero)
                    put("abierto", pedido.abiertoMs)
                    put("cerrado", pedido.cerradoMs ?: pedido.abiertoMs)
                    put("pago", pedido.pago?.name ?: FormaPago.EFECTIVO.name)
                    put("items", items)
                }
            )
        }
        raiz.put("pedidos", pedidos)

        return raiz.toString(2)
    }

    fun restaurar(contexto: Context, dao: DaoResto, texto: String): Resultado {
        val raiz = try {
            JSONObject(texto)
        } catch (e: Exception) {
            return Resultado(error = "El archivo no es una copia de Mesero.")
        }

        var platos = 0
        var complementos = 0
        var pedidos = 0

        try {
            val listaPlatos = raiz.optJSONArray("platos") ?: JSONArray()
            for (i in 0 until listaPlatos.length()) {
                val obj = listaPlatos.getJSONObject(i)
                val nombre = obj.optString("nombre").trim()
                if (nombre.isEmpty()) continue
                if (dao.existePlato(RestoDb.buscable(nombre), 0)) continue
                val foto = guardarFoto(contexto, obj.optString("foto"))
                dao.insertarPlatoRespaldo(
                    Plato(
                        nombre = nombre,
                        precioCentavos = obj.optLong("precio"),
                        categoria = obj.optString("categoria").trim().takeIf { it.isNotEmpty() },
                        foto = foto,
                        orden = obj.optInt("orden")
                    )
                )
                platos++
            }

            val listaExtras = raiz.optJSONArray("complementos") ?: JSONArray()
            val existentes = dao.complementos().map { RestoDb.buscable(it.nombre) }.toMutableSet()
            for (i in 0 until listaExtras.length()) {
                val obj = listaExtras.getJSONObject(i)
                val nombre = obj.optString("nombre").trim()
                if (nombre.isEmpty()) continue
                if (!existentes.add(RestoDb.buscable(nombre))) continue
                dao.insertarComplemento(nombre, obj.optLong("precio"))
                complementos++
            }

            val listaPedidos = raiz.optJSONArray("pedidos") ?: JSONArray()
            for (i in 0 until listaPedidos.length()) {
                val obj = listaPedidos.getJSONObject(i)
                val cerrado = obj.optLong("cerrado")
                val mesa = obj.optInt("mesa")
                if (cerrado <= 0 || dao.existePedidoCerrado(cerrado, mesa)) continue
                val items = obj.optJSONArray("items") ?: JSONArray()
                val lineas = mutableListOf<LineaPedido>()
                for (j in 0 until items.length()) {
                    val item = items.getJSONObject(j)
                    val extrasTexto = item.optString("extras").trim()
                    val extrasCentavos = item.optLong("extras_centavos")
                    lineas += LineaPedido(
                        platoId = 0,
                        nombre = item.optString("nombre"),
                        precioCentavos = item.optLong("precio"),
                        cantidad = item.optInt("cantidad", 1),
                        complementos = if (extrasTexto.isEmpty()) {
                            emptyList()
                        } else {
                            listOf(ComplementoElegido(extrasTexto, extrasCentavos))
                        },
                        nota = item.optString("nota").trim().takeIf { it.isNotEmpty() }
                    )
                }
                dao.insertarPedidoRespaldo(
                    Pedido(
                        mesaId = 0,
                        mesaNumero = mesa,
                        abiertoMs = obj.optLong("abierto", cerrado),
                        cerradoMs = cerrado,
                        pago = FormaPago.desde(obj.optString("pago")),
                        lineas = lineas
                    )
                )
                pedidos++
            }
        } catch (e: Exception) {
            return Resultado(platos, complementos, pedidos, e.message ?: "No se pudo leer el archivo.")
        }

        return Resultado(platos = platos, complementos = complementos, pedidos = pedidos)
    }

    private fun fotoEnBase64(ruta: String?): String {
        if (ruta.isNullOrBlank()) return ""
        val archivo = File(ruta)
        if (!archivo.exists()) return ""
        return try {
            val mapa = BitmapFactory.decodeFile(ruta, BitmapFactory.Options().apply { inSampleSize = 2 })
                ?: return ""
            val salida = ByteArrayOutputStream()
            mapa.compress(Bitmap.CompressFormat.JPEG, 80, salida)
            mapa.recycle()
            Base64.encodeToString(salida.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            ""
        }
    }

    private fun guardarFoto(contexto: Context, base64: String): String? {
        if (base64.isBlank()) return null
        return try {
            val bytes = Base64.decode(base64, Base64.NO_WRAP)
            val carpeta = File(contexto.filesDir, "fotos").apply { mkdirs() }
            val destino = File(carpeta, "plato_${System.currentTimeMillis()}_${(1000..9999).random()}.jpg")
            FileOutputStream(destino).use { it.write(bytes) }
            destino.absolutePath
        } catch (e: Exception) {
            null
        }
    }
}
