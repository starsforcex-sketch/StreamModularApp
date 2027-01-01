package com.mesero.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mesero.app.datos.Bitacora
import com.mesero.app.datos.Complemento
import com.mesero.app.datos.Bitacora
import com.mesero.app.datos.ComplementoElegido
import com.mesero.app.datos.DiaConTotal
import com.mesero.app.datos.Dinero
import com.mesero.app.datos.FormaPago
import com.mesero.app.datos.LineaPedido
import com.mesero.app.datos.Mesa
import com.mesero.app.datos.Pedido
import com.mesero.app.datos.Plato
import com.mesero.app.datos.PlatoVendido
import com.mesero.app.datos.Repositorio
import com.mesero.app.datos.ResumenDia
import com.mesero.app.datos.RestoDb
import kotlinx.coroutines.launch

/**
 * Todo el estado de Mesero en un solo lugar: las pantallas sólo leen de acá.
 * La mesa abierta se guarda en preferencias para no perderla si se cierra la app.
 */
class EstadoMesero(app: Application) : AndroidViewModel(app) {

    private val repositorio = Repositorio(app)
    private val preferencias = app.getSharedPreferences("mesero", Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ menú

    var platos by mutableStateOf<List<Plato>>(emptyList())
        private set
    var categorias by mutableStateOf<List<String>>(emptyList())
        private set
    var complementos by mutableStateOf<List<Complemento>>(emptyList())
        private set

    var busqueda by mutableStateOf("")
    var categoriaActiva by mutableStateOf<String?>(null)
        private set

    var cargando by mutableStateOf(true)
        private set
    var mensaje by mutableStateOf<String?>(null)

    /** Si la carga inicial falla, se muestra acá en vez de cerrar la app. */
    var falla by mutableStateOf<String?>(null)
        private set

    val platosVisibles: List<Plato>
        get() {
            val texto = RestoDb.buscable(busqueda)
            return platos.filter { plato ->
                val coincideCategoria = categoriaActiva == null || plato.categoria == categoriaActiva
                val coincideTexto = texto.isEmpty() ||
                    RestoDb.buscable(plato.nombre).contains(texto) ||
                    RestoDb.buscable(plato.categoria ?: "").contains(texto)
                coincideCategoria && coincideTexto
            }
        }

    // ----------------------------------------------------------------- mesas

    var mesas by mutableStateOf<List<Mesa>>(emptyList())
        private set

    val mesasOcupadas: Int get() = mesas.count { it.ocupada }
    val totalEnMesas: Long get() = mesas.sumOf { it.totalCentavos }

    /** La mesa que el mesero tiene abierta en este momento (null = está en la lista). */
    var mesaActual by mutableStateOf<Mesa?>(null)
        private set
    var pedidoActual by mutableStateOf<Pedido?>(null)
        private set

    // ------------------------------------------------------------------ caja

    var resumenHoy by mutableStateOf(ResumenDia())
        private set
    var pedidosHoy by mutableStateOf<List<Pedido>>(emptyList())
        private set
    var dias by mutableStateOf<List<DiaConTotal>>(emptyList())
        private set
    var platosVendidosHoy by mutableStateOf<List<PlatoVendido>>(emptyList())
        private set
    var diaAbierto by mutableStateOf<String?>(null)
        private set
    var platosDelDia by mutableStateOf<List<PlatoVendido>>(emptyList())
        private set

    init {
        viewModelScope.launch {
            val contexto = getApplication<Application>()
            try {
                Bitacora.anotar(contexto, "Cargando mesas")
                mesas = repositorio.prepararMesas()
                Bitacora.anotar(contexto, "Mesas listas: ${mesas.size}")
                refrescarCatalogo()
                Bitacora.anotar(contexto, "Menú listo: ${platos.size} platos")
                refrescarCaja()
                Bitacora.anotar(contexto, "Caja lista")
                restaurarMesaAbierta()
                cargando = false
            } catch (e: Throwable) {
                cargando = false
                falla = e.stackTraceToString()
                Bitacora.anotarFalla(contexto, e)
            }
        }
    }

    fun refrescarTodo() {
        viewModelScope.launch { refrescarCatalogo() }
        viewModelScope.launch { refrescarMesas() }
        viewModelScope.launch { refrescarCaja() }
    }

    private suspend fun refrescarCatalogo() {
        platos = repositorio.platos()
        categorias = repositorio.categorias()
        complementos = repositorio.complementos()
        cargando = false
    }

    private suspend fun refrescarMesas() {
        mesas = repositorio.mesas()
    }

    private suspend fun refrescarCaja() {
        resumenHoy = repositorio.resumenDeHoy()
        pedidosHoy = repositorio.pedidosDeHoy()
        dias = repositorio.totalesPorDia()
        platosVendidosHoy = repositorio.platosVendidosHoy()
    }

    // ----------------------------------------------------------- mesa abierta

    fun abrirMesa(mesa: Mesa) {
        viewModelScope.launch {
            val pedido = repositorio.abrirPedido(mesa)
            mesaActual = mesa
            pedidoActual = pedido
            preferencias.edit().putLong("mesa_abierta", mesa.id).apply()
        }
    }

    /** Vuelve a la lista de mesas sin cerrar nada. */
    fun salirDeMesa() {
        mesaActual = null
        pedidoActual = null
        preferencias.edit().remove("mesa_abierta").apply()
        viewModelScope.launch { refrescarMesas() }
    }

    private suspend fun restaurarMesaAbierta() {
        val id = preferencias.getLong("mesa_abierta", 0L)
        if (id == 0L) return
        val mesa = mesas.firstOrNull { it.id == id }
        if (mesa == null) {
            preferencias.edit().remove("mesa_abierta").apply()
            return
        }
        mesaActual = mesa
        pedidoActual = repositorio.pedidoAbierto(mesa.id)
    }

    fun agregarAlPedido(
        plato: Plato,
        cantidad: Int,
        extras: List<Complemento>,
        nota: String?,
        alTerminar: () -> Unit = {}
    ) {
        val pedido = pedidoActual ?: return
        viewModelScope.launch {
            repositorio.agregarLinea(
                pedidoId = pedido.id,
                plato = plato,
                cantidad = cantidad,
                complementos = extras.map {
                    ComplementoElegido(nombre = it.nombre, precioCentavos = it.precioCentavos)
                },
                nota = nota
            )
            recargarPedidoAbierto()
            alTerminar()
        }
    }

    fun cambiarCantidad(linea: LineaPedido, delta: Int) {
        viewModelScope.launch {
            repositorio.cambiarCantidad(linea.id, delta)
            recargarPedidoAbierto()
        }
    }

    fun quitarLinea(linea: LineaPedido) {
        viewModelScope.launch {
            repositorio.borrarLinea(linea.id)
            recargarPedidoAbierto()
        }
    }

    private suspend fun recargarPedidoAbierto() {
        val mesa = mesaActual ?: return
        val pedido = repositorio.pedidoAbierto(mesa.id)
        pedidoActual = pedido
        mesas = repositorio.mesas()
        mesaActual = mesas.firstOrNull { it.id == mesa.id } ?: mesa
    }

    /** Cobra la mesa abierta y vuelve a la lista. */
    fun cobrarMesa(pago: FormaPago) {
        val pedido = pedidoActual ?: return
        if (pedido.lineas.isEmpty()) {
            mensaje = "La mesa todavía no tiene platos."
            return
        }
        val total = pedido.totalCentavos
        viewModelScope.launch {
            repositorio.cerrarPedido(pedido.id, pago)
            mensaje = "Mesa ${pedido.mesaNumero} cobrada: ${Dinero.formatear(total)}"
            salirDeMesa()
            refrescarCaja()
            refrescarMesas()
        }
    }

    fun anotarPedidoVacio() {
        mensaje = "La mesa todavía no tiene platos."
    }

    // -------------------------------------------------------- administración

    fun filtrarPorCategoria(categoria: String?) {
        categoriaActiva = if (categoriaActiva == categoria) null else categoria
    }

    /** Guarda el plato; devuelve un error para mostrar en el diálogo o null si salió bien. */
    fun guardarPlato(plato: Plato, alTerminar: (String?) -> Unit) {
        viewModelScope.launch {
            if (plato.nombre.isBlank()) {
                alTerminar("Escribí el nombre del plato.")
                return@launch
            }
            if (repositorio.existePlato(plato.nombre, plato.id)) {
                alTerminar("Ya hay un plato con ese nombre.")
                return@launch
            }
            repositorio.guardarPlato(plato)
            refrescarCatalogo()
            alTerminar(null)
        }
    }

    fun borrarPlato(plato: Plato) {
        viewModelScope.launch {
            Fotos.borrar(plato.foto)
            repositorio.borrarPlato(plato.id)
            refrescarCatalogo()
            mensaje = "Se borró ${plato.nombre}."
        }
    }

    fun guardarComplemento(id: Long, nombre: String, precioCentavos: Long, alTerminar: (String?) -> Unit) {
        viewModelScope.launch {
            if (nombre.isBlank()) {
                alTerminar("Escribí el nombre del complemento.")
                return@launch
            }
            repositorio.guardarComplemento(id, nombre, precioCentavos)
            refrescarCatalogo()
            alTerminar(null)
        }
    }

    fun borrarComplemento(complemento: Complemento) {
        viewModelScope.launch {
            repositorio.borrarComplemento(complemento.id)
            refrescarCatalogo()
        }
    }

    fun agregarMesa() {
        viewModelScope.launch {
            val numero = repositorio.agregarMesa()
            refrescarMesas()
            mensaje = "Se agregó la mesa $numero."
        }
    }

    fun quitarMesa() {
        viewModelScope.launch {
            val quitada = repositorio.quitarMesa()
            refrescarMesas()
            mensaje = if (quitada) "Se quitó la última mesa." else "La última mesa está ocupada."
        }
    }

    // ------------------------------------------------------------------- caja

    fun alternarDia(dia: String) {
        if (diaAbierto == dia) {
            diaAbierto = null
            platosDelDia = emptyList()
            return
        }
        diaAbierto = dia
        viewModelScope.launch { platosDelDia = repositorio.platosVendidosDeUnDia(dia) }
    }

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

    // --------------------------------------------------------------- respaldo

    fun respaldoJson(alTerminar: (String?) -> Unit) {
        viewModelScope.launch { alTerminar(repositorio.respaldoJson()) }
    }

    fun restaurarRespaldo(texto: String) {
        viewModelScope.launch {
            val resultado = repositorio.restaurarRespaldo(texto)
            mensaje = resultado.error?.let { it } ?: buildString {
                append("Copia restaurada: ")
                append("${resultado.platos} platos, ")
                append("${resultado.complementos} complementos, ")
                append("${resultado.pedidos} mesas cobradas.")
            }
            refrescarTodo()
        }
    }
}
