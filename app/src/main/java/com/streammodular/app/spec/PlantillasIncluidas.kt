package com.streammodular.app.spec

import android.content.Context

/**
 * Planillas que viajan dentro del APK (carpeta `/planes` del repositorio, copiada a los
 * assets en cada build). Al actualizar la app, los módulos que ya existen se refrescan
 * solos con la versión nueva de la planilla: no hay que volver a pegar el JSON.
 */
object PlantillasIncluidas {

    private const val CARPETA = "planillas"

    /** Pares (planilla, JSON tal cual) de las planillas incluidas. */
    fun leer(context: Context): List<Pair<SpecModule, String>> {
        val archivos = runCatching {
            context.assets.list(CARPETA)?.filter { it.endsWith(".json") }?.sorted().orEmpty()
        }.getOrDefault(emptyList())
        return archivos.mapNotNull { archivo ->
            val texto = runCatching {
                context.assets.open("$CARPETA/$archivo").bufferedReader().use { it.readText() }
            }.getOrNull() ?: return@mapNotNull null
            val spec = SpecModule.parse(texto) ?: return@mapNotNull null
            spec to texto.trim()
        }
    }
}
