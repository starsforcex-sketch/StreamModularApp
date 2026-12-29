package com.milocal.app.datos

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Punto único de acceso a los datos. Todo lo que toca la base corre en IO para no
 * trabar la pantalla: la app tiene que responder al instante mientras se busca.
 */
class Repositorio(private val contexto: Context) {

    private val ayudante = LocalDb(contexto.applicationContext)
    private val dao: DaoLocal get() = DaoLocal(ayudante.writableDatabase)

    suspend fun productos(): List<Producto> = enIo { dao.productos() }

    suspend fun producto(id: Long): Producto? = enIo { dao.producto(id) }

    suspend fun existeNombre(nombre: String, exceptoId: Long = 0): Boolean =
        enIo { dao.existeNombre(LocalDb.buscable(nombre), exceptoId) }

    /**
     * Crea o actualiza un producto. Si el stock cambió, deja el movimiento anotado,
     * así el historial explica el número actual.
     */
    suspend fun guardarProducto(p: Producto): Long = enIo {
        val ahora = System.currentTimeMillis()
        if (p.id == 0L) {
            val id = dao.insertarProducto(p, ahora)
            if (p.controlaStock && p.stock != 0) {
                dao.anotarMovimiento(id, TipoMovimiento.CARGA, p.stock, p.stock, "Stock inicial")
            }
            id
        } else {
            val anterior = dao.producto(p.id)
            dao.actualizarProducto(p, ahora)
            if (anterior != null && anterior.stock != p.stock && p.controlaStock) {
                dao.anotarMovimiento(
                    p.id,
                    TipoMovimiento.RECUENTO,
                    p.stock - anterior.stock,
                    p.stock,
                    "Corregido desde la ficha"
                )
            }
            p.id
        }
    }

    suspend fun borrarProducto(id: Long) = enIo { dao.borrarProducto(id) }

    /**
     * Suma o resta unidades (llegó mercadería, se rompió una, etc.).
     * Se toma el stock de la base y no el de la pantalla: si se toca "+1" dos veces
     * seguidas, el segundo toque tiene que partir del número ya actualizado.
     */
    suspend fun moverStock(p: Producto, delta: Int) = enIo {
        val actual = dao.producto(p.id) ?: return@enIo
        val nuevo = (actual.stock + delta).coerceAtLeast(0)
        val tipo = if (delta >= 0) TipoMovimiento.CARGA else TipoMovimiento.AJUSTE
        dao.fijarStock(
            actual,
            nuevo,
            tipo,
            if (delta >= 0) "Entraron $delta" else "Salieron ${-delta}"
        )
    }

    /** Fija el stock en un número exacto: es el recuento del mes. */
    suspend fun fijarStock(p: Producto, nuevo: Int) = enIo {
        dao.fijarStock(p, nuevo.coerceAtLeast(0), TipoMovimiento.RECUENTO, "Recuento")
    }

    suspend fun movimientos(productoId: Long): List<Movimiento> = enIo { dao.movimientos(productoId) }

    /** Cobra la venta completa: varias líneas con un solo total y una sola forma de pago. */
    suspend fun vender(items: List<ItemCarrito>, pago: FormaPago): Long =
        enIo { dao.vender(items, pago, System.currentTimeMillis()) }

    suspend fun anularVenta(grupo: Long) =
        enIo { dao.anularGrupo(grupo, System.currentTimeMillis()) }

    /** Ventas de hoy, ya agrupadas: cada cobro es una fila con su total. */
    suspend fun ventasDeHoy(): List<VentaAgrupada> = enIo {
        val inicio = DaoLocal.inicioDelDia()
        agrupar(dao.ventasEntre(inicio, inicio + UN_DIA_MS))
    }

    suspend fun resumenDeHoy(): ResumenDia = enIo {
        val inicio = DaoLocal.inicioDelDia()
        dao.resumenEntre(inicio, inicio + UN_DIA_MS)
    }

    suspend fun totalesPorDia(): List<DiaConTotal> = enIo { dao.totalesPorDia() }

