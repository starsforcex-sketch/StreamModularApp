package com.streammodular.app.extractor

/**
 * Base64 propio (sin android.util): la app soporta API 24 y `java.util.Base64` exige 26,
 * además así el decodificador se puede probar en la JVM.
 */
object Base64Lite {

    private const val ALFABETO =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(texto: String): String {
        val bytes = texto.toByteArray(Charsets.UTF_8)
        val salida = StringBuilder()
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else -1
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else -1
            salida.append(ALFABETO[b0 shr 2])
            salida.append(ALFABETO[((b0 and 0x03) shl 4) or (if (b1 >= 0) b1 shr 4 else 0)])
            salida.append(if (b1 >= 0) ALFABETO[((b1 and 0x0F) shl 2) or (if (b2 >= 0) b2 shr 6 else 0)] else '=')
            salida.append(if (b2 >= 0) ALFABETO[b2 and 0x3F] else '=')
            i += 3
        }
        return salida.toString()
    }

    fun decode(texto: String): String {
        val limpio = texto.filter { it in ALFABETO || it == '=' || it == '-' || it == '_' }
            .replace('-', '+')
            .replace('_', '/')
        val bytes = ArrayList<Byte>(limpio.length * 3 / 4 + 3)
        var buffer = 0
        var bits = 0
        for (ch in limpio) {
            if (ch == '=') break
            val valor = ALFABETO.indexOf(ch)
            if (valor < 0) continue
            buffer = (buffer shl 6) or valor
            bits += 6
            if (bits >= 8) {
                bits -= 8
                bytes.add(((buffer shr bits) and 0xFF).toByte())
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }
}

/** Desempaqueta el `eval(function(p,a,c,k,e,d){…})` típico de Streamwish, Filemoon y Netu. */
object JsUnpacker {

    private val empaquetado = Regex(
        """}\s*\(\s*'(.*)'\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*'(.*?)'\s*\.split\(\s*'\|'\s*\)""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )

    /** Devuelve el código desempaquetado que haya en [html] (todo concatenado). */
    fun unpack(html: String): String {
        if (html.isBlank()) return ""
        val salida = StringBuilder()
        for (match in empaquetado.findAll(html)) {
            val payload = match.groupValues[1]
            val base = match.groupValues[2].toIntOrNull() ?: continue
            val palabras = match.groupValues[4].split('|')
            if (base < 2 || palabras.isEmpty()) continue
            salida.append(desempaquetar(payload, base, palabras)).append('\n')
        }
        return salida.toString()
    }

    /** Igual que [unpack] pero devuelve el HTML original si no había nada empaquetado. */
    fun unpackAndCombine(html: String): String {
        val des = unpack(html)
        return if (des.isBlank()) html else html + "\n" + des
    }

    private fun desempaquetar(payload: String, base: Int, palabras: List<String>): String {
        var texto = payload
        for (indice in palabras.indices) {
            val palabra = palabras[indice]
            if (palabra.isBlank()) continue
            val token = indice.toString(base)
            texto = texto.replace(Regex("\\b" + Regex.escape(token) + "\\b"), Regex.escapeReplacement(palabra))
        }
        return texto
    }
}
