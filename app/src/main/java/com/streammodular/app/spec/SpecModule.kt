package com.streammodular.app.spec

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Planilla JSON de módulo ("streamer-modular/2").
 * Describe cómo leer un sitio: catálogo, ficha, capítulos, servidores y resolvers.
 */
@Serializable
data class SpecModule(
    val formato: String = "",
    val modulo: SpecInfo = SpecInfo(),
    val inicio: SpecInicio = SpecInicio(),
    val buscador: SpecBuscador = SpecBuscador(),
    val ficha: SpecFicha = SpecFicha(),
    val temporadas: SpecTemporadas = SpecTemporadas(),
    val capitulos: SpecCapitulos = SpecCapitulos(),
    val servidores: SpecServidores = SpecServidores(),
    val resolvers: List<SpecResolver> = emptyList()
) {
    val nombre: String
        get() = modulo.nombre.trim().ifBlank { modulo.baseUrl.removePrefix("https://").removePrefix("http://") }

    val baseUrl: String
        get() = modulo.baseUrl.trim().trimEnd('/')

    fun absolute(pathOrUrl: String): String {
        val value = pathOrUrl.trim()
        return when {
            value.isBlank() -> baseUrl
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> baseUrl + value
            else -> "$baseUrl/$value"
        }
    }

    companion object {
        val json: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            encodeDefaults = true
            coerceInputValues = true
        }

        /** Devuelve null si el texto no es una planilla válida. */
        fun parse(raw: String): SpecModule? = runCatching {
            val spec = json.decodeFromString<SpecModule>(raw.trim())
            if (spec.modulo.baseUrl.isBlank()) null else spec
        }.getOrNull()

        /** Mensaje de error legible, o null si la planilla es correcta. */
        fun validate(raw: String): String? {
            if (raw.isBlank()) return "Pega el JSON de la planilla"
            val element = runCatching { json.parseToJsonElement(raw) }.getOrNull()
                ?: return "El JSON tiene un error de sintaxis"
            if (element !is kotlinx.serialization.json.JsonObject) return "La planilla debe ser un objeto JSON"
            val spec = parse(raw) ?: return "Falta 'modulo.baseUrl' en la planilla"
            if (spec.inicio.peliculas.isBlank() && spec.inicio.series.isBlank()) {
                return "Falta 'inicio.peliculas' o 'inicio.series'"
            }
            return null
        }
    }
}

@Serializable
data class SpecInfo(
    val nombre: String = "",
    val baseUrl: String = "",
    val version: Int = 1
)

@Serializable
data class SpecInicio(
    val peliculas: String = "",
    val series: String = "",
    val tarjeta: String = "article",
    val titulo: String = "h3",
    val poster: String = "img"
)

@Serializable
data class SpecBuscador(
    val ruta: String = "",
    val tarjeta: String = ""
) {
    val disponible: Boolean
        get() = ruta.isNotBlank()
}

@Serializable
data class SpecFicha(
    val sinopsis: String = "",
    val generos: String = "",
    val portada: String = ""
)

@Serializable
data class SpecTemporadas(
    val bloque: String = ""
) {
    val activa: Boolean
        get() = bloque.isNotBlank() && !bloque.equals("NO_APLICA", ignoreCase = true)
}

@Serializable
data class SpecCapitulos(
    val tipo: String = "dom",          // javascript | dom | endpoint
    val variable: String = "",         // p. ej. "var episodes ="
    val urlPatron: String = "",        // p. ej. "/ver/{slug}-{n}"
    val endpoint: String = "",         // API JSON opcional
    val enlace: String = "",           // selector de enlaces (tipo dom)

    // --- opcionales: endpoints que piden token, id de serie y vienen paginados ---
    val metodo: String = "get",        // get | post (por defecto get, como siempre)
    val token: String = "",            // selector CSS del token (p. ej. "meta[name=csrf-token]")
    val identificador: String = "",    // selector CSS del id de la serie (p. ej. "#guardar-anime")
    val total: String = "",            // clave JSON con el total de episodios ("total")
    val lista: String = "",            // clave JSON con la lista ("data")
    val porPagina: Int = 0,            // episodios por página: activa el paginado en paralelo
    val imagenBase: String = ""        // prefijo para miniaturas que vienen como nombre suelto
) {
    val tipoNormalizado: String
        get() = tipo.trim().lowercase().ifBlank { "dom" }

    val usaPost: Boolean
        get() = metodo.trim().equals("post", ignoreCase = true)

    /** Sólo pagina quien publica un endpoint con `{pagina}` y dice cuántos trae cada página. */
    val paginado: Boolean
        get() = porPagina > 0 && endpoint.contains("{pagina}")
}

@Serializable
data class SpecServidores(
    val tipo: String = "dom",          // javascript | dom | endpoint
    val variable: String = "",         // p. ej. "var videos ="
    val endpoint: String = "",
    val selector: String = ""
) {
    val tipoNormalizado: String
        get() = tipo.trim().lowercase().ifBlank { "dom" }
}

@Serializable
data class SpecResolver(
    val nombre: String = "",
    val coincide: String = "",         // host que activa este resolver (p. ej. "yourupload.com")
    val selector: String = "",         // selector CSS opcional dentro del embed
    val patron: String = "",           // regex sobre el HTML del embed
    val atributo: String = ""          // atributo a leer del selector (src, data-src...)
) {
    fun matches(url: String): Boolean {
        if (coincide.isBlank()) return false
        // Un mismo hosting usa varios dominios (netu.tv, hqq.tv, hqq.ac…): se aceptan
        // separados por coma o espacio en el campo "coincide".
        val needles = coincide.split(',', ';', ' ')
            .map {
                it.trim().lowercase()
                    .removePrefix("*.")
                    .removePrefix(".")
                    .substringBefore('/')
            }
            .filter { it.isNotBlank() }
        if (needles.isEmpty()) return false
        val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull()
            ?: return needles.any { url.lowercase().contains(it) }
        return needles.any { needle ->
            host == needle || host.endsWith(".$needle") || host.contains(needle)
        }
    }
}
