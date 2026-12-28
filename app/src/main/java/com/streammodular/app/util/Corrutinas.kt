package com.streammodular.app.util

import kotlin.coroutines.cancellation.CancellationException

/**
 * Igual que `runCatching`, pero respetando la cancelación de la corrutina.
 *
 * `runCatching` atrapa también `CancellationException` y la convierte en un resultado
 * vacío. Por eso, cuando el usuario volvía atrás, el trabajo cancelado seguía corriendo
 * como si nada: incluso llegaba a lanzar una segunda petición de red (el reintento de
 * `fetchReport`) después de haber salido de la pantalla. Esta versión deja pasar la
 * cancelación tal cual viene.
 */
inline fun <T> intentarSeguro(bloque: () -> T): Result<T> = try {
    Result.success(bloque())
} catch (cancelacion: CancellationException) {
    throw cancelacion
} catch (error: Throwable) {
    Result.failure(error)
}
