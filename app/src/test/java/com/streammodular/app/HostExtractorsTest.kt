package com.streammodular.app

import com.streammodular.app.extractor.HostExtractors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HostExtractorsTest {

    private val extractores = HostExtractors()

    @Test
    fun `saca el m3u8 de un player con sources`() {
        val html = """
            <script>
              jwplayer("v").setup({
                sources: [{ file: "https://cdn12.example.com/hls/master.m3u8?token=abc" }]
              });
            </script>
        """.trimIndent()

        val fuentes = extractores.fuentesDePlayer(html)

        assertTrue(fuentes.isNotEmpty())
        assertEquals("https://cdn12.example.com/hls/master.m3u8?token=abc", fuentes.first())
    }

    @Test
    fun `saca el m3u8 aunque venga empaquetado con eval`() {
        // eval(function(p,a,c,k,e,d){…}('0',2,1,'https://cdn.example.com/e/master.m3u8'.split('|'),0,{}))
        val html = "eval(function(p,a,c,k,e,d){return p}('0',2,1," +
            "'https://cdn.example.com/e/master.m3u8'.split('|'),0,{}))"

        val fuentes = extractores.fuentesDePlayer(html)

        assertEquals("https://cdn.example.com/e/master.m3u8", fuentes.first())
    }

    @Test
    fun `saca el enlace de un atob en base64`() {
        val url = "https://cdn.example.com/play/index.m3u8"
        val base64 = com.streammodular.app.extractor.Base64Lite.encode(url)
        val html = "<script>var hls = atob(\"$base64\");</script>"

        val fuentes = extractores.fuentesDePlayer(html)

        assertTrue(fuentes.contains(url))
    }

    @Test
    fun `no toma la publicidad ni las miniaturas como video`() {
        val html = """
            <link rel="stylesheet" href="https://cdn.example.com/style.css">
            <img src="https://cdn.example.com/preview/thumb1.jpg">
            <script src="https://prudycrest.cfd/cuid/x.mp4"></script>
            <video src="https://cdn.example.com/real/master.m3u8"></video>
        """.trimIndent()

        val fuentes = extractores.fuentesDePlayer(html)

        assertEquals(listOf("https://cdn.example.com/real/master.m3u8"), fuentes)
    }
}
