package com.mesero.app.datos

/** Un plato del menú. */
data class Plato(
    val id: Long = 0,
    val nombre: String,
    val precioCentavos: Long,
    val categoria: String? = null,
    val foto: String? = null,
    val orden: Int = 0,
    val activo: Boolean = true
)

/** Un extra que se le puede sumar a cualquier plato (queso, tocino, bebida…). */
data class Complemento(
    val id: Long = 0,
    val nombre: String,
    val precioCentavos: Long,
    val orden: Int = 0,
    val activo: Boolean = true
)

/** Complemento elegido para una línea del pedido. */
data class ComplementoElegido(
    val nombre: String,
    val precioCentavos: Long
) {
    val texto: String get() = "$nombre (+${Dinero.formatear(precioCentavos)})"
}

/** Una línea del pedido: el plato, cuántos, con qué extras y la nota. */
data class LineaPedido(
    val id: Long = 0,
    val pedidoId: Long = 0,
    val platoId: Long = 0,
    val nombre: String,
    val precioCentavos: Long,
    val cantidad: Int = 1,
    val complementos: List<ComplementoElegido> = emptyList(),
    val nota: String? = null
) {
    val complementosCentavos: Long get() = complementos.sumOf { it.precioCentavos }

    /** Precio del plato más todos sus complementos. */
    val precioConExtras: Long get() = precioCentavos + complementosCentavos

    val totalCentavos: Long get() = precioConExtras * cantidad

    val textoComplementos: String
        get() = complementos.joinToString(", ") { "+ ${it.nombre}" }
}

/** Forma de pago con la que se cerró la mesa. */
enum class FormaPago(val etiqueta: String) {
    EFECTIVO("Efectivo"),
    TRANSFERENCIA("Transferencia"),
    TARJETA("Tarjeta");

    companion object {
        fun desde(texto: String?): FormaPago =
            entries.firstOrNull { it.name == texto } ?: EFECTIVO
    }
}

/** Una mesa del salón. */
data class Mesa(
    val id: Long,
    val numero: Int,
    val ocupada: Boolean = false,
    val abiertaMs: Long? = null,
    val totalCentavos: Long = 0,
    val articulos: Int = 0
)

/** Un pedido: el de una mesa mientras está abierta, o uno ya cerrado y cobrado. */
data class Pedido(
    val id: Long = 0,
    val mesaId: Long,
    val mesaNumero: Int,
    val abiertoMs: Long,
    val cerradoMs: Long? = null,
    val pago: FormaPago? = null,
    val lineas: List<LineaPedido> = emptyList()
) {
    val totalCentavos: Long get() = lineas.sumOf { it.totalCentavos }

    val unidades: Int get() = lineas.sumOf { it.cantidad }

    val resumenLineas: String
        get() = lineas.joinToString("\n") { linea ->
            val extras = if (linea.complementos.isEmpty()) "" else " (${linea.textoComplementos})"
            "• ${linea.nombre} x${linea.cantidad}$extras — ${Dinero.formatear(linea.totalCentavos)}"
        }
}

/** Números del día de la caja. */
data class ResumenDia(
    val totalCentavos: Long = 0,
    val efectivoCentavos: Long = 0,
    val transferenciaCentavos: Long = 0,
    val tarjetaCentavos: Long = 0,
    val mesasCerradas: Int = 0,
    val platosVendidos: Int = 0
)

/** Total de un día ya cerrado. */
data class DiaConTotal(
    val dia: String,
    val totalCentavos: Long,
    val mesas: Int
)

/** Lo vendido por plato en un día o en un pedido. */
data class PlatoVendido(
    val nombre: String,
    val unidades: Int,
    val totalCentavos: Long
)
