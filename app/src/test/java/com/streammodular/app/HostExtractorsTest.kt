package com.streammodular.app

import com.streammodular.app.extractor.Base64Lite
import com.streammodular.app.extractor.HostExtractors
import com.streammodular.app.extractor.JsUnpacker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lógica de los extractores propios (sin red). */
class HostExtractorsTest {

    private val extractores = HostExtractors()

    @Test
    fun `streamtape arma el enlace con el robotlink y el token`() {
        val html = """
            <div id="robotlink" style="display:none;">//streamtape.com/get_video?id=AbC123&expires=1700000000&ip=1.2.3.4&token=</div>
            <script>
              document.getElementById('robotlink').innerHTML = '//streamtape.com/get_video?id=AbC123&expires=1700000000&ip=1.2.3.4&token=XYZ789&stream=1';
            </script>
        """.trimIndent()

        val fuente = extractores.fuenteStreamtape(html)

        assertEquals(
            "https://streamtape.com/get_video?id=AbC123&expires=1700000000&ip=1.2.3.4&token=XYZ789",
            fuente
        )
    }

    @Test
    fun `voe decodifica el json ofuscado`() {
        val fuente = "https://delivery.voe.sx/cdn/abc/index.m3u8"
        val html = """<script type="application/json">["${codificarVoe("""{"source":"$fuente","otro":1}""")}"]</script>"""

        assertEquals(fuente, extractores.fuenteVoe(html))
    }

    @Test
    fun `el desempaquetador de js saca el m3u8`() {
        // eval(function(p,a,c,k,e,d){...}('2',4,4,'a|b|https://host/x/index.m3u8|c'.split('|'),0,{}))
        val html = """
            <script>
              eval(function(p,a,c,k,e,d){e=function(c){return c};if(!''.replace(/^/,String)){while(c--){d[c]=k[c]||c}k=[function(e){return d[e]}];e=function(){return'\\w+'};c=1};
              return p}( '2',4,4,'a|b|https://host/x/index.m3u8|c'.split('|'),0,{}))
            </script>
        """.trimIndent()

        val desempaquetado = JsUnpacker.unpack(html)

        assertTrue(desempaquetado.contains("https://host/x/index.m3u8"))
    }

    @Test
    fun `base64 propio decodifica igual que el estandar`() {
        assertEquals("hola mundo", Base64Lite.decode("aG9sYSBtdW5kbw=="))
        assertEquals("{\"a\":1}", Base64Lite.decode("eyJhIjoxfQ=="))
    }

    /** Inversa del algoritmo de Voe, para poder probarlo con datos conocidos. */
    private fun codificarVoe(json: String): String {
        val paso1 = Base64Lite.encode(json)
        val paso2 = paso1.reversed().map { (it.code + 3).toChar() }.joinToString("")
        val paso3 = Base64Lite.encode(paso2)
        return paso3.map { caracter ->
            when (caracter) {
                in 'A'..'Z' -> ('A'.code + (caracter.code - 'A'.code + 13) % 26).toChar()
                in 'a'..'z' -> ('a'.code + (caracter.code - 'a'.code + 13) % 26).toChar()
                else -> caracter
            }
        }.joinToString("")
    }

    @Test
    fun `mixdrop saca la url directa del wurl`() {
        val html = """<script>var jugg = document.getElementById('vplayer');wurl="//mx.example/abc/media.mp4";</script>"""
        assertEquals("https://mx.example/abc/media.mp4", extractores.fuenteMixdrop(html))
    }

    @Test
    fun `uqload saca las fuentes del player`() {
        val html = """<script>jw.setup({ sources: [{file: "https://u.example/v1.mp4"},{file:"https://u.example/v2.mp4"}] });</script>"""
        assertEquals(
            listOf("https://u.example/v1.mp4", "https://u.example/v2.mp4"),
            extractores.fuentesUqload(html)
        )
    }

    @Test
    fun `okru lee las calidades de data-options`() {
        val html = """<div id="main" data-options="{&quot;flashvars&quot;:{&quot;metadata&quot;:&quot;{\&quot;videos\&quot;:[{\&quot;url\&quot;:\&quot;https://ok.example/v.mp4\&quot;,\&quot;name\&quot;:\&quot;hd\&quot;}]}&quot;}}"></div>"""

        val fuentes = extractores.fuentesOkru(html)

        assertEquals(1, fuentes.size)
        assertEquals("720p", fuentes.first().first)
        assertEquals("https://ok.example/v.mp4", fuentes.first().second)
    }

    @Test
    fun `doodstream obtiene el endpoint pass_md5 y el token`() {
        val html = """
            <script>
              var url = '/pass_md5/abcd/efgh';
              function makePlay() { return '?token=TOKEN123&expiry='; }
            </script>
        """.trimIndent()

        assertEquals("/pass_md5/abcd/efgh", extractores.endpointDoodstream(html))
        assertEquals("?token=TOKEN123&expiry=", extractores.tokenDoodstream(html))
    }

    @Test
    fun `streamtape tambien lee la variante ideoooolink con token partido`() {
        val html = """
            <div id="ideoooolink" style="display:none;">//streamtape.com/get_video?id=Q1&expires=99&ip=1.1.1.1&token=</div>
            <script>
              document.getElementById('ideoooolink').innerHTML = '//streamtape.com/get_video?id=Q1&expires=99&ip=1.1.1.1&token=' + ('AAA' + 'BBB');
            </script>
        """.trimIndent()

        assertEquals(
            "https://streamtape.com/get_video?id=Q1&expires=99&ip=1.1.1.1&token=AAABBB",
            extractores.fuenteStreamtape(html)
        )
    }
}
