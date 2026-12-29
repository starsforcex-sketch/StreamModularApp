package com.milocal.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.milocal.app.datos.DiaConTotal
import com.milocal.app.datos.Dinero
import com.milocal.app.datos.FilaStock
import com.milocal.app.datos.ItemCarrito
import com.milocal.app.datos.FormaPago
import com.milocal.app.datos.LocalDb
import com.milocal.app.datos.Movimiento
import com.milocal.app.datos.Producto
import com.milocal.app.datos.Repositorio
import com.milocal.app.datos.ResumenDia
import com.milocal.app.datos.TotalesHistoricos
import com.milocal.app.datos.VentaAgrupada
import kotlinx.coroutines.launch

/**
 * Todo el estado de la app en un solo lugar. La pantalla de inicio sólo lee de acá:
 * así el buscador responde al instante, sin consultar la base en cada tecla.
 */
class EstadoLocal(app: Application) : AndroidViewModel(app) {

    private val repositorio = Repositorio(app)
    private val preferencias = app.getSharedPreferences("milocal", Context.MODE_PRIVATE)

    /** Nombre del local: se muestra en la barra de arriba y se puede cambiar. */
    var nombreLocal by mutableStateOf(preferencias.getString("nombre_local", "Mi Local") ?: "Mi Local")
        private set

    var busqueda by mutableStateOf("")

    /** Catálogo completo, tal como está en la base. */
    var todos by mutableStateOf<List<Producto>>(emptyList())
        private set

    var ventasHoy by mutableStateOf<List<VentaAgrupada>>(emptyList())
        private set

    /** La venta que se está armando: todavía no está cobrada. */
    var carrito by mutableStateOf<List<ItemCarrito>>(emptyList())
        private set

    val unidadesCarrito: Int get() = carrito.sumOf { it.cantidad }

    val totalCarrito: Long get() = carrito.sumOf { it.totalCentavos }

    var resumenHoy by mutableStateOf(ResumenDia())
        private set

    var dias by mutableStateOf<List<DiaConTotal>>(emptyList())
        private set

    /** Números de todo el negocio: es lo que muestra la pestaña Stock. */
    var historicos by mutableStateOf(TotalesHistoricos())
        private set

    var filasStock by mutableStateOf<List<FilaStock>>(emptyList())
        private set

    /** Día que se abrió en la caja ("2026-12-29") y sus ventas. */
    var diaAbierto by mutableStateOf<String?>(null)
        private set

    var ventasDelDiaAbierto by mutableStateOf<List<VentaAgrupada>>(emptyList())
        private set

    var movimientos by mutableStateOf<List<Movimiento>>(emptyList())
        private set

    var cargando by mutableStateOf(true)
        private set

    /** Aviso efímero (snackbar): "Venta registrada", "Sin stock", etc. */
    var mensaje by mutableStateOf<String?>(null)

    /** Categorías ya cargadas (Bebidas, Limpieza…), para ofrecerlas al cargar. */
    var categorias by mutableStateOf<List<String>>(emptyList())
        private set

    /** Categoría elegida en el inicio; null = todas. */
    var categoriaActiva by mutableStateOf<String?>(null)
        private set

    /**
     * El catálogo que se ve en el inicio: primero se filtra por la categoría elegida y
     * después por lo que se escribe en el buscador.
     */
    val visibles: List<Producto>
        get() {
            val categoria = categoriaActiva
            val porCategoria = if (categoria == null) {
                todos
            } else {
                todos.filter { it.categoria?.equals(categoria, ignoreCase = true) == true }
            }
            val consulta = LocalDb.buscable(busqueda)
            if (consulta.isEmpty()) return porCategoria
            return porCategoria.filter { LocalDb.buscable(it.nombre).contains(consulta) }
        }

    init {
        refrescar()
    }

    fun refrescar() {
        viewModelScope.launch {
            todos = repositorio.productos()
            ventasHoy = repositorio.ventasDeHoy()
            resumenHoy = repositorio.resumenDeHoy()
            dias = repositorio.totalesPorDia()
            historicos = repositorio.totalesHistoricos()
            filasStock = repositorio.filasStock()
            categorias = ordenarCategorias(repositorio.categorias())
            // Si la categoría elegida se quedó sin productos, se vuelve a "Todas".
            if (categoriaActiva != null && categoriaActiva !in categorias) categoriaActiva = null
            cargando = false
        }
    }

