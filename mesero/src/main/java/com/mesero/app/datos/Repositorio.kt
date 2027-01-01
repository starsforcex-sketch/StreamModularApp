package com.mesero.app.datos

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Punto único de acceso a los datos del restaurante.
 * Todo lo que toca la base corre en IO para no trabar la pantalla.
 */
class Repositorio(private val contexto: Context) {

    private val ayudante = RestoDb(contexto.applicationContext)
    private val dao: DaoResto get() = DaoResto(ayudante.writableDatabase)

    // ------------------------------------------------------------------ platos

    suspend fun platos(): List<Plato> = enIo { dao.platos() }

    suspend fun categorias(): List<String> = enIo { dao.categorias() }

    suspend fun existePlato(nombre: String, exceptoId: Long = 0): Boolean =
        enIo { dao.existePlato(RestoDb.buscable(nombre), exceptoId) }

    suspend fun guardarPlato(plato: Plato): Long = enIo {
        if (plato.id == 0L) dao.insertarPlato(plato) else {
            dao.actualizarPlato(plato)
            plato.id
        }
    }

    suspend fun borrarPlato(id: Long) = enIo { dao.borrarPlato(id) }

    suspend fun reordenarPlatos(ids: List<Long>) = enIo { dao.ordenarPlatosComo(ids) }

    // ------------------------------------------------------------- complementos

    suspend fun complementos(): List<Complemento> = enIo { dao.complementos() }

    suspend fun guardarComplemento(id: Long, nombre: String, precioCentavos: Long) = enIo {
        if (id == 0L) {
            dao.insertarComplemento(nombre, precioCentavos)
        } else {
            dao.actualizarComplemento(id, nombre, precioCentavos)
        }
    }

    suspend fun borrarComplemento(id: Long) = enIo { dao.borrarComplemento(id) }

    // ------------------------------------------------------------------- mesas

    suspend fun prepararMesas(): List<Mesa> = enIo {
        dao.asegurarMesas(RestoDb.MESAS_POR_DEFECTO)
        dao.mesas()
    }

    suspend fun mesas(): List<Mesa> = enIo { dao.mesas() }

    suspend fun agregarMesa() = enIo { dao.agregarMesa() }

    /** Devuelve false si la última mesa está ocupada y no se puede quitar. */
    suspend fun quitarMesa(): Boolean = enIo { dao.quitarMesa() }

    // ----------------------------------------------------------------- pedidos

    suspend fun abrirPedido(mesa: Mesa): Pedido = enIo {
        val id = dao.abrirPedido(mesa.id, mesa.numero, System.currentTimeMillis())
        dao.pedido(id) ?: Pedido(id = id, mesaId = mesa.id, mesaNumero = mesa.numero, abiertoMs = System.currentTimeMillis())
    }

    suspend fun pedidoAbierto(mesaId: Long): Pedido? = enIo { dao.pedidoAbierto(mesaId) }

    suspend fun agregarLinea(
        pedidoId: Long,
        plato: Plato,
        cantidad: Int,
        complementos: List<ComplementoElegido>,
        nota: String?
    ) = enIo { dao.agregarLinea(pedidoId, plato, cantidad, complementos, nota) }

    suspend fun cambiarCantidad(lineaId: Long, delta: Int) = enIo { dao.cambiarCantidad(lineaId, delta) }

    suspend fun borrarLinea(lineaId: Long) = enIo { dao.borrarLinea(lineaId) }

    /** Cobra la mesa y la deja libre. */
    suspend fun cerrarPedido(pedidoId: Long, pago: FormaPago) =
        enIo { dao.cerrarPedido(pedidoId, pago, System.currentTimeMillis()) }

    // -------------------------------------------------------------------- caja

    suspend fun pedidosDeHoy(): List<Pedido> = enIo {
        val inicio = RestoDb.inicioDelDia()
        dao.pedidosCerradosEntre(inicio, inicio + UN_DIA_MS)
    }

    suspend fun resumenDeHoy(): ResumenDia = enIo {
        val inicio = RestoDb.inicioDelDia()
        dao.resumenEntre(inicio, inicio + UN_DIA_MS)
    }

    suspend fun totalesPorDia(): List<DiaConTotal> = enIo { dao.totalesPorDia() }

    suspend fun platosVendidosHoy(): List<PlatoVendido> = enIo {
        val inicio = RestoDb.inicioDelDia()
        dao.platosVendidosEntre(inicio, inicio + UN_DIA_MS)
    }

    suspend fun platosVendidosDeUnDia(dia: String): List<PlatoVendido> = enIo {
        val rango = rangoDelDia(dia) ?: return@enIo emptyList()
        dao.platosVendidosEntre(rango.first, rango.second)
    }

    suspend fun cierreDelDiaParaCompartir(): String = enIo {
        val inicio = RestoDb.inicioDelDia()
        val resumen = dao.resumenEntre(inicio, inicio + UN_DIA_MS)
        val pedidos = dao.pedidosCerradosEntre(inicio, inicio + UN_DIA_MS)
        val texto = StringBuilder()
        texto.appendLine("Cierre del día")
        texto.appendLine("Total: ${Dinero.formatear(resumen.totalCentavos)}")
        texto.appendLine("Efectivo: ${Dinero.formatear(resumen.efectivoCentavos)}")
        texto.appendLine("Transferencia: ${Dinero.formatear(resumen.transferenciaCentavos)}")
        if (resumen.tarjetaCentavos > 0) {
            texto.appendLine("Tarjeta: ${Dinero.formatear(resumen.tarjetaCentavos)}")
        }
        texto.appendLine("Mesas: ${resumen.mesasCerradas} (${resumen.platosVendidos} platos)")
        pedidos.forEach { pedido ->
            texto.appendLine()
            texto.appendLine("Mesa ${pedido.mesaNumero} — ${Dinero.formatear(pedido.totalCentavos)} (${pedido.pago?.etiqueta ?: ""})")
            texto.appendLine(pedido.resumenLineas)
        }
        texto.toString().trim()
    }

    // ---------------------------------------------------------------- respaldo

    suspend fun respaldoJson(): String = enIo { Respaldo.construir(contexto, dao) }

    suspend fun restaurarRespaldo(texto: String): Respaldo.Resultado =
        enIo { Respaldo.restaurar(contexto, dao, texto) }

    private fun rangoDelDia(dia: String): Pair<Long, Long>? = try {
        val fecha = java.time.LocalDate.parse(dia)
        val zona = java.time.ZoneId.systemDefault()
        val desde = fecha.atStartOfDay(zona).toInstant().toEpochMilli()
        val hasta = fecha.plusDays(1).atStartOfDay(zona).toInstant().toEpochMilli()
        desde to hasta
    } catch (e: Exception) {
        null
    }

    private suspend fun <T> enIo(bloque: () -> T): T = withContext(Dispatchers.IO) { bloque() }

    private companion object {
        const val UN_DIA_MS = 24L * 60L * 60L * 1000L
    }
}
