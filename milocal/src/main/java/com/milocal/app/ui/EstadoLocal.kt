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
import com.milocal.app.datos.FormaPago
import com.milocal.app.datos.LocalDb
import com.milocal.app.datos.Movimiento
import com.milocal.app.datos.Producto
import com.milocal.app.datos.Repositorio
import com.milocal.app.datos.ResumenDia
import com.milocal.app.datos.TotalesHistoricos
import com.milocal.app.datos.Venta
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

    var ventasHoy by mutableStateOf<List<Venta>>(emptyList())
        private set

    var resumenHoy by mutableStateOf(ResumenDia())
        private set

    var dias by mutableStateOf<List<DiaConTotal>>(emptyList())
        private set

    /** Números de todo el negocio: es lo que muestra la pestaña Stock. */
    var historicos by mutableStateOf(TotalesHistoricos())
        private set

    var filasStock by mutableStateOf<List<FilaStock>>(emptyList())
        private set

    var movimientos by mutableStateOf<List<Movimiento>>(emptyList())
        private set

    var cargando by mutableStateOf(true)
        private set

    /** Aviso efímero (snackbar): "Venta registrada", "Sin stock", etc. */
    var mensaje by mutableStateOf<String?>(null)

    /** El catálogo filtrado por lo que se está escribiendo. */
    val visibles: List<Producto>
        get() {
            val consulta = LocalDb.buscable(busqueda)
            if (consulta.isEmpty()) return todos
            return todos.filter { LocalDb.buscable(it.nombre).contains(consulta) }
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
            cargando = false
        }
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

    fun vender(producto: Producto, cantidad: Int, pago: FormaPago) {
        viewModelScope.launch {
            repositorio.vender(producto, cantidad, pago)
            refrescar()
            val total = producto.precioCentavos * cantidad
            mensaje = "Venta registrada: ${Dinero.formatear(total)}"
        }
    }

    fun anularVenta(venta: Venta) {
        viewModelScope.launch {
            repositorio.anularVenta(venta.id)
            refrescar()
            mensaje = "Se anuló la venta de ${venta.productoNombre}"
        }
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