    /**
     * Respeta el orden de categorías que eligió el usuario (se guarda en las preferencias);
     * las categorías nuevas quedan al final.
     */
    private fun ordenarCategorias(desdeBase: List<String>): List<String> {
        val guardado = preferencias.getString("categorias_orden", "")
            ?.split("|")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
        val elegidas = guardado.mapNotNull { nombre ->
            desdeBase.firstOrNull { it.equals(nombre, ignoreCase = true) }
        }
        val nuevas = desdeBase.filter { categoria ->
            elegidas.none { it.equals(categoria, ignoreCase = true) }
        }
        return elegidas + nuevas
    }

    /** Nuevo orden de las categorías en el inicio (se arrastran igual que los productos). */
    fun reordenarCategorias(nuevas: List<String>) {
        categorias = nuevas
        preferencias.edit().putString("categorias_orden", nuevas.joinToString("|")).apply()
    }

    /** Guarda el orden en que quedaron los productos después de arrastrarlos. */
    fun reordenar(idsEnOrden: List<Long>) {
        viewModelScope.launch {
            repositorio.reordenar(idsEnOrden)
            refrescar()
        }
    }

    /** Toca una categoría en el inicio (null = todas). */
    fun filtrarPorCategoria(categoria: String?) {
        categoriaActiva = categoria
    }

    fun cargarMovimientos(productoId: Long) {
        if (productoId == 0L) {
            movimientos = emptyList()
            return
        }
        viewModelScope.launch { movimientos = repositorio.movimientos(productoId) }
    }

    /**
     * Crea o actualiza un producto. El error vuelve por el callback para poder
     * mostrarlo en la misma ficha (nombre repetido, precio vacío…).
     */
    fun guardarProducto(producto: Producto, alTerminar: (String?) -> Unit) {
        viewModelScope.launch {
            val nombre = producto.nombre.trim()
            if (nombre.isEmpty()) {
                alTerminar("Escribí el nombre del producto")
                return@launch
            }
            if (producto.precioCentavos <= 0) {
                alTerminar("Escribí el precio del producto")
                return@launch
            }
            if (repositorio.existeNombre(nombre, producto.id)) {
                alTerminar("Ya tenés un producto llamado \"$nombre\"")
                return@launch
            }
            repositorio.guardarProducto(producto.copy(nombre = nombre))
            refrescar()
            alTerminar(null)
        }
    }

    fun moverStock(producto: Producto, delta: Int) {
        viewModelScope.launch {
            repositorio.moverStock(producto, delta)
            refrescar()
            cargarMovimientos(producto.id)
            mensaje = if (delta >= 0) "Stock actualizado (+$delta)" else "Stock actualizado ($delta)"
        }
    }

    fun fijarStock(producto: Producto, nuevo: Int) {
        viewModelScope.launch {
            repositorio.fijarStock(producto, nuevo)
            refrescar()
            cargarMovimientos(producto.id)
            mensaje = "Stock fijado en $nuevo"
        }
    }

    fun borrarProducto(producto: Producto) {
        viewModelScope.launch {
            repositorio.borrarProducto(producto.id)
            refrescar()
            mensaje = "\"${producto.nombre}\" se borró"
        }
    }

    // ------------------------------------------------------------- carrito

    /** Suma uno al carrito; si el producto ya estaba, sube la cantidad. */
    fun agregarAlCarrito(producto: Producto, cantidad: Int = 1) {
        val existente = carrito.firstOrNull { it.productoId == producto.id }
        carrito = if (existente == null) {
            carrito + ItemCarrito(
                productoId = producto.id,
                nombre = producto.nombre,
                precioCentavos = producto.precioCentavos,
                cantidad = cantidad,
                foto = producto.foto
            )
        } else {
            carrito.map {
                if (it.productoId == producto.id) it.copy(cantidad = it.cantidad + cantidad) else it
            }
        }
        mensaje = "${producto.nombre} agregado (${unidadesCarrito})"
    }

