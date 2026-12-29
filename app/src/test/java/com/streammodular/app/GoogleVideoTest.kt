package com.streammodular.app

import com.streammodular.app.extractor.FiltroServidores
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.VideoServer
import com.streammodular.app.scanner.StreamUrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sitios que sirven el video con Blogger / Google Video (VerAnime es uno): el archivo se
 * pide como `videoplayback?…`, sin extensión y con la calidad en el `itag`. Antes el motor
 * descartaba esos enlaces y el capítulo quedaba sin servidores.
 */
class GoogleVideoTest {

    private val progresivo720 =
        "https://redirector.googlevideo.com/videoplayback?expire=1767000000&itag=22" +
            "&mime=video%2Fmp4&dur=1421.5&key=yt8&range=0-1234567"

    private val dash1080 =
        "https://redirector.googlevideo.com/videoplayback?expire=1767000000&itag=137" +
            "&mime=video%2Fmp4&xtags=hevc&range=0-999"

    private val webm360 =
        "https://redirector.googlevideo.com/videoplayback?itag=43&mime=video%2Fwebm"

    @Test
    fun `un videoplayback de Google es un mp4 aunque no tenga extension`() {
        assertEquals(StreamType.MP4, StreamUrlUtils.detectStreamType(progresivo720))
        assertEquals(StreamType.MP4, StreamUrlUtils.detectStreamType(dash1080))
        assertEquals(StreamType.WEBM, StreamUrlUtils.detectStreamType(webm360))
    }

    @Test
    fun `la calidad sale del itag`() {
        assertEquals("720p", StreamUrlUtils.detectQuality(progresivo720))
        assertEquals("1080p", StreamUrlUtils.detectQuality(dash1080))
        assertEquals("360p", StreamUrlUtils.detectQuality(webm360))
        // Se mira el primer `itag` de la dirección, así que el caso se prueba aparte.
        assertEquals(
            "4K",
            StreamUrlUtils.detectQuality(
                "https://redirector.googlevideo.com/videoplayback?itag=38&mime=video%2Fmp4"
            )
        )
    }

    @Test
    fun `la captura de Blogger se considera video real y no basura`() {
        val embed = "https://www.blogger.com/video.g?token=AD6v5dwGN8KpJdoVWrGrknjzN4"
        assertTrue(FiltroServidores.capturaCreible(embed, progresivo720))
        assertFalse(
            FiltroServidores.esBasura(
                VideoServer(
                    name = "Blogger",
                    url = progresivo720,
                    quality = StreamUrlUtils.detectQuality(progresivo720),
                    streamType = StreamUrlUtils.detectStreamType(progresivo720)
                )
            )
        )
    }

    @Test
    fun `una imagen o un anuncio con videoplayback en el nombre no se cuela`() {
        // El filtro de anuncios sigue mandando: la clave es el hosting, no el texto.
        assertFalse(FiltroServidores.capturaCreible("https://sitio.com/e/1", "https://exoclick.com/a.mp4"))
    }
}
