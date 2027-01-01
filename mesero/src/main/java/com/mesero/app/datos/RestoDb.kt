package com.mesero.app.datos

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Base de datos del restaurante (SQLite, sin dependencias extra).
 *
 * Todo vive en el teléfono: la app funciona sin internet y sin cuentas.
 */
class RestoDb(contexto: Context) :
    SQLiteOpenHelper(contexto.applicationContext, NOMBRE, null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE platos (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                nombre TEXT NOT NULL,
                nombre_buscable TEXT NOT NULL,
                precio_centavos INTEGER NOT NULL,
                categoria TEXT,
                foto TEXT,
                orden INTEGER NOT NULL DEFAULT 0,
                activo INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_platos_buscable ON platos(nombre_buscable)")

        db.execSQL(
            """
            CREATE TABLE complementos (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                nombre TEXT NOT NULL,
                precio_centavos INTEGER NOT NULL,
                orden INTEGER NOT NULL DEFAULT 0,
                activo INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE mesas (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                numero INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE pedidos (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                mesa_id INTEGER NOT NULL,
                mesa_numero INTEGER NOT NULL,
                abierto_ms INTEGER NOT NULL,
                cerrado_ms INTEGER,
                pago TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_pedidos_mesa ON pedidos(mesa_id)")
        db.execSQL("CREATE INDEX idx_pedidos_cierre ON pedidos(cerrado_ms)")

        db.execSQL(
            """
            CREATE TABLE pedido_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                pedido_id INTEGER NOT NULL,
                plato_id INTEGER NOT NULL,
                nombre TEXT NOT NULL,
                precio_centavos INTEGER NOT NULL,
                cantidad INTEGER NOT NULL,
                complementos_texto TEXT,
                complementos_centavos INTEGER NOT NULL DEFAULT 0,
                nota TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_items_pedido ON pedido_items(pedido_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, anterior: Int, nueva: Int) {
        // Primera versión: no hay migraciones todavía.
    }

    companion object {
        private const val NOMBRE = "mesero.db"
        private const val VERSION = 1
        const val MESAS_POR_DEFECTO = 12

        /** "Café con leche" y "cafe con leche" tienen que encontrarse igual. */
        fun buscable(texto: String): String {
            val sinAcentos = Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
            return sinAcentos.lowercase(Locale.ROOT).trim()
        }

        /** Desde las 00:00 de hoy, hora del teléfono. */
        fun inicioDelDia(ahoraMs: Long = System.currentTimeMillis()): Long {
            val calendario = Calendar.getInstance(TimeZone.getDefault())
            calendario.timeInMillis = ahoraMs
            calendario.set(Calendar.HOUR_OF_DAY, 0)
            calendario.set(Calendar.MINUTE, 0)
            calendario.set(Calendar.SECOND, 0)
            calendario.set(Calendar.MILLISECOND, 0)
            return calendario.timeInMillis
        }
    }
}

/** Acceso a los datos. Las consultas se llaman desde IO (ver Repositorio). */
class DaoResto(private val db: SQLiteDatabase) {

    // ------------------------------------------------------------------ platos

    fun platos(): List<Plato> {
        val lista = mutableListOf<Plato>()
        db.rawQuery(
            "SELECT * FROM platos WHERE activo = 1 ORDER BY orden ASC, nombre COLLATE NOCASE ASC",
            null
        ).use { c ->
            while (c.moveToNext()) lista += leerPlato(c)
        }
        return lista
    }

    fun plato(id: Long): Plato? =
        db.rawQuery("SELECT * FROM platos WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToNext()) leerPlato(c) else null
        }

    fun existePlato(buscable: String, exceptoId: Long): Boolean =
        db.rawQuery(
            "SELECT 1 FROM platos WHERE nombre_buscable = ? AND id <> ? LIMIT 1",
            arrayOf(buscable, exceptoId.toString())
        ).use { c -> c.moveToFirst() }

    fun insertarPlato(p: Plato): Long {
        val siguiente = db.rawQuery("SELECT IFNULL(MAX(orden), 0) + 1 FROM platos", null).use { c ->
            if (c.moveToNext()) c.getInt(0) else 1
        }
        val valores = ContentValues().apply {
            put("nombre", p.nombre.trim())
            put("nombre_buscable", RestoDb.buscable(p.nombre))
            put("precio_centavos", p.precioCentavos)
            put("categoria", p.categoria)
            put("foto", p.foto)
            put("orden", siguiente)
            put("activo", 1)
        }
        return db.insert("platos", null, valores)
    }

    fun actualizarPlato(p: Plato) {
        val valores = ContentValues().apply {
            put("nombre", p.nombre.trim())
            put("nombre_buscable", RestoDb.buscable(p.nombre))
            put("precio_centavos", p.precioCentavos)
            put("categoria", p.categoria)
            put("foto", p.foto)
        }
        db.update("platos", valores, "id = ?", arrayOf(p.id.toString()))
    }

    fun borrarPlato(id: Long) {
        db.delete("platos", "id = ?", arrayOf(id.toString()))
    }

    fun categorias(): List<String> {
        val lista = mutableListOf<String>()
        db.rawQuery(
            "SELECT DISTINCT categoria FROM platos " +
                "WHERE activo = 1 AND categoria IS NOT NULL AND TRIM(categoria) <> '' " +
                "ORDER BY categoria COLLATE NOCASE ASC",
            null
        ).use { c ->
            while (c.moveToNext()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { lista += it }
        }
        return lista
    }

    fun ordenarPlatosComo(ids: List<Long>) {
        db.beginTransaction()
        try {
            ids.forEachIndexed { indice, id ->
                val valores = ContentValues().apply { put("orden", indice + 1) }
                db.update("platos", valores, "id = ?", arrayOf(id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ------------------------------------------------------------ complementos

    fun complementos(): List<Complemento> {
        val lista = mutableListOf<Complemento>()
        db.rawQuery(
            "SELECT * FROM complementos WHERE activo = 1 ORDER BY orden ASC, nombre COLLATE NOCASE ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                lista += Complemento(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    nombre = c.getString(c.getColumnIndexOrThrow("nombre")),
                    precioCentavos = c.getLong(c.getColumnIndexOrThrow("precio_centavos")),
                    orden = c.getInt(c.getColumnIndexOrThrow("orden")),
                    activo = c.getInt(c.getColumnIndexOrThrow("activo")) != 0
                )
            }
        }
        return lista
    }

    fun insertarComplemento(nombre: String, precioCentavos: Long): Long {
        val siguiente = db.rawQuery("SELECT IFNULL(MAX(orden), 0) + 1 FROM complementos", null).use { c ->
            if (c.moveToNext()) c.getInt(0) else 1
        }
        val valores = ContentValues().apply {
            put("nombre", nombre.trim())
            put("precio_centavos", precioCentavos)
            put("orden", siguiente)
            put("activo", 1)
        }
        return db.insert("complementos", null, valores)
    }

    fun actualizarComplemento(id: Long, nombre: String, precioCentavos: Long) {
        val valores = ContentValues().apply {
            put("nombre", nombre.trim())
            put("precio_centavos", precioCentavos)
        }
        db.update("complementos", valores, "id = ?", arrayOf(id.toString()))
    }

    fun borrarComplemento(id: Long) {
        db.delete("complementos", "id = ?", arrayOf(id.toString()))
    }

    // ------------------------------------------------------------------- mesas

    fun cantidadMesas(): Int =
        db.rawQuery("SELECT COUNT(*) FROM mesas", null).use { c ->
            if (c.moveToNext()) c.getInt(0) else 0
        }

    /** Crea las mesas que falten hasta llegar a [cantidad]. */
    fun asegurarMesas(cantidad: Int) {
        val actuales = cantidadMesas()
        if (actuales >= cantidad) return
        db.beginTransaction()
        try {
            for (numero in actuales + 1..cantidad) {
                val valores = ContentValues().apply { put("numero", numero) }
                db.insert("mesas", null, valores)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun agregarMesa(): Int {
        val ultima = db.rawQuery("SELECT IFNULL(MAX(numero), 0) FROM mesas", null).use { c ->
            if (c.moveToNext()) c.getInt(0) else 0
        }
        val numero = ultima + 1
        val valores = ContentValues().apply { put("numero", numero) }
        db.insert("mesas", null, valores)
        return numero
    }

    /** Quita la última mesa, sólo si está libre. */
    fun quitarMesa(): Boolean {
        val ultima = db.rawQuery("SELECT id, numero FROM mesas ORDER BY numero DESC LIMIT 1", null).use { c ->
            if (c.moveToNext()) c.getLong(0) to c.getInt(1) else null
        } ?: return false
        if (pedidoAbierto(ultima.first) != null) return false
        db.delete("mesas", "id = ?", arrayOf(ultima.first.toString()))
        return true
    }

    fun mesas(): List<Mesa> {
        val lista = mutableListOf<Mesa>()
        db.rawQuery("SELECT id, numero FROM mesas ORDER BY numero ASC", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val numero = c.getInt(1)
                val pedido = pedidoAbierto(id)
                lista += Mesa(
                    id = id,
                    numero = numero,
                    ocupada = pedido != null,
                    abiertaMs = pedido?.abiertoMs,
                    totalCentavos = pedido?.totalCentavos ?: 0,
                    articulos = pedido?.unidades ?: 0
                )
            }
        }
        return lista
    }

    // ----------------------------------------------------------------- pedidos

    /** El pedido que está abierto en la mesa, si hay. */
    fun pedidoAbierto(mesaId: Long): Pedido? {
        val cabecera = db.rawQuery(
            "SELECT * FROM pedidos WHERE mesa_id = ? AND cerrado_ms IS NULL ORDER BY id DESC LIMIT 1",
            arrayOf(mesaId.toString())
        ).use { c -> if (c.moveToNext()) leerPedido(c) else null } ?: return null
        return cabecera.copy(lineas = lineasDe(cabecera.id))
    }

    /** Abre el pedido de la mesa (o devuelve el que ya estaba abierto). */
    fun abrirPedido(mesaId: Long, mesaNumero: Int, ahora: Long): Long {
        pedidoAbierto(mesaId)?.let { return it.id }
        val valores = ContentValues().apply {
            put("mesa_id", mesaId)
            put("mesa_numero", mesaNumero)
            put("abierto_ms", ahora)
        }
        return db.insert("pedidos", null, valores)
    }

    fun linea(id: Long): LineaPedido? =
        db.rawQuery("SELECT * FROM pedido_items WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToNext()) leerLinea(c) else null
        }

    fun lineasDe(pedidoId: Long): List<LineaPedido> {
        val lista = mutableListOf<LineaPedido>()
        db.rawQuery(
            "SELECT * FROM pedido_items WHERE pedido_id = ? ORDER BY id ASC",
            arrayOf(pedidoId.toString())
        ).use { c ->
            while (c.moveToNext()) lista += leerLinea(c)
        }
        return lista
    }

    fun agregarLinea(
        pedidoId: Long,
        plato: Plato,
        cantidad: Int,
        complementos: List<ComplementoElegido>,
        nota: String?
    ): Long {
        val textoExtras = complementos.joinToString(", ") { "${it.nombre} (+${Dinero.formatear(it.precioCentavos)})" }
            .takeIf { it.isNotBlank() }
        val valores = ContentValues().apply {
            put("pedido_id", pedidoId)
            put("plato_id", plato.id)
            put("nombre", plato.nombre)
            put("precio_centavos", plato.precioCentavos)
            put("cantidad", cantidad.coerceAtLeast(1))
            put("complementos_texto", textoExtras)
            put("complementos_centavos", complementos.sumOf { it.precioCentavos })
            put("nota", nota?.trim()?.takeIf { it.isNotBlank() })
        }
        return db.insert("pedido_items", null, valores)
    }

    fun cambiarCantidad(lineaId: Long, delta: Int) {
        val actual = linea(lineaId) ?: return
        val nueva = actual.cantidad + delta
        if (nueva <= 0) {
            db.delete("pedido_items", "id = ?", arrayOf(lineaId.toString()))
        } else {
            val valores = ContentValues().apply { put("cantidad", nueva) }
            db.update("pedido_items", valores, "id = ?", arrayOf(lineaId.toString()))
        }
    }

    fun borrarLinea(lineaId: Long) {
        db.delete("pedido_items", "id = ?", arrayOf(lineaId.toString()))
    }

    /** Cobra la mesa: cierra el pedido y lo deja en la caja con su forma de pago. */
    fun cerrarPedido(pedidoId: Long, pago: FormaPago, ahora: Long) {
        val valores = ContentValues().apply {
            put("cerrado_ms", ahora)
            put("pago", pago.name)
        }
        db.update("pedidos", valores, "id = ?", arrayOf(pedidoId.toString()))
    }

    /** Pedidos ya cobrados entre dos fechas (para la caja). */
    fun pedidosCerradosEntre(desdeMs: Long, hastaMs: Long): List<Pedido> {
        val lista = mutableListOf<Pedido>()
        db.rawQuery(
            "SELECT * FROM pedidos WHERE cerrado_ms IS NOT NULL AND cerrado_ms >= ? AND cerrado_ms < ? " +
                "ORDER BY cerrado_ms DESC",
            arrayOf(desdeMs.toString(), hastaMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val pedido = leerPedido(c)
                lista += pedido.copy(lineas = lineasDe(pedido.id))
            }
        }
        return lista
    }

    fun pedido(id: Long): Pedido? =
        db.rawQuery("SELECT * FROM pedidos WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToNext()) leerPedido(c).let { it.copy(lineas = lineasDe(it.id)) } else null
        }

    fun resumenEntre(desdeMs: Long, hastaMs: Long): ResumenDia {
        var total = 0L
        var efectivo = 0L
        var transferencia = 0L
        var tarjeta = 0L
        var mesas = 0
        db.rawQuery(
            """
            SELECT COUNT(*) AS n,
                   IFNULL(SUM((SELECT IFNULL(SUM(i.precio_centavos + i.complementos_centavos) * i.cantidad)
                               FROM pedido_items i WHERE i.pedido_id = p.id)), 0) AS total,
                   IFNULL(SUM(CASE WHEN p.pago = 'EFECTIVO' THEN
                        (SELECT IFNULL(SUM(i.precio_centavos + i.complementos_centavos) * i.cantidad)
                         FROM pedido_items i WHERE i.pedido_id = p.id) ELSE 0 END), 0) AS efectivo,
                   IFNULL(SUM(CASE WHEN p.pago = 'TRANSFERENCIA' THEN
                        (SELECT IFNULL(SUM(i.precio_centavos + i.complementos_centavos) * i.cantidad)
                         FROM pedido_items i WHERE i.pedido_id = p.id) ELSE 0 END), 0) AS transferencia,
                   IFNULL(SUM(CASE WHEN p.pago = 'TARJETA' THEN
                        (SELECT IFNULL(SUM(i.precio_centavos + i.complementos_centavos) * i.cantidad)
                         FROM pedido_items i WHERE i.pedido_id = p.id) ELSE 0 END), 0) AS tarjeta
            FROM pedidos p
            WHERE p.cerrado_ms IS NOT NULL AND p.cerrado_ms >= ? AND p.cerrado_ms < ?
            """.trimIndent(),
            arrayOf(desdeMs.toString(), hastaMs.toString())
        ).use { c ->
            if (c.moveToNext()) {
                mesas = c.getInt(0)
                total = c.getLong(1)
                efectivo = c.getLong(2)
                transferencia = c.getLong(3)
                tarjeta = c.getLong(4)
            }
        }
        var platos = 0
        db.rawQuery(
            "SELECT IFNULL(SUM(i.cantidad), 0) FROM pedido_items i " +
                "JOIN pedidos p ON p.id = i.pedido_id " +
                "WHERE p.cerrado_ms IS NOT NULL AND p.cerrado_ms >= ? AND p.cerrado_ms < ?",
            arrayOf(desdeMs.toString(), hastaMs.toString())
        ).use { c -> if (c.moveToNext()) platos = c.getInt(0) }

        return ResumenDia(
            totalCentavos = total,
            efectivoCentavos = efectivo,
            transferenciaCentavos = transferencia,
            tarjetaCentavos = tarjeta,
            mesasCerradas = mesas,
            platosVendidos = platos
        )
    }

    fun totalesPorDia(limite: Int = 14): List<DiaConTotal> {
        val lista = mutableListOf<DiaConTotal>()
        db.rawQuery(
            """
            SELECT strftime('%Y-%m-%d', p.cerrado_ms / 1000, 'unixepoch', 'localtime') AS dia,
                   IFNULL(SUM((SELECT IFNULL(SUM(i.precio_centavos + i.complementos_centavos) * i.cantidad)
                               FROM pedido_items i WHERE i.pedido_id = p.id)), 0) AS total,
                   COUNT(*) AS mesas
            FROM pedidos p
            WHERE p.cerrado_ms IS NOT NULL
            GROUP BY dia ORDER BY dia DESC LIMIT ?
            """.trimIndent(),
            arrayOf(limite.toString())
        ).use { c ->
            while (c.moveToNext()) {
                lista += DiaConTotal(
                    dia = c.getString(0) ?: "",
                    totalCentavos = c.getLong(1),
                    mesas = c.getInt(2)
                )
            }
        }
        return lista
    }

    /** Qué platos se vendieron en un rango de fechas (o en un pedido). */
    fun platosVendidosEntre(desdeMs: Long, hastaMs: Long): List<PlatoVendido> {
        val lista = mutableListOf<PlatoVendido>()
        db.rawQuery(
            """
            SELECT i.nombre, SUM(i.cantidad) AS unidades,
                   SUM((i.precio_centavos + i.complementos_centavos) * i.cantidad) AS total
            FROM pedido_items i
            JOIN pedidos p ON p.id = i.pedido_id
            WHERE p.cerrado_ms IS NOT NULL AND p.cerrado_ms >= ? AND p.cerrado_ms < ?
            GROUP BY i.nombre ORDER BY total DESC
            """.trimIndent(),
            arrayOf(desdeMs.toString(), hastaMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                lista += PlatoVendido(
                    nombre = c.getString(0) ?: "",
                    unidades = c.getInt(1),
                    totalCentavos = c.getLong(2)
                )
            }
        }
        return lista
    }

    // --------------------------------------------------------------- respaldo

    /** Todos los pedidos cerrados, sin líneas (para exportar). */
    fun todosLosPedidosCerrados(): List<Pedido> {
        val lista = mutableListOf<Pedido>()
        db.rawQuery(
            "SELECT * FROM pedidos WHERE cerrado_ms IS NOT NULL ORDER BY cerrado_ms ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val pedido = leerPedido(c)
                lista += pedido.copy(lineas = lineasDe(pedido.id))
            }
        }
        return lista
    }

    /** Inserta un plato tal cual viene de un respaldo (conserva orden). */
    fun insertarPlatoRespaldo(p: Plato): Long {
        val valores = ContentValues().apply {
            put("nombre", p.nombre.trim())
            put("nombre_buscable", RestoDb.buscable(p.nombre))
            put("precio_centavos", p.precioCentavos)
            put("categoria", p.categoria)
            put("foto", p.foto)
            put("orden", p.orden)
            put("activo", 1)
        }
        return db.insert("platos", null, valores)
    }

    fun existePedidoCerrado(cerradoMs: Long, mesaNumero: Int): Boolean =
        db.rawQuery(
            "SELECT 1 FROM pedidos WHERE cerrado_ms = ? AND mesa_numero = ? LIMIT 1",
            arrayOf(cerradoMs.toString(), mesaNumero.toString())
        ).use { c -> c.moveToFirst() }

    /** Inserta un pedido cerrado con sus líneas (para restaurar un respaldo). */
    fun insertarPedidoRespaldo(p: Pedido): Long {
        val valores = ContentValues().apply {
            put("mesa_id", p.mesaId)
            put("mesa_numero", p.mesaNumero)
            put("abierto_ms", p.abiertoMs)
            put("cerrado_ms", p.cerradoMs)
            put("pago", p.pago?.name ?: FormaPago.EFECTIVO.name)
        }
        val id = db.insert("pedidos", null, valores)
        p.lineas.forEach { linea ->
            val item = ContentValues().apply {
                put("pedido_id", id)
                put("plato_id", linea.platoId)
                put("nombre", linea.nombre)
                put("precio_centavos", linea.precioCentavos)
                put("cantidad", linea.cantidad)
                put("complementos_texto", linea.complementos.joinToString(", ") { it.nombre }.takeIf { it.isNotBlank() })
                put("complementos_centavos", linea.complementosCentavos)
                put("nota", linea.nota)
            }
            db.insert("pedido_items", null, item)
        }
        return id
    }

    // -------------------------------------------------------------- conversores

    private fun leerPlato(c: Cursor) = Plato(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        nombre = c.getString(c.getColumnIndexOrThrow("nombre")),
        precioCentavos = c.getLong(c.getColumnIndexOrThrow("precio_centavos")),
        categoria = c.getString(c.getColumnIndexOrThrow("categoria")),
        foto = c.getString(c.getColumnIndexOrThrow("foto")),
        orden = c.getInt(c.getColumnIndexOrThrow("orden")),
        activo = c.getInt(c.getColumnIndexOrThrow("activo")) != 0
    )

    private fun leerPedido(c: Cursor) = Pedido(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        mesaId = c.getLong(c.getColumnIndexOrThrow("mesa_id")),
        mesaNumero = c.getInt(c.getColumnIndexOrThrow("mesa_numero")),
        abiertoMs = c.getLong(c.getColumnIndexOrThrow("abierto_ms")),
        cerradoMs = if (c.isNull(c.getColumnIndexOrThrow("cerrado_ms"))) {
            null
        } else {
            c.getLong(c.getColumnIndexOrThrow("cerrado_ms"))
        },
        pago = c.getString(c.getColumnIndexOrThrow("pago"))?.let { FormaPago.desde(it) }
    )

    private fun leerLinea(c: Cursor): LineaPedido {
        val textoExtras = c.getString(c.getColumnIndexOrThrow("complementos_texto"))
        val totalExtras = c.getLong(c.getColumnIndexOrThrow("complementos_centavos"))
        val cantidad = c.getInt(c.getColumnIndexOrThrow("cantidad"))
        // Los complementos se guardan como texto ("Queso (+L 10.00), Tocino (+L 15.00)")
        // y el total de extras aparte; alcanza para mostrarlos y sumar bien la cuenta.
        val extras = if (textoExtras.isNullOrBlank()) {
            emptyList()
        } else {
            textoExtras.split(", ").map { parte ->
                val nombre = parte.substringBefore(" (+").trim()
                ComplementoElegido(nombre = nombre, precioCentavos = 0)
            }
        }
        return LineaPedido(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            pedidoId = c.getLong(c.getColumnIndexOrThrow("pedido_id")),
            platoId = c.getLong(c.getColumnIndexOrThrow("plato_id")),
            nombre = c.getString(c.getColumnIndexOrThrow("nombre")),
            precioCentavos = c.getLong(c.getColumnIndexOrThrow("precio_centavos")),
            cantidad = cantidad,
            complementos = extras,
            nota = c.getString(c.getColumnIndexOrThrow("nota"))
        ).let { linea ->
            // Se reconstruye el total de extras por unidad para que la cuenta cierre.
            if (totalExtras == 0L) {
                linea
            } else {
                linea.copy(
                    complementos = listOf(
                        ComplementoElegido(
                            nombre = extras.joinToString(", ") { it.nombre },
                            precioCentavos = totalExtras
                        )
                    )
                )
            }
        }
    }
}
