package com.streamer.extractor

import com.streamer.model.ModuleScript

/** Lee el script JSON de un módulo de página sin dependencias extra. */
object ModuleScriptParser {
    fun parse(json: String): ModuleScript? {
        val text = json.trim()
        if (!text.startsWith("{")) return null
        fun field(vararg names: String): String {
            for (name in names) {
                val regex = Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
                val match = regex.find(text) ?: continue
                return unescape(match.groupValues[1])
            }
            return ""
        }
        val script = ModuleScript(
            name = field("name", "nombre"),
            baseUrl = field("baseUrl", "url", "base"),
            moviesPath = field("moviesPath", "peliculas", "movies"),
            seriesPath = field("seriesPath", "series"),
            searchPath = field("searchPath", "buscar", "search"),
            itemSelector = field("item", "itemSelector", "tarjeta"),
            titleSelector = field("title", "titleSelector", "titulo"),
            posterSelector = field("poster", "posterSelector"),
            synopsisSelector = field("synopsis", "synopsisSelector", "sinopsis"),
            seasonSelector = field("season", "seasonSelector", "temporada"),
            episodeSelector = field("episode", "episodeSelector", "capitulo", "episodio"),
            serverSelector = field("server", "serverSelector", "servidor")
        )
        return if (script.baseUrl.isBlank() && script.itemSelector.isBlank()) null else script
    }

    private fun unescape(value: String): String = value
        .replace("\\/", "/")
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")
}
