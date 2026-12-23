package com.streamer.extractor

import com.streamer.model.ModuleResolver
import com.streamer.model.ModuleScript

/**
 * Lee el script JSON de un módulo de página sin dependencias extra.
 *
 * Acepta dos formatos:
 * 1. Plano (v1): campos sueltos (name, baseUrl, item, title, ...).
 * 2. StreamerModular por secciones (v2), el formato propio de la app:
 *    {
 *      "formato": "streamer-modular/2",
 *      "modulo":  { "nombre": "...", "baseUrl": "https://..." },
 *      "inicio":  { "peliculas": "/peliculas", "series": "/series",
 *                   "tarjeta": ".item", "titulo": ".title", "poster": "img" },
 *      "buscador":{ "ruta": "/buscar?q={q}", "tarjeta": ".resultado" },
 *      "ficha":   { "sinopsis": ".descripcion", "generos": ".generos a",
 *                   "portada": ".poster img" },
 *      "temporadas": { "bloque": ".temporada" },
 *      "capitulos":  { "enlace": ".capitulos a" },
 *      "servidores": { "selector": "iframe, .servidores a" }
 *    }
 * Todos los campos son opcionales: lo que falte lo resuelve el
 * extractor automático.
 */
object ModuleScriptParser {
    fun parse(json: String): ModuleScript? {
        val text = json.trim()
        if (!text.startsWith("{")) return null

        fun fieldIn(scope: String, vararg names: String): String {
            for (name in names) {
                val regex = Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
                val match = regex.find(scope) ?: continue
                return unescape(match.groupValues[1])
            }
            return ""
        }

        fun field(vararg names: String): String = fieldIn(text, *names)

        // Sub-objeto de una sección, p. ej. "inicio": { ... }
        fun section(name: String): String {
            val key = Regex("\"" + Regex.escape(name) + "\"\\s*:\\s*\\{").find(text) ?: return ""
            var depth = 0
            var inString = false
            var escaped = false
            for (i in key.range.last until text.length) {
                val c = text[i]
                when {
                    escaped -> escaped = false
                    c == '\\' && inString -> escaped = true
                    c == '"' -> inString = !inString
                    !inString && c == '{' -> depth++
                    !inString && c == '}' -> {
                        depth--
                        if (depth == 0) return text.substring(key.range.last, i + 1)
                    }
                }
            }
            return ""
        }

        val modulo = section("modulo")
        val inicio = section("inicio")
        val buscador = section("buscador")
        val ficha = section("ficha")
        val temporadas = section("temporadas")
        val capitulos = section("capitulos")
        val servidores = section("servidores")

        fun firstOf(vararg values: String): String =
            values.firstOrNull { it.isNotBlank() }.orEmpty()

        // Lista de objetos de "resolvers": [ { ... }, { ... } ]
        fun resolverObjects(): List<String> {
            val key = Regex("\"resolvers\"\\s*:\\s*\\[").find(text) ?: return emptyList()
            val objects = mutableListOf<String>()
            var i = key.range.last + 1
            while (i < text.length) {
                when (text[i]) {
                    ']' -> return objects
                    '{' -> {
                        var depth = 0
                        var inString = false
                        var escaped = false
                        var j = i
                        while (j < text.length) {
                            val c = text[j]
                            when {
                                escaped -> escaped = false
                                c == '\\' && inString -> escaped = true
                                c == '"' -> inString = !inString
                                !inString && c == '{' -> depth++
                                !inString && c == '}' -> {
                                    depth--
                                    if (depth == 0) break
                                }
                            }
                            j++
                        }
                        if (j >= text.length) return objects
                        objects += text.substring(i, j + 1)
                        i = j + 1
                    }
                    else -> i++
                }
            }
            return objects
        }

        val resolvers = resolverObjects().mapNotNull { obj ->
            val resolver = ModuleResolver(
                name = fieldIn(obj, "nombre", "name"),
                match = fieldIn(obj, "coincide", "match", "dominio", "host"),
                selector = fieldIn(obj, "selector"),
                pattern = fieldIn(obj, "patron", "pattern", "regex"),
                attribute = fieldIn(obj, "atributo", "attribute", "attr")
            )
            resolver.takeIf { it.match.isNotBlank() }
        }

        val script = ModuleScript(
            name = firstOf(fieldIn(modulo, "nombre", "name"), field("name", "nombre")),
            baseUrl = firstOf(
                fieldIn(modulo, "baseUrl", "url", "base"),
                field("baseUrl", "url", "base")
            ),
            moviesPath = firstOf(
                fieldIn(inicio, "peliculas", "moviesPath", "movies"),
                field("moviesPath", "peliculas", "movies")
            ),
            seriesPath = firstOf(
                fieldIn(inicio, "series", "seriesPath"),
                field("seriesPath", "series")
            ),
            searchPath = firstOf(
                fieldIn(buscador, "ruta", "searchPath", "buscar", "search"),
                field("searchPath", "buscar", "search")
            ),
            itemSelector = firstOf(
                fieldIn(inicio, "tarjeta", "item", "itemSelector"),
                field("item", "itemSelector", "tarjeta")
            ),
            titleSelector = firstOf(
                fieldIn(inicio, "titulo", "title", "titleSelector"),
                field("title", "titleSelector", "titulo")
            ),
            posterSelector = firstOf(
                fieldIn(inicio, "poster", "posterSelector"),
                field("poster", "posterSelector")
            ),
            synopsisSelector = firstOf(
                fieldIn(ficha, "sinopsis", "synopsis", "synopsisSelector"),
                field("synopsis", "synopsisSelector", "sinopsis")
            ),
            seasonSelector = firstOf(
                fieldIn(temporadas, "bloque", "season", "seasonSelector", "temporada"),
                field("season", "seasonSelector", "temporada")
            ),
            episodeSelector = firstOf(
                fieldIn(capitulos, "enlace", "episode", "episodeSelector", "capitulo", "episodio"),
                field("episode", "episodeSelector", "capitulo", "episodio")
            ),
            serverSelector = firstOf(
                fieldIn(servidores, "selector", "server", "serverSelector", "servidor"),
                field("server", "serverSelector", "servidor")
            ),
            searchItemSelector = fieldIn(buscador, "tarjeta", "item", "itemSelector"),
            genreSelector = fieldIn(ficha, "generos", "genres", "genreSelector"),
            backdropSelector = fieldIn(ficha, "portada", "backdrop", "backdropSelector"),
            episodeType = fieldIn(capitulos, "tipo", "type").lowercase(),
            episodeVariable = fieldIn(capitulos, "variable"),
            episodeUrlPattern = fieldIn(capitulos, "urlPatron", "urlPattern"),
            episodeEndpoint = fieldIn(capitulos, "endpoint", "api"),
            serverType = fieldIn(servidores, "tipo", "type").lowercase(),
            serverVariable = fieldIn(servidores, "variable"),
            serverEndpoint = fieldIn(servidores, "endpoint", "api"),
            resolvers = resolvers
        )
        return if (script.baseUrl.isBlank() && script.itemSelector.isBlank()) null else script
    }

