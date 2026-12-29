package com.milocal.app.datos

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.Normalizer
import java.util.Locale
import java.util.TimeZone

/**
 * Base de datos local (SQLite, sin dependencias extra).
 *
 * Todo vive en el teléfono: la app funciona sin internet y sin cuentas.
 */
class LocalDb(contexto: Context) :
    SQLiteOpenHelper(contexto.applicationContext, NOMBRE, null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE productos (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                nombre TEXT NOT NULL,
                nombre_buscable TEXT NOT NULL,
                precio_centavos INTEGER NOT NULL,
                stock INTEGER NOT NULL DEFAULT 0,
                controla_stock INTEGER NOT NULL DEFAULT 1,
                minimo INTEGER NOT NULL DEFAULT 0,
                foto TEXT,
                categoria TEXT,
                orden INTEGER NOT NULL DEFAULT 0,
                vendidos INTEGER NOT NULL DEFAULT 0,
                creado_ms INTEGER NOT NULL,
                actualizado_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_productos_buscable ON productos(nombre_buscable)")
        db.execSQL(
            """
            CREATE TABLE ventas (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                grupo INTEGER NOT NULL DEFAULT 0,
                fecha_ms INTEGER NOT NULL,
                producto_id INTEGER NOT NULL,
                producto_nombre TEXT NOT NULL,
                precio_centavos INTEGER NOT NULL,
                cantidad INTEGER NOT NULL,
                total_centavos INTEGER NOT NULL,
                pago TEXT NOT NULL,
                anulada INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_ventas_fecha ON ventas(fecha_ms)")
        db.execSQL(
            """
            CREATE TABLE movimientos (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                fecha_ms INTEGER NOT NULL,
                producto_id INTEGER NOT NULL,
                tipo TEXT NOT NULL,
                delta INTEGER NOT NULL,
                quedan INTEGER NOT NULL,
                nota TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_mov_producto ON movimientos(producto_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, anterior: Int, nueva: Int) {
        if (anterior < 4) {
            // Orden manual dentro de la categoría: se puede cambiar manteniendo apretado
            // un producto y arrastrándolo. Arranca con el orden en que se cargaron.
            db.execSQL("ALTER TABLE productos ADD COLUMN orden INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE productos SET orden = id")
        }
        if (anterior < 3) {
            // Cada producto puede tener una categoría (opcional): "Bebidas", "Limpieza"…
            db.execSQL("ALTER TABLE productos ADD COLUMN categoria TEXT")
        }
        if (anterior < 2) {
            // Las ventas pasan a agruparse: cada venta vieja queda como su propio grupo.
            db.execSQL("ALTER TABLE ventas ADD COLUMN grupo INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE ventas SET grupo = id")
        }
    }

    companion object {
        private const val NOMBRE = "milocal.db"
        private const val VERSION = 4

        /** "Café con leche" y "cafe con leche" tienen que encontrarse igual. */
        fun buscable(texto: String): String {
            val sinAcentos = Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
            return sinAcentos.lowercase(Locale.ROOT).trim()
        }
    }
}

/** Acceso a los datos. Las consultas pesadas se llaman desde IO (ver Repositorio). */
class DaoLocal(private val db: SQLiteDatabase) {

    // ---------------------------------------------------------------- productos

    fun productos(): List<Producto> {
        val lista = mutableListOf<Producto>()
        db.rawQuery(
            "SELECT * FROM productos ORDER BY orden ASC, nombre COLLATE NOCASE ASC",
            null
        ).use { c ->
            while (c.moveToNext()) lista += leerProducto(c)
        }
        return lista
    }

    fun producto(id: Long): Producto? =
        db.rawQuery("SELECT * FROM productos WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToNext()) leerProducto(c) else null
        }

    fun existeNombre(buscable: String, exceptoId: Long): Boolean =
        db.rawQuery(
            "SELECT 1 FROM productos WHERE nombre_buscable = ? AND id <> ? LIMIT 1",
            arrayOf(buscable, exceptoId.toString())
        ).use { c -> c.moveToFirst() }

    fun insertarProducto(p: Producto, ahora: Long): Long {
        val siguiente = db.rawQuery("SELECT IFNULL(MAX(orden), 0) + 1 FROM productos", null).use { c ->
            if (c.moveToNext()) c.getInt(0) else 1
        }
        val valores = ContentValues().apply {
            put("orden", siguiente)
            put("nombre", p.nombre.trim())
            put("nombre_buscable", LocalDb.buscable(p.nombre))
            put("precio_centavos", p.precioCentavos)
            put("stock", p.stock)
            put("controla_stock", if (p.controlaStock) 1 else 0)
            put("minimo", p.minimo)
            put("foto", p.foto)
            put("categoria", p.categoria)
            put("vendidos", p.vendidos)
            put("creado_ms", ahora)
            put("actualizado_ms", ahora)
        }
        return db.insert("productos", null, valores)
    }

    fun actualizarProducto(p: Producto, ahora: Long) {
        val valores = ContentValues().apply {
            put("nombre", p.nombre.trim())
            put("nombre_buscable", LocalDb.buscable(p.nombre))
            put("precio_centavos", p.precioCentavos)
            // El stock también se puede corregir desde la ficha (recuento del mes).
            put("stock", p.stock)
            put("controla_stock", if (p.controlaStock) 1 else 0)
            put("minimo", p.minimo)
            put("foto", p.foto)
            put("categoria", p.categoria)
            put("actualizado_ms", ahora)
        }
        db.update("productos", valores, "id = ?", arrayOf(p.id.toString()))
    }

    /** Deja los productos en el orden recibido (1, 2, 3…) y lo guarda. */
    fun ordenarComo(ids: List<Long>) {
        db.beginTransaction()
        try {
            ids.forEachIndexed { indice, id ->
                val valores = ContentValues().apply { put("orden", indice + 1) }
                db.update("productos", valores, "id = ?", arrayOf(id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun borrarProducto(id: Long) {
        db.delete("productos", "id = ?", arrayOf(id.toString()))
        db.delete("movimientos", "producto_id = ?", arrayOf(id.toString()))
    }

    /** Deja el stock en un número exacto y lo anota en el historial. */
    fun fijarStock(producto: Producto, nuevo: Int, tipo: TipoMovimiento, nota: String?) {
        val delta = nuevo - producto.stock
        val valores = ContentValues().apply {
            put("stock", nuevo)
            put("actualizado_ms", System.currentTimeMillis())
        }
        db.update("productos", valores, "id = ?", arrayOf(producto.id.toString()))
        anotarMovimiento(producto.id, tipo, delta, nuevo, nota)
    }

    fun anotarMovimiento(productoId: Long, tipo: TipoMovimiento, delta: Int, quedan: Int, nota: String?) {
        val valores = ContentValues().apply {
            put("fecha_ms", System.currentTimeMillis())
            put("producto_id", productoId)
            put("tipo", tipo.name)
            put("delta", delta)
            put("quedan", quedan)
            put("nota", nota)
        }
        db.insert("movimientos", null, valores)
    }

    /** Igual que anotarMovimiento pero con la fecha del respaldo (para restaurar). */
    fun anotarMovimientoEn(
        productoId: Long,
        fechaMs: Long,
        tipo: TipoMovimiento,
        delta: Int,
        quedan: Int,
        nota: String?
    ) {
        val valores = ContentValues().apply {
            put("fecha_ms", fechaMs)
            put("producto_id", productoId)
            put("tipo", tipo.name)
            put("delta", delta)
            put("quedan", quedan)
            put("nota", nota)
        }
        db.insert("movimientos", null, valores)
    }

    fun borrarMovimientos(productoId: Long) {
        db.delete("movimientos", "producto_id = ?", arrayOf(productoId.toString()))
    }

    fun movimientos(productoId: Long, limite: Int = 40): List<Movimiento> {
        val lista = mutableListOf<Movimiento>()
        db.rawQuery(
            "SELECT * FROM movimientos WHERE producto_id = ? ORDER BY fecha_ms DESC, id DESC LIMIT ?",
            arrayOf(productoId.toString(), limite.toString())
        ).use { c ->
            while (c.moveToNext()) lista += leerMovimiento(c)
        }
        return lista
    }

    // ------------------------------------------------------------------ ventas

    /**
     * Cobra la venta completa (uno o varios productos) y mueve el stock de todos en una
     * sola transacción: o queda todo, o no queda nada. Una venta cobrada sin descontar
     * stock sería un descuadre invisible.
     *
     * Devuelve el número de grupo con el que quedaron unidas las líneas.
     */
    fun vender(items: List<ItemCarrito>, pago: FormaPago, ahora: Long): Long {
        var grupo = -1L
        db.beginTransaction()
        try {
            grupo = db.rawQuery("SELECT IFNULL(MAX(grupo), 0) + 1 FROM ventas", null).use { c ->
                if (c.moveToNext()) c.getLong(0) else 1L
            }
            for (item in items) {
                val producto = producto(item.productoId) ?: continue
                val total = item.precioCentavos * item.cantidad
                val valores = ContentValues().apply {
                    put("grupo", grupo)
                    put("fecha_ms", ahora)
                    put("producto_id", producto.id)
                    put("producto_nombre", producto.nombre)
                    put("precio_centavos", item.precioCentavos)
                    put("cantidad", item.cantidad)
                    put("total_centavos", total)
                    put("pago", pago.name)
                    put("anulada", 0)
                }
                db.insert("ventas", null, valores)

                val nuevoStock = if (producto.controlaStock) {
                    (producto.stock - item.cantidad).coerceAtLeast(0)
                } else {
                    producto.stock
                }
                db.execSQL(
                    "UPDATE productos SET vendidos = vendidos + ?, stock = ?, actualizado_ms = ? WHERE id = ?",
                    arrayOf(item.cantidad, nuevoStock, ahora, producto.id)
                )
                if (producto.controlaStock) {
                    anotarMovimiento(producto.id, TipoMovimiento.VENTA, -item.cantidad, nuevoStock, pago.etiqueta)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return grupo
    }

    /** Anula una venta: devuelve el stock y deja el rastro en el historial. */
    fun anularVenta(ventaId: Long, ahora: Long) {
        db.beginTransaction()
        try {
            val venta = db.rawQuery("SELECT * FROM ventas WHERE id = ?", arrayOf(ventaId.toString())).use { c ->
                if (c.moveToNext()) leerVenta(c) else null
            }
            if (venta != null && !venta.anulada) {
                db.execSQL("UPDATE ventas SET anulada = 1 WHERE id = ?", arrayOf(ventaId))
                val producto = producto(venta.productoId)
                if (producto != null) {
                    val nuevoStock = if (producto.controlaStock) {
                        producto.stock + venta.cantidad
                    } else {
                        producto.stock
                    }
                    db.execSQL(
                        "UPDATE productos SET vendidos = MAX(vendidos - ?, 0), stock = ?, actualizado_ms = ? WHERE id = ?",
                        arrayOf(venta.cantidad, nuevoStock, ahora, producto.id)
                    )
                    anotarMovimiento(
                        producto.id,
                        TipoMovimiento.ANULACION,
                        venta.cantidad,
                        nuevoStock,
                        "Se anuló una venta"
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Anula una venta completa: devuelve el stock de todas sus líneas. */
    fun anularGrupo(grupo: Long, ahora: Long) {
        db.beginTransaction()
        try {
            val lineas = db.rawQuery(
                "SELECT * FROM ventas WHERE grupo = ?",
                arrayOf(grupo.toString())
            ).use { c ->
                val lista = mutableListOf<Venta>()
                while (c.moveToNext()) lista += leerVenta(c)
                lista
            }
            if (lineas.any { !it.anulada }) {
                // Se borra la venta: no tiene que quedar listada. El rastro del stock
                // queda en el historial del producto (movimiento de anulación).
                db.delete("ventas", "grupo = ?", arrayOf(grupo.toString()))
                lineas.forEach { venta ->
                    val producto = producto(venta.productoId)
                    if (producto != null) {
                        val nuevoStock = if (producto.controlaStock) {
                            producto.stock + venta.cantidad
                        } else {
                            producto.stock
                        }
                        db.execSQL(
                            "UPDATE productos SET vendidos = MAX(vendidos - ?, 0), stock = ?, actualizado_ms = ? WHERE id = ?",
                            arrayOf(venta.cantidad, nuevoStock, ahora, producto.id)
                        )
                        anotarMovimiento(
                            producto.id,
                            TipoMovimiento.ANULACION,
                            venta.cantidad,
                            nuevoStock,
                            "Se anuló una venta"
                        )
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Inserta una venta que viene de una copia de seguridad.
     * No toca el stock: el stock restaurado ya es el actual (la venta ya estaba hecha).
     */
    fun insertarVentaRespaldo(
        fechaMs: Long,
        pago: FormaPago,
        anulada: Boolean,
        lineas: List<Triple<String, Int, Long>>
    ): Long {
        var grupo = -1L
        db.beginTransaction()
        try {
            grupo = db.rawQuery("SELECT IFNULL(MAX(grupo), 0) + 1 FROM ventas", null).use { c ->
                if (c.moveToNext()) c.getLong(0) else 1L
            }
            lineas.forEach { linea ->
                val nombre = linea.first
                val cantidad = linea.second
                val precioUnitario = linea.third
                val valores = ContentValues().apply {
                    put("grupo", grupo)
                    put("fecha_ms", fechaMs)
                    put("producto_id", 0L)
                    put("producto_nombre", nombre)
                    put("precio_centavos", precioUnitario)
                    put("cantidad", cantidad)
                    put("total_centavos", precioUnitario * cantidad)
                    put("pago", pago.name)
                    put("anulada", if (anulada) 1 else 0)
                }
                db.insert("ventas", null, valores)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return grupo
    }

    fun ventasEntre(desdeMs: Long, hastaMs: Long): List<Venta> {
        val lista = mutableListOf<Venta>()
        db.rawQuery(
            "SELECT * FROM ventas WHERE fecha_ms >= ? AND fecha_ms < ? AND anulada = 0 ORDER BY fecha_ms DESC",
            arrayOf(desdeMs.toString(), hastaMs.toString())
        ).use { c ->
            while (c.moveToNext()) lista += leerVenta(c)
        }
        return lista
    }

    fun resumenEntre(desdeMs: Long, hastaMs: Long): ResumenDia {
        var total = 0L
        var efectivo = 0L
        var transferencia = 0L
        var cantidad = 0
        var unidades = 0
        db.rawQuery(
            """
            SELECT COUNT(DISTINCT grupo) AS n, IFNULL(SUM(total_centavos), 0) AS t,
                   IFNULL(SUM(cantidad), 0) AS u,
                   IFNULL(SUM(CASE WHEN pago = 'EFECTIVO' THEN total_centavos ELSE 0 END), 0) AS e,
                   IFNULL(SUM(CASE WHEN pago = 'TRANSFERENCIA' THEN total_centavos ELSE 0 END), 0) AS tr
            FROM ventas WHERE anulada = 0 AND fecha_ms >= ? AND fecha_ms < ?
            """.trimIndent(),
            arrayOf(desdeMs.toString(), hastaMs.toString())
        ).use { c ->
            if (c.moveToNext()) {
                cantidad = c.getInt(0)
                total = c.getLong(1)
                unidades = c.getInt(2)
                efectivo = c.getLong(3)
                transferencia = c.getLong(4)
            }
        }
        return ResumenDia(
            totalCentavos = total,
            efectivoCentavos = efectivo,
            transferenciaCentavos = transferencia,
            cantidadVentas = cantidad,
            unidades = unidades
        )
    }

    /** Totales de los últimos días (para ver cómo viene la semana). */
    fun totalesPorDia(limite: Int = 14): List<DiaConTotal> {
        val lista = mutableListOf<DiaConTotal>()
        db.rawQuery(
            """
            SELECT strftime('%Y-%m-%d', fecha_ms / 1000, 'unixepoch', 'localtime') AS dia,
                   SUM(total_centavos) AS t, COUNT(DISTINCT grupo) AS n
            FROM ventas WHERE anulada = 0
            GROUP BY dia ORDER BY dia DESC LIMIT ?
            """.trimIndent(),
            arrayOf(limite.toString())
        ).use { c ->
            while (c.moveToNext()) {
                lista += DiaConTotal(
                    dia = c.getString(0) ?: "",
                    totalCentavos = c.getLong(1),
                    cantidadVentas = c.getInt(2)
                )
            }
        }
        return lista
    }

    /** Dinero y unidades de todas las ventas (histórico) + lo que hay en el depósito. */
    fun totalesHistoricos(): TotalesHistoricos {
        var ventas = 0
        var dinero = 0L
        var unidades = 0
        db.rawQuery(
            "SELECT COUNT(DISTINCT grupo), IFNULL(SUM(total_centavos), 0), IFNULL(SUM(cantidad), 0) " +
                "FROM ventas WHERE anulada = 0",
            null
        ).use { c ->
            if (c.moveToNext()) {
                ventas = c.getInt(0)
                dinero = c.getLong(1)
                unidades = c.getInt(2)
            }
        }
        var enStock = 0
        var valor = 0L
        db.rawQuery(
            "SELECT IFNULL(SUM(CASE WHEN controla_stock = 1 THEN stock ELSE 0 END), 0), " +
                "IFNULL(SUM(CASE WHEN controla_stock = 1 THEN stock * precio_centavos ELSE 0 END), 0) " +
                "FROM productos",
            null
        ).use { c ->
            if (c.moveToNext()) {
                enStock = c.getInt(0)
                valor = c.getLong(1)
            }
        }
        return TotalesHistoricos(
            dineroCentavos = dinero,
            ventas = ventas,
            unidadesVendidas = unidades,
            unidadesEnStock = enStock,
            valorInventarioCentavos = valor
        )
    }

    /**
     * Filas de stock: por cada producto, cuántas unidades se registraron (entraron),
     * cuántas se vendieron y cuántas quedan.
     */
    fun filasStock(): List<FilaStock> =
        db.rawQuery(
            "SELECT * FROM productos ORDER BY nombre COLLATE NOCASE ASC",
            null
        ).use { c ->
            val lista = mutableListOf<FilaStock>()
            while (c.moveToNext()) {
                val p = leerProducto(c)
                val vendidas = p.vendidos
                val quedan = if (p.controlaStock) p.stock else 0
                lista += FilaStock(
                    producto = p,
                    registradas = vendidas + quedan,
                    vendidas = vendidas,
                    quedan = quedan
                )
            }
            lista
        }

    /** Categorías que ya se usaron, para ofrecerlas al cargar un producto nuevo. */
    fun categorias(): List<String> {
        val lista = mutableListOf<String>()
        db.rawQuery(
            "SELECT DISTINCT categoria FROM productos " +
                "WHERE categoria IS NOT NULL AND TRIM(categoria) <> '' " +
                "ORDER BY categoria COLLATE NOCASE ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val categoria = c.getString(0)
                if (!categoria.isNullOrBlank()) lista += categoria
            }
        }
        return lista
    }

    // ------------------------------------------------------------- conversores

    private fun leerProducto(c: Cursor) = Producto(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        nombre = c.getString(c.getColumnIndexOrThrow("nombre")),
        precioCentavos = c.getLong(c.getColumnIndexOrThrow("precio_centavos")),
        stock = c.getInt(c.getColumnIndexOrThrow("stock")),
        controlaStock = c.getInt(c.getColumnIndexOrThrow("controla_stock")) != 0,
        foto = c.getString(c.getColumnIndexOrThrow("foto")),
        vendidos = c.getInt(c.getColumnIndexOrThrow("vendidos")),
        minimo = c.getInt(c.getColumnIndexOrThrow("minimo")),
        categoria = c.getString(c.getColumnIndexOrThrow("categoria")),
        orden = c.getInt(c.getColumnIndexOrThrow("orden"))
    )

    private fun leerVenta(c: Cursor) = Venta(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        grupo = c.getLong(c.getColumnIndexOrThrow("grupo")),
        fechaMs = c.getLong(c.getColumnIndexOrThrow("fecha_ms")),
        productoId = c.getLong(c.getColumnIndexOrThrow("producto_id")),
        productoNombre = c.getString(c.getColumnIndexOrThrow("producto_nombre")),
        precioCentavos = c.getLong(c.getColumnIndexOrThrow("precio_centavos")),
        cantidad = c.getInt(c.getColumnIndexOrThrow("cantidad")),
        totalCentavos = c.getLong(c.getColumnIndexOrThrow("total_centavos")),
        pago = FormaPago.desde(c.getString(c.getColumnIndexOrThrow("pago"))),
        anulada = c.getInt(c.getColumnIndexOrThrow("anulada")) != 0
    )

    private fun leerMovimiento(c: Cursor) = Movimiento(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        fechaMs = c.getLong(c.getColumnIndexOrThrow("fecha_ms")),
        productoId = c.getLong(c.getColumnIndexOrThrow("producto_id")),
        tipo = TipoMovimiento.entries.firstOrNull {
            it.name == c.getString(c.getColumnIndexOrThrow("tipo"))
        } ?: TipoMovimiento.AJUSTE,
        delta = c.getInt(c.getColumnIndexOrThrow("delta")),
        quedan = c.getInt(c.getColumnIndexOrThrow("quedan")),
        nota = c.getString(c.getColumnIndexOrThrow("nota"))
    )

    companion object {
        /** Desde las 00:00 de hoy, hora del teléfono. */
        fun inicioDelDia(ahoraMs: Long = System.currentTimeMillis()): Long {
            val zona = TimeZone.getDefault()
            val calendario = java.util.Calendar.getInstance(zona)
            calendario.timeInMillis = ahoraMs
            calendario.set(java.util.Calendar.HOUR_OF_DAY, 0)
            calendario.set(java.util.Calendar.MINUTE, 0)
            calendario.set(java.util.Calendar.SECOND, 0)
            calendario.set(java.util.Calendar.MILLISECOND, 0)
            return calendario.timeInMillis
        }
    }
}
