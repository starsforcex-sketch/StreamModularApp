package com.streammodular.app

import com.streammodular.app.extractor.FiltroServidores
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FiltroServidoresTest {

    private fun servidor(url: String, tipo: StreamType, nombre: String = "Servidor") =
        VideoServer(name = nombre, url = url, streamType = tipo)

    @Test
    fun `los anuncios y la analitica no son servidores`() {
        assertTrue(FiltroServidores.esBasura(servidor("https://prudycrest.cfd/cuid/abc.mp4", StreamType.MP4)))
        assertTrue(FiltroServidores.esBasura(servidor("https://www.google-analytics.com/g/collect?v=1", StreamType.UNKNOWN)))
        assertTrue(FiltroServidores.esBasura(servidor("https://cdn.sitio.com/logo.png", StreamType.EMBED)))
        assertTrue(FiltroServidores.esBasura(servidor("javascript:void(0)", StreamType.EMBED)))
    }

    @Test
    fun `los reproductores de verdad se conservan`() {
        assertFalse(FiltroServidores.esBasura(servidor("https://mixdrop.ag/e/abc123", StreamType.EMBED)))
        assertFalse(FiltroServidores.esBasura(servidor("https://netu.tv/watch_video.php?v=ABC", StreamType.EMBED)))
        assertFalse(FiltroServidores.esBasura(servidor("https://a4.mp4upload.com:183/d/xyz/video.mp4", StreamType.MP4)))
        assertFalse(FiltroServidores.esBasura(servidor("https://cdn.sitio.com/hls/master.m3u8", StreamType.HLS)))
    }

    @Test
    fun `el mismo hosting repetido queda una sola vez`() {
        val lista = listOf(
            servidor("https://www.mp4upload.com/embed-a.html", StreamType.EMBED, "Mp4upload"),
            servidor("https://www.mp4upload.com/embed-b.html", StreamType.EMBED, "Mp4upload"),
            servidor("https://bysesukior.com/e/uno", StreamType.EMBED, "Filemoon"),
            servidor("https://bysesukior.com/e/dos", StreamType.EMBED, "Filemoon")
        )

        val limpia = FiltroServidores.limpiar(lista)

        assertEquals(2, limpia.size)
    }

    @Test
    fun `una captura de anuncio no se toma como video`() {
        val embed = "https://www.mp4upload.com/embed-a.html"
        assertFalse(FiltroServidores.capturaCreible(embed, "https://prudycrest.cfd/cuid/x.mp4"))
        assertTrue(FiltroServidores.capturaCreible(embed, "https://a4.mp4upload.com:183/d/x/video.mp4"))
        assertTrue(FiltroServidores.capturaCreible(embed, "https://cdn.otro.com/hls/master.m3u8"))
    }
}
