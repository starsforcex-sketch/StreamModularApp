package com.streammodular.app

import com.streammodular.app.model.MediaType
import com.streammodular.app.model.ModuleType
import com.streammodular.app.model.StreamType
import com.streammodular.app.model.UrlModuleConfig
import com.streammodular.app.model.VideoServer
import com.streammodular.app.scanner.ServerExtractorRegistry
import com.streammodular.app.scanner.UrlScanner
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlScannerTest {

    private val offlineScanner = UrlScanner(
        extractorRegistry = ServerExtractorRegistry.createDefault(httpClient = null)
    )

    @Test
    fun `scanUrl detects direct m3u8 stream without network`() = runTest {
        val result = offlineScanner.scanUrl("https://cdn.ejemplo.com/live/master_1080p.m3u8")
        assertEquals(1, result.videoServers.size)
        val server = result.videoServers.first()
        assertEquals(StreamType.HLS, server.streamType)
        assertEquals("1080p", server.quality)
        assertTrue(server.isDirectPlayable)
    }

    @Test
    fun `VideoServer playback flags are derived from the stream type`() {
        val embed = VideoServer(
            name = "Embed",
            url = "https://embed.ejemplo.com/v/1",
            streamType = StreamType.EMBED
        )
        assertFalse(embed.isDirectPlayable)
        assertTrue(embed.isEmbedPlayable)
        assertTrue(embed.canPlayInApp)

        val hls = VideoServer(
            name = "HLS",
            url = "https://cdn.ejemplo.com/master.m3u8",
            streamType = StreamType.HLS
        )
        assertTrue(hls.isDirectPlayable)
        assertFalse(hls.isEmbedPlayable)
        assertTrue(hls.canPlayInApp)

        // Un servidor de tipo desconocido se abre en la WebView interna: la app nunca
        // manda al usuario a Chrome.
        val unknown = VideoServer(name = "Página", url = "https://ejemplo.com/pagina")
        assertTrue(unknown.isEmbedPlayable)
        assertTrue(unknown.canPlayInApp)
    }

    @Test
    fun `parseHtmlResponse extracts video tags, script streams, iframes, and episodes`() = runTest {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <title>Serie de Prueba</title>
                <meta property="og:title" content="Mi Serie Modular" />
                <meta property="og:image" content="/posters/serie.jpg" />
            </head>
            <body>
                <h1>Mi Serie Modular</h1>
                <video>
                    <source src="/media/trailer_720p.mp4" type="video/mp4" />
                </video>
                <script>
                    var playerConfig = { file: "https://stream.ejemplo.com/hls/ep1.m3u8" };
                </script>
                <iframe src="https://embed.ejemplo.com/v/abc123" title="Servidor Rápido"></iframe>
                <ul class="episodes">
                    <li><a href="/ver/s01e01">S01E01 - El Comienzo</a></li>
                    <li><a href="/ver/1x02">1x02 - Segundo Capítulo</a></li>
                </ul>
            </body>
            </html>
        """.trimIndent()

        val result = offlineScanner.parseHtmlResponse("https://ejemplo.com/serie/1", html)

        assertEquals("Mi Serie Modular", result.pageTitle)
        assertEquals(MediaType.SERIES, result.detectedType)
        assertEquals("https://ejemplo.com/posters/serie.jpg", result.mediaDetails?.posterUrl)

        // Servidores: 1 MP4 directo + 1 HLS de script + 1 Iframe embed
        assertEquals(3, result.videoServers.size)
        assertTrue(result.videoServers.any { it.streamType == StreamType.MP4 && it.url == "https://ejemplo.com/media/trailer_720p.mp4" })
        assertTrue(result.videoServers.any { it.streamType == StreamType.HLS && it.url == "https://stream.ejemplo.com/hls/ep1.m3u8" })
        assertTrue(result.videoServers.any { it.streamType == StreamType.EMBED && it.url == "https://embed.ejemplo.com/v/abc123" })

        // Episodios
        assertEquals(2, result.episodes.size)
        assertEquals(1, result.episodes[0].seasonNumber)
        assertEquals(1, result.episodes[0].episodeNumber)
        assertEquals(1, result.episodes[1].seasonNumber)
        assertEquals(2, result.episodes[1].episodeNumber)
    }

    @Test
    fun `parseHtmlResponse extracts catalog with CSS rules`() = runTest {
        val html = """
            <html><body>
                <div class="grid">
                    <article class="card">
                        <a class="link" href="/peli/10">
                            <img class="thumb" data-src="/img/peli10.jpg" />
                            <h3 class="name">Película Uno</h3>
                        </a>
                    </article>
                    <article class="card">
                        <a class="link" href="/serie/20">
                            <img class="thumb" src="/img/serie20.jpg" />
                            <h3 class="name">Serie Dos</h3>
                        </a>
                    </article>
                </div>
            </body></html>
        """.trimIndent()

        val config = UrlModuleConfig(
            id = "custom_css",
            name = "Custom CSS",
            baseUrl = "https://catalogo.ejemplo.com",
            moduleType = ModuleType.CSS_RULES,
            itemSelector = "article.card",
            titleSelector = "h3.name",
            linkSelector = "a.link",
            imageSelector = "img.thumb"
        )

        val result = offlineScanner.parseHtmlResponse("https://catalogo.ejemplo.com/", html, config)
        assertEquals(2, result.catalogItems.size)
        assertEquals("Película Uno", result.catalogItems[0].title)
        assertEquals("https://catalogo.ejemplo.com/peli/10", result.catalogItems[0].url)
        assertEquals("https://catalogo.ejemplo.com/img/peli10.jpg", result.catalogItems[0].posterUrl)
        assertEquals(MediaType.SERIES, result.catalogItems[1].type)
    }

    @Test
    fun `parseJsonResponse extracts JSON catalog items and streams`() {
        val jsonPayload = """
            {
              "items": [
                {
                  "id": "m1",
                  "title": "Documental Abierto",
                  "type": "movie",
                  "poster": "/img/doc.jpg",
                  "streamUrl": "https://cdn.ejemplo.com/doc.mp4"
                }
              ]
            }
        """.trimIndent()

        val result = offlineScanner.parseJsonResponse("https://api.ejemplo.com/catalog.json", jsonPayload, "json_mod")
        assertEquals(1, result.catalogItems.size)
        assertEquals("Documental Abierto", result.catalogItems[0].title)
        assertEquals("https://api.ejemplo.com/img/doc.jpg", result.catalogItems[0].posterUrl)
        assertEquals(1, result.catalogItems[0].servers.size)
        assertEquals(StreamType.MP4, result.catalogItems[0].servers[0].streamType)
    }

    @Test
    fun `parseHtmlResponse extracts homepage movies and series sections plus full synopsis`() = runTest {
        val homeHtml = """
            <html>
            <head><title>Inicio Streaming</title></head>
            <body>
                <section class="movies-section">
                    <h2>Películas Estreno</h2>
                    <article class="card">
                        <a href="/ver/accion-1">
                            <img src="/img/p1.jpg" />
                            <h3>Aventura Urbana</h3>
                        </a>
                        <span class="rating">4.9</span>
                        <span class="genre">Acción</span>
                    </article>
                </section>
                <section class="series-section">
                    <h2>Series Populares</h2>
                    <a href="https://inicio.ejemplo.com/peliculas">Películas</a>
                    <a href="https://series.ejemplo.com/series">Series</a>
                    <iframe src="https://player.ejemplo.com/embed/1"></iframe>
                    <article class="card">
                        <a href="/ver/drama-1">
                            <img src="/img/s1.jpg" />
                            <h3>Crónicas del Sur</h3>
                        </a>
                    </article>
                </section>
            </body>
            </html>
        """.trimIndent()

        val homeResult = offlineScanner.parseHtmlResponse("https://inicio.ejemplo.com/", homeHtml)
        assertEquals(2, homeResult.catalogItems.size)
        assertEquals(MediaType.MOVIE, homeResult.catalogItems[0].type)
        assertEquals("4.9", homeResult.catalogItems[0].rating)
        assertEquals("Acción", homeResult.catalogItems[0].genre)
        assertEquals(MediaType.SERIES, homeResult.catalogItems[1].type)
        assertTrue(homeResult.discoveredSubdomains.contains("https://series.ejemplo.com"))
        assertTrue(homeResult.discoveredSubdomains.contains("https://player.ejemplo.com"))
        assertTrue(homeResult.discoveredRoutes.any { it.contains("/peliculas") })

        val detailHtml = """
            <html>
            <head><meta property="og:description" content="Corto" /></head>
            <body>
                <h1>Crónicas del Sur</h1>
                <div class="sinopsis">
                    Una historia épica sobre exploradores que descubren un portal dimensional oculto en la montaña.
                </div>
                <div class="season" data-season="2">
                    <a href="/ep/201">Capítulo 1 - El Portal</a>
                    <a href="/ep/202">Capítulo 2 - El Regreso</a>
                </div>
            </body>
            </html>
        """.trimIndent()

        val detailResult = offlineScanner.parseHtmlResponse("https://inicio.ejemplo.com/ver/drama-1", detailHtml)
        assertTrue(detailResult.mediaDetails?.description?.contains("portal dimensional") == true)
        assertEquals(2, detailResult.mediaDetails?.effectiveEpisodeCount)
        assertEquals(2, detailResult.episodes[0].seasonNumber)
        assertEquals(1, detailResult.episodes[0].episodeNumber)
        assertEquals(2, detailResult.episodes[1].seasonNumber)
        assertEquals(2, detailResult.episodes[1].episodeNumber)
    }
}