    fun cambiarCantidadCarrito(productoId: Long, delta: Int) {
        carrito = carrito.mapNotNull { item ->
            if (item.productoId != productoId) {
                item
            } else {
                val nueva = item.cantidad + delta
                // Si llega a cero, sale del carrito.
                if (nueva <= 0) null else item.copy(cantidad = nueva)
            }
        }
    }

    fun quitarDelCarrito(productoId: Long) {
        carrito = carrito.filterNot { it.productoId == productoId }
    }

    fun vaciarCarrito() {
        carrito = emptyList()
    }

    /** Cobra todo el carrito: varias líneas, un total, una forma de pago. */
    fun cobrar(pago: FormaPago, cambioCentavos: Long? = null) {
        val items = carrito
        if (items.isEmpty()) return
        viewModelScope.launch {
            repositorio.vender(items, pago)
            val total = items.sumOf { it.totalCentavos }
            carrito = emptyList()
            refrescar()
            mensaje = when {
                cambioCentavos == null -> "Cobrado: ${Dinero.formatear(total)} (${pago.etiqueta})"
                cambioCentavos <= 0L -> "Cobrado: ${Dinero.formatear(total)} — pago justo"
                else -> "Cobrado: ${Dinero.formatear(total)} — cambio ${Dinero.formatear(cambioCentavos)}"
            }
        }
    }

    /** Venta rápida de un solo producto, sin pasar por el carrito. */
    fun vender(producto: Producto, cantidad: Int, pago: FormaPago) {
        viewModelScope.launch {
            repositorio.vender(
                listOf(
                    ItemCarrito(
                        productoId = producto.id,
                        nombre = producto.nombre,
                        precioCentavos = producto.precioCentavos,
                        cantidad = cantidad,
                        foto = producto.foto
                    )
                ),
                pago
            )
            refrescar()
            val total = producto.precioCentavos * cantidad
            mensaje = "Venta registrada: ${Dinero.formatear(total)}"
        }
    }

    fun anularVenta(venta: VentaAgrupada) {
        viewModelScope.launch {
            repositorio.anularVenta(venta.grupo)
            refrescar()
            mensaje = "Se anuló la venta de ${venta.resumen}"
        }
    }

    // ------------------------------------------------------------- respaldo

    /** Arma la copia y se la pasa a la pantalla para que la guarde donde elija. */
    fun generarRespaldo(alListo: (String?) -> Unit) {
        viewModelScope.launch {
            val json = runCatching { repositorio.respaldoJson(nombreLocal) }.getOrNull()
            if (json == null) mensaje = "No pude armar la copia"
            alListo(json)
        }
    }

    fun restaurarRespaldo(texto: String) {
        viewModelScope.launch {
            val resultado = repositorio.restaurarRespaldo(texto)
            refrescar()
            mensaje = resultado.error ?: buildString {
                append("Copia restaurada: ")
                append("${resultado.importados} producto(s) nuevo(s)")
                if (resultado.actualizados > 0) append(", ${resultado.actualizados} actualizado(s)")
                if (resultado.ventas > 0) append(" y ${resultado.ventas} venta(s)")
            }
        }
    }

    fun notificar(texto: String) {
        mensaje = texto
    }

    // ------------------------------------------------------------- por día

    /** Abre o cierra el detalle de un día de la caja. */
    fun alternarDia(dia: String) {
        if (diaAbierto == dia) {
            diaAbierto = null
            ventasDelDiaAbierto = emptyList()
            return
        }
        diaAbierto = dia
        ventasDelDiaAbierto = emptyList()
        viewModelScope.launch { ventasDelDiaAbierto = repositorio.ventasDeUnDia(dia) }
    }

    fun cambiarNombreLocal(nombre: String) {
        val limpio = nombre.trim().ifEmpty { "Mi Local" }
        preferencias.edit().putString("nombre_local", limpio).apply()
        nombreLocal = limpio
    }

    /** Manda el cierre del día por donde el usuario elija (WhatsApp, correo, etc.). */
    fun compartirCierre() {
        viewModelScope.launch {
            val texto = repositorio.cierreDelDiaParaCompartir()
            val enviar = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, texto)
            }
            val elegir = Intent.createChooser(enviar, "Compartir el cierre")
            elegir.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            getApplication<Application>().startActivity(elegir)
        }
    }
}