    suspend fun totalesHistoricos(): TotalesHistoricos = enIo { dao.totalesHistoricos() }

    suspend fun filasStock(): List<FilaStock> = enIo { dao.filasStock() }

    suspend fun categorias(): List<String> = enIo { dao.categorias() }

    /** Guarda el orden nuevo de los productos de una categoría (arrastrar y soltar). */
    suspend fun reordenar(idsEnOrden: List<Long>) = enIo { dao.ordenarComo(idsEnOrden) }

    // ------------------------------------------------------------- respaldo

    suspend fun respaldoJson(nombreLocal: String): String =
        enIo { Respaldo.construir(contexto, dao, nombreLocal) }

    suspend fun restaurarRespaldo(texto: String): Respaldo.Resultado =
        enIo { Respaldo.restaurar(contexto, dao, texto) }

    // ------------------------------------------------------------- por día

    /** Todas las ventas de un día concreto ("2026-12-29"), para ver qué se vendió. */
    suspend fun ventasDeUnDia(dia: String): List<VentaAgrupada> = enIo {
        val rango = rangoDelDia(dia) ?: return@enIo emptyList()
        agrupar(dao.ventasEntre(rango.first, rango.second))
    }

    private fun rangoDelDia(dia: String): Pair<Long, Long>? {
        return try {
            val fecha = java.time.LocalDate.parse(dia)
            val zona = java.time.ZoneId.systemDefault()
            val desde = fecha.atStartOfDay(zona).toInstant().toEpochMilli()
            val hasta = fecha.plusDays(1).atStartOfDay(zona).toInstant().toEpochMilli()
            desde to hasta
        } catch (e: Exception) {
            null
        }
    }

    /** Texto listo para mandar por WhatsApp al cerrar el día. */
    suspend fun cierreDelDiaParaCompartir(): String = enIo {
        val inicio = DaoLocal.inicioDelDia()
        val resumen = dao.resumenEntre(inicio, inicio + UN_DIA_MS)
        val ventas = agrupar(dao.ventasEntre(inicio, inicio + UN_DIA_MS)).filter { !it.anulada }
        val texto = StringBuilder()
        texto.appendLine("Cierre del día")
        texto.appendLine("Total: ${Dinero.formatear(resumen.totalCentavos)}")
        texto.appendLine("Efectivo: ${Dinero.formatear(resumen.efectivoCentavos)}")
        texto.appendLine("Transferencia: ${Dinero.formatear(resumen.transferenciaCentavos)}")
        texto.appendLine("Ventas: ${resumen.cantidadVentas} (${resumen.unidades} unidades)")
        if (ventas.isNotEmpty()) {
            texto.appendLine()
            texto.appendLine("Detalle:")
            ventas.forEach { venta ->
                texto.appendLine("• ${venta.resumen} — ${Dinero.formatear(venta.totalCentavos)} (${venta.pago.etiqueta})")
                if (venta.lineas.size > 1) {
                    venta.lineas.forEach { linea ->
                        texto.appendLine("    ${linea.productoNombre} x${linea.cantidad}")
                    }
                }
            }
        }
        texto.toString().trim()
    }

    /** Junta las líneas por grupo: un cobro = una venta, aunque tenga varios productos. */
    private fun agrupar(lineas: List<Venta>): List<VentaAgrupada> =
        lineas.groupBy { it.grupo }
            .map { (grupo, propias) ->
                VentaAgrupada(
                    grupo = grupo,
                    fechaMs = propias.minOf { it.fechaMs },
                    totalCentavos = propias.sumOf { it.totalCentavos },
                    pago = propias.first().pago,
                    lineas = propias.sortedBy { it.id },
                    anulada = propias.all { it.anulada }
                )
            }
            .sortedByDescending { it.fechaMs }

    private suspend fun <T> enIo(bloque: () -> T): T = withContext(Dispatchers.IO) { bloque() }

    private companion object {
        const val UN_DIA_MS = 24L * 60L * 60L * 1000L
    }
}
