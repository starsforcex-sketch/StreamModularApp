package com.milocal.app.datos

/**
 * Un producto del local: lo que se busca, lo que se cobra y lo que queda.
 *
 * Los precios se guardan en **centavos** (números enteros) para que no se acumulen
 * errores de redondeo al sumar la caja del día.
 */
data class Producto(
    val id: Long = 0,
    val nombre: String,
    val precioCentavos: Long,
    val stock: Int = 0,
    val controlaStock: Boolean = true,
    val foto: String? = null,
    val vendidos: Int = 0,
    val minimo: Int = 0,
    /** "Bebidas", "Limpieza"… Sirve para filtrar el catálogo del inicio. */
    val categoria: String? = null,
    /** Posición elegida por el usuario dentro de su categoría (se cambia arrastrando). */
    val orden: Int = 0
) {
    val agotado: Boolean get() = controlaStock && stock <= 0

    val porAgotarse: Boolean get() = controlaStock && minimo > 0 && stock in 1..minimo

    /** Texto corto del stock para mostrar en la lista. */
    val textoStock: String
        get() = when {
            !controlaStock -> "Sin control de stock"
            stock <= 0 -> "Agotado"
            stock == 1 -> "Queda 1"
            else -> "Quedan $stock"
        }
}

/** Forma de pago de la venta: es lo que separa el cierre de caja. */
enum class FormaPago(val etiqueta: String) {
    EFECTIVO("Efectivo"),
    TRANSFERENCIA("Transferencia");

    companion object {
        fun desde(texto: String?): FormaPago =
            entries.firstOrNull { it.name == texto } ?: EFECTIVO
    }
}

/**
 * Una línea de venta (un producto dentro de una venta).
 * Todas las líneas de un mismo cobro comparten [grupo]: eso permite vender varias
 * cosas juntas con un solo total.
 */
data class Venta(
    val id: Long = 0,
    val grupo: Long = 0,
    val fechaMs: Long,
    val productoId: Long,
    val productoNombre: String,
    val precioCentavos: Long,
    val cantidad: Int,
    val totalCentavos: Long,
    val pago: FormaPago,
    val anulada: Boolean = false
)

/** Todo cambio de stock queda anotado: así se puede reconstruir qué pasó. */
enum class TipoMovimiento(val etiqueta: String) {
    VENTA("Venta"),
    CARGA("Entró mercadería"),
    RECUENTO("Recuento"),
    AJUSTE("Ajuste"),
    ANULACION("Venta anulada")
}

data class Movimiento(
    val id: Long = 0,
    val fechaMs: Long,
    val productoId: Long,
    val tipo: TipoMovimiento,
    val delta: Int,
    val quedan: Int,
    val nota: String? = null
)

/** Números del día para el cierre de caja. */
data class ResumenDia(
    val totalCentavos: Long = 0,
    val efectivoCentavos: Long = 0,
    val transferenciaCentavos: Long = 0,
    val cantidadVentas: Int = 0,
    val unidades: Int = 0
)

/** Total de un día ya cerrado, para la lista de últimos días. */
data class DiaConTotal(
    val dia: String,
    val totalCentavos: Long,
    val cantidadVentas: Int
)

/** Números de todo el negocio (no sólo de hoy): lo que suma la pestaña Stock. */
data class TotalesHistoricos(
    val dineroCentavos: Long = 0,
    val ventas: Int = 0,
    val unidadesVendidas: Int = 0,
    val unidadesEnStock: Int = 0,
    val valorInventarioCentavos: Long = 0
)

/** Una fila de la pestaña Stock: el producto con sus tres números. */
data class FilaStock(
    val producto: Producto,
    val registradas: Int,
    val vendidas: Int,
    val quedan: Int
) {
    /** 0f..1f para la barrita: qué parte de lo que entró ya salió. */
    val avance: Float
        get() = if (registradas <= 0) 0f else (vendidas.toFloat() / registradas).coerceIn(0f, 1f)
}

/**
 * Una venta completa tal como se cobró: uno o varios productos y un total.
 * Es lo que se ve en la caja del día.
 */
data class VentaAgrupada(
    val grupo: Long,
    val fechaMs: Long,
    val totalCentavos: Long,
    val pago: FormaPago,
    val lineas: List<Venta>,
    val anulada: Boolean = false
) {
    val unidades: Int get() = lineas.sumOf { it.cantidad }

    /** "Arroz 5 lb" cuando es un solo producto; "3 productos" cuando hay varios. */
    val resumen: String
        get() = if (lineas.size == 1) lineas[0].productoNombre else "${lineas.size} productos"

    val detalle: String
        get() = lineas.joinToString("\n") { "• ${it.productoNombre} x${it.cantidad} — ${Dinero.formatear(it.totalCentavos)}" }
}

/** Un producto cargado en la venta que se está armando (todavía sin cobrar). */
data class ItemCarrito(
    val productoId: Long,
    val nombre: String,
    val precioCentavos: Long,
    val cantidad: Int = 1,
    val foto: String? = null
) {
    val totalCentavos: Long get() = precioCentavos * cantidad
}