    /** Lee una plantilla de resolver suelta: { "resolvers": [...] } o un solo resolver. */
    fun parseResolvers(json: String): List<ModuleResolver> {
        val text = json.trim()
        if (!text.startsWith("{")) return emptyList()
        val wrapped = if (text.contains("\"resolvers\"")) {
            "{\"baseUrl\":\"https://resolver.local\"," + text.drop(1)
        } else {
            "{\"baseUrl\":\"https://resolver.local\",\"resolvers\":[$text]}"
        }
        return parse(wrapped)?.resolvers.orEmpty()
    }

    /** Une varios scripts activos: gana el primer campo no vacío; resolvers se suman. */
    fun merge(scripts: List<ModuleScript>, extraResolvers: List<ModuleResolver>): ModuleScript? {
        if (scripts.isEmpty() && extraResolvers.isEmpty()) return null
        fun pick(field: (ModuleScript) -> String): String =
            scripts.map(field).firstOrNull { it.isNotBlank() }.orEmpty()
        return ModuleScript(
            name = pick { it.name },
            baseUrl = pick { it.baseUrl },
            moviesPath = pick { it.moviesPath },
            seriesPath = pick { it.seriesPath },
            searchPath = pick { it.searchPath },
            itemSelector = pick { it.itemSelector },
            titleSelector = pick { it.titleSelector },
            posterSelector = pick { it.posterSelector },
            synopsisSelector = pick { it.synopsisSelector },
            seasonSelector = pick { it.seasonSelector },
            episodeSelector = pick { it.episodeSelector },
            serverSelector = pick { it.serverSelector },
            searchItemSelector = pick { it.searchItemSelector },
            genreSelector = pick { it.genreSelector },
            backdropSelector = pick { it.backdropSelector },
            episodeType = pick { it.episodeType },
            episodeVariable = pick { it.episodeVariable },
            episodeUrlPattern = pick { it.episodeUrlPattern },
            episodeEndpoint = pick { it.episodeEndpoint },
            serverType = pick { it.serverType },
            serverVariable = pick { it.serverVariable },
            serverEndpoint = pick { it.serverEndpoint },
            resolvers = scripts.flatMap { it.resolvers } + extraResolvers
        )
    }

    private fun unescape(value: String): String = value
        .replace("\\/", "/")
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")
}
