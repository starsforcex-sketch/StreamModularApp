package com.streammodular.app

import com.streammodular.app.extractor.FiltroServidores
import com.streammodular.app.model.MediaType
import com.streammodular.app.model.StreamType
import com.streammodular.app.spec.SpecEngine
import com.streammodular.app.spec.SpecModule
import com.streammodular.app.spec.SpecResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpecEngineTest {

    private val engine = SpecEngine()

    /** Planilla mínima para AnimeFLV y clones (servidores en JavaScript o data-*). */
    private val planillaAnime = """
        {
          "formato": "streamer-modular/2",
          "modulo": { "nombre": "AnimeFLV", "baseUrl": "https://sitio.com", "version": 1 },
          "inicio": { "peliculas": "", "series": "/animes", "tarjeta": "ul.ListAnimes li", "titulo": "h3", "poster": "img" },
          "buscador": { "ruta": "/animes?buscar={q}", "tarjeta": "ul.ListAnimes li" },
          "ficha": { "sinopsis": "div.Description p", "generos": "nav.Nvgnrs a", "portada": "div.AnimeCover img" },
          "temporadas": { "bloque": "NO_APLICA" },
          "capitulos": { "tipo": "dom", "enlace": "" },
          "servidores": { "tipo": "javascript", "variable": "var videos =" }
        }
    """.trimIndent()

    @Test
    fun `limpia los adornos seo del titulo`() {
        assertEquals(
            "Dragon Ball Super: Beerus",
            engine.limpiarTitulo("Ver Anime Dragon Ball Super: Beerus Online Gratis")
        )
        assertEquals(
            "Solo Leveling",
            engine.limpiarTitulo("Solo Leveling ✔ AnimeFLV")
        )
    }

    @Test
    fun `limpia el relleno seo de la sinopsis`() {
        val sucia = "ver online Dragon Ball Super: Beerus en HD, Dragon Ball Super: Beerus ver " +
            "episodios, ver lista de capitulos Dragon Ball Super: Beerus online en AnimeFLV.one " +
            "Dragon ball super: beerus es una version mejorada de los primeros arcos."
        val limpia = engine.limpiarSinopsis(sucia)
        assertTrue(limpia.startsWith("Dragon ball super: beerus es una version mejorada"))
    }

    @Test
    fun `numera bien y sin repetir con la planilla de enlaces`() {
        val json = """
            {
              "formato": "streamer-modular/2",
              "modulo": { "nombre": "AnimeFLV", "baseUrl": "https://sitio.com", "version": 2 },
              "inicio": { "peliculas": "", "series": "/animes", "tarjeta": "article.li", "titulo": "h3", "poster": "img" },
              "buscador": { "ruta": "/animes?buscar={q}", "tarjeta": "article.li" },
              "ficha": { "sinopsis": "div.Description p", "generos": "nav.Nvgnrs a", "portada": "div.AnimeCover img" },
              "temporadas": { "bloque": "NO_APLICA" },
              "capitulos": { "tipo": "dom", "enlace": "a[href*='/ver/']" },
              "servidores": { "tipo": "dom", "selector": ".opt li" }
            }
        """.trimIndent()
        val spec = SpecModule.parse(json)!!
        val html = """
            <ul class="ep">
              <li><a href="/ver/dragon-ball-super-beerus-1"><span><b>Dragon Ball Super: Beerus</b><i>Episodio 1</i></span></a></li>
              <li><a href="/ver/dragon-ball-super-beerus-2"><span><b>Dragon Ball Super: Beerus</b><i>Episodio 2</i></span></a></li>
              <li><a href="/ver/dragon-ball-super-beerus-3"><span><b>Dragon Ball Super: Beerus</b><i>Episodio 3</i></span></a></li>
            </ul>
            <div class="ul lt">
              <article class="li"><a href="/ver/dragon-ball-super-beerus-3">Dragon Ball Super: BeerusEpisodio 3</a></article>
              <article class="li"><a href="/ver/dragon-ball-super-beerus-2">Dragon Ball Super: BeerusEpisodio 2</a></article>
              <article class="li"><a href="/ver/hotel-inhumans-2nd-season-13">Hotel InhumansEpisodio 13</a></article>
            </div>
        """.trimIndent()
        val caps = engine.parseEpisodes(spec, "https://sitio.com/anime/dragon-ball-super-beerus", html)
        assertEquals(3, caps.size)
        assertEquals(listOf(1, 2, 3), caps.map { it.episodeNumber })
        assertEquals(listOf("Episodio 1", "Episodio 2", "Episodio 3"), caps.map { it.title })
    }

    @Test
    fun `lee los capitulos del script var eps`() {
        val html = """
            <div class="info-r" data-ep="11" data-zr="1" data-sl="dragon-ball-super-beerus" data-id="7394">
              <script>var eps = [["12","1",""],["11","1",""],["10","1",""],["9","1",""],["8","1",""],["7","1",""],["6","33",""],["5","1",""],["4","1",""],["3","1",""],["2","1",""],["1","1",""]];</script>
              <ul class="ep"></ul>
            </div>
        """.trimIndent()
        val spec = SpecModule.parse(planillaAnime)!!
        val caps = engine.parseEpisodes(
            spec,
            "https://vww.animeflv.one/anime/dragon-ball-super-beerus",
            html
        )
        assertEquals(12, caps.size)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12), caps.map { it.episodeNumber })
        assertEquals(
            "https://vww.animeflv.one/ver/dragon-ball-super-beerus-1",
            caps.first().url
        )
        assertEquals(
            "https://vww.animeflv.one/ver/dragon-ball-super-beerus-6",
            caps.first { it.episodeNumber == 6 }.url
        )
        assertEquals("Episodio 12", caps.last().title)
        assertTrue(caps.all { it.seasonNumber == 1 })
    }

    @Test
    fun `descarta los capitulos de otras series`() {
        val spec = SpecModule.parse(planillaAnime)!!
        val html = """
            <ul class="ep">
              <li><a href="/ver/dragon-ball-super-beerus-1">Dragon Ball Super: BeerusEpisodio 1</a></li>
              <li><a href="/ver/dragon-ball-super-beerus-2">Dragon Ball Super: BeerusEpisodio 2</a></li>
            </ul>
            <div class="ul lt">
              <article class="li"><a href="/ver/hotel-inhumans-2nd-season-13">Hotel Inhumans 2nd SeasonEpisodio 13</a></article>
              <article class="li"><a href="/ver/ghost-meets-gal-14">Ghost Meets Gal!Episodio 14</a></article>
            </div>
        """.trimIndent()
        val caps = engine.parseEpisodes(spec, "https://sitio.com/anime/dragon-ball-super-beerus", html)
        assertEquals(2, caps.size)
        assertEquals(listOf(1, 2), caps.map { it.episodeNumber })
        assertTrue(caps.all { it.url.contains("dragon-ball-super-beerus") })
    }

    @Test
    fun `lee los seis servidores del atributo data-dwn real`() {
        val html = """<div class="dwn" data-dwn="[&quot;https:\/\/bysesukior.com\/d\/stwoh9i0a9yu&quot;,&quot;https:\/\/doodstream.com\/d\/2vcvie6fn57e&quot;,&quot;https:\/\/dhcplay.com\/f\/3o2f8a5y08ne&quot;,&quot;https:\/\/voe.sx\/yblnnlvhmxfe&quot;,&quot;https:\/\/mixdrop.ag\/f\/1nndq7n3ugoo7v&quot;,&quot;https:\/\/www.mp4upload.com\/6ia7fy6o85no&quot;]"></div>"""
        val servidores = engine.serversDesdeDataDwn("https://vww.animeflv.one/ver/x-1", html)
        assertEquals(6, servidores.size)
        assertTrue(servidores.any { it.name == "Filemoon" })
        assertTrue(servidores.any { it.name == "StreamWish" })
        assertTrue(servidores.any { it.url.contains("mp4upload") })
    }

    @Test
    fun `normaliza capitulos sin temporadas inventadas`() {
        val spec = SpecModule.parse(planillaAnime)!!
        val html = """
            <div class="ListCaps">
              <a href="/ver/dragon-ball-super-beerus-11">Dragon Ball Super: BeerusEpisodio 11</a>
              <a href="/ver/dragon-ball-super-beerus-1">Dragon Ball Super: BeerusEpisodio 1</a>
              <a href="/anime/otro-anime">Otro anime 13 episodios</a>
            </div>
        """.trimIndent()
        val caps = engine.parseEpisodes(spec, "https://sitio.com/anime/dragon-ball-super-beerus", html)
        assertEquals(2, caps.size)
        assertEquals(listOf(1, 11), caps.map { it.episodeNumber })
        assertTrue(caps.all { it.seasonNumber == 1 })
        assertEquals("Episodio 1", caps.first().title)
    }

    @Test
    fun `encuentra servidores con cualquier nombre de variable`() {
        val spec = SpecModule.parse(planillaAnime)!!
        val html = """<script>var servers = [{"server": "filemoon", "code": "abc9"}];</script>"""
        val servidores = engine.parseServers(spec, "https://sitio.com/ver/x-1", html)
        assertTrue(servidores.any { it.url == "https://filemoon.sx/e/abc9" })
    }

    @Test
    fun `encuentra el par con el codigo primero`() {
        val spec = SpecModule.parse(planillaAnime)!!
        val html = """<script>{"code":"q7","server":"voe"}</script>"""
        val servidores = engine.parseServers(spec, "https://sitio.com/ver/x-1", html)
        assertTrue(servidores.any { it.url == "https://voe.sx/e/q7" })
    }

    @Test
    fun `descodifica el id escondido en hexadecimal`() {
        assertEquals("7394-1", engine.hexATexto("373339342d31"))
        assertNull(engine.hexATexto("zz"))
    }

    @Test
    fun `mixdrop saca el wurl en sus distintas formas`() {
        val extractores = com.streammodular.app.extractor.HostExtractors()
        val comun = extractores.fuenteMixdrop(
            """<script>MDCore.wurl="//dokicloud.xyz/abc/def.mp4";</script>"""
        )
        assertEquals("https://dokicloud.xyz/abc/def.mp4", comun)

        val conComillasSimples = extractores.fuenteMixdrop(
            """<script>MDCore.wurl = 'https://dokicloud.xyz/abc/ghi.mp4';</script>"""
        )
        assertEquals("https://dokicloud.xyz/abc/ghi.mp4", conComillasSimples)

        assertNull(extractores.fuenteMixdrop("<html>sin player</html>"))
    }

    @Test
    fun `el resolutor de mixdrop arma el enlace directo`() {
        val planilla = """
            {
              "modulo": { "nombre": "Mix", "baseUrl": "https://sitio.com" },
              "inicio": { "peliculas": "/" },
              "resolvers": [
                {
                  "nombre": "Mixdrop",
                  "coincide": "mixdrop.ag,mixdrop.co,mixdrop.to,mixdrop.sx",
                  "patron": "wurl\\s*[=:]\\s*[\"']((?://|https?://)[^\"']+)[\"']"
                }
              ]
            }
        """.trimIndent()
        val spec = SpecModule.parse(planilla)!!
        val resolver = spec.resolvers.first()
        assertTrue(resolver.matches("https://mixdrop.ag/e/1nndq7n3ugoo7v"))
        assertFalse(resolver.matches("https://voe.sx/e/abc"))

        val server = engine.resolveEmbed(
            resolver,
            "https://mixdrop.ag/e/1nndq7n3ugoo7v",
            """<script>MDCore.wurl="//dokicloud.xyz/v/1nndq7n3ugoo7v.mp4";</script>"""
        )
        assertNotNull(server)
        assertEquals("https://dokicloud.xyz/v/1nndq7n3ugoo7v.mp4", server!!.url)
        assertTrue(server.isDirectPlayable)
    }

    @Test
    fun `descarta imagenes y enlaces del propio sitio`() {
        assertTrue(engine.esServidorDeVideo("https://voe.sx/e/abc", "https://vww.animeflv.one/ver/x-1"))
        assertTrue(
            engine.esServidorDeVideo(
                "https://vww.animeflv.one/ver/otra-serie-2",
                "https://vww.animeflv.one/ver/x-1"
            )
        )
        assertFalse(
            engine.esServidorDeVideo(
                "https://vww.animeflv.one/cdn/img/anime/x.webp?t=0.1.1",
                "https://vww.animeflv.one/ver/x-1"
            )
        )
        assertFalse(engine.esServidorDeVideo("https://i.imgur.com/PvwSl0m.png", "https://vww.animeflv.one/x"))
    }

    @Test
    fun `los enlaces de descarga se convierten en reproductor`() {
        assertEquals("https://bysesukior.com/e/stwoh9i0a9yu", engine.urlDeReproduccion("https://bysesukior.com/d/stwoh9i0a9yu"))
        assertEquals("https://dhcplay.com/e/3o2f8a5y08ne", engine.urlDeReproduccion("https://dhcplay.com/f/3o2f8a5y08ne"))
        assertEquals("https://doodstream.com/e/2vcvie6fn57e", engine.urlDeReproduccion("https://doodstream.com/d/2vcvie6fn57e"))
        assertEquals(
            "https://www.mp4upload.com/embed-6ia7fy6o85no.html",
            engine.urlDeReproduccion("https://www.mp4upload.com/6ia7fy6o85no")
        )
    }

    @Test
    fun `saca el id del capitulo de data-encrypt`() {
        val html = """<ul class="opt" data-encrypt="373339342d31"></ul>"""
        assertEquals("7394-1", engine.tokenDeCapitulo(html))
        assertNull(engine.tokenDeCapitulo("<ul class=\"opt\"></ul>"))
    }

    @Test
    fun `lee los servidores de la api interna del sitio`() {
        val respuesta = "<li encrypt=\"68747470733a2f2f6279736573756b696f722e636f6d2f652f616263\">FILMOON 1</li>"
        val servidores = engine.parseServidoresPlantilla("https://sitio.com/ver/x-1", respuesta)
        assertEquals(1, servidores.size)
        assertEquals("FILMOON 1", servidores.first().name)
        assertEquals("https://bysesukior.com/e/abc", servidores.first().url)
    }

    @Test
    fun `lee los enlaces de descarga de data-dwn`() {
        val html = """<div class="dwn" data-dwn="[&quot;https:\/\/voe.sx\/yblnnlvhmxfe&quot;,&quot;https:\/\/mixdrop.ag\/f\/1nndq7n3ugoo7v&quot;]"></div>"""
        val servidores = engine.serversDesdeDataDwn("https://sitio.com/ver/x-1", html)
        assertEquals(2, servidores.size)
        assertEquals("https://voe.sx/yblnnlvhmxfe", servidores.first().url)
        assertEquals("Voe", servidores.first().name)
    }

    @Test
    fun `servidores desde data-server y data-code`() {
        val spec = SpecModule.parse(planillaAnime)!!
        val html = """
            <ul class="ListOptions">
              <li data-server="filemoon" data-code="abc123">filemoon 1</li>
              <li data-server="mp4upload" data-code="zz9">mp4upload 9</li>
              <li data-server="desconocido" data-code="nada">otro</li>
            </ul>
        """.trimIndent()
        val servidores = engine.parseServers(spec, "https://sitio.com/ver/dragon-ball-1", html)
        val urls = servidores.map { it.url }
        assertTrue(urls.contains("https://filemoon.sx/e/abc123"))
        assertTrue(urls.contains("https://mp4upload.com/embed-zz9.html"))
    }

    @Test
    fun `servidores desde var videos con solo codigo`() {
        val spec = SpecModule.parse(planillaAnime)!!
        val html = """<script>var videos = [{"server":"voe","code":"xyz789"},{"server":"byse","code":"q1"}];</script>"""
        val servidores = engine.parseServers(spec, "https://sitio.com/ver/x-1", html)
        val urls = servidores.map { it.url }
        assertTrue(urls.contains("https://voe.sx/e/xyz789"))
        assertTrue(urls.contains("https://byse.sx/e/q1"))
    }

    @Test
    fun `sin servidores el capitulo se abre en la web interna`() {
        val spec = SpecModule.parse(planillaAnime)!!
        val servidores = engine.parseServers(
            spec,
            "https://sitio.com/ver/dragon-ball-1",
            "<html><body><p>nada de enlaces</p></body></html>"
        )
        assertEquals(1, servidores.size)
        assertEquals(StreamType.EMBED, servidores.first().streamType)
        assertEquals("https://sitio.com/ver/dragon-ball-1", servidores.first().url)
    }

    @Test
    fun `la ficha del anime no inventa un reproductor`() {
        val spec = SpecModule.parse(planillaAnime)!!
        val html = """
            <html><head><meta property="og:title" content="Dragon Ball Super"></head>
            <body><div class="Description"><p>Sinopsis larga del anime para la ficha.</p></div></body></html>
        """.trimIndent()
        val media = engine.parseDetails(spec, "https://sitio.com/anime/dragon-ball-super", html)
        assertTrue(media.servers.isEmpty())
    }

    private val planilla = """
        {
          "formato": "streamer-modular/2",
          "modulo": { "nombre": "TioAnime", "baseUrl": "https://tioanime.com", "version": 1 },
          "inicio": {
            "peliculas": "/directorio",
            "series": "/directorio",
            "tarjeta": "article",
            "titulo": "h3",
            "poster": "img"
          },
          "buscador": { "ruta": "/directorio?q={q}", "tarjeta": "article" },
          "ficha": {
            "sinopsis": ".sinopsis, .Description p",
            "generos": ".generos a",
            "portada": ".poster img"
          },
          "temporadas": { "bloque": "NO_APLICA" },
          "capitulos": {
            "tipo": "javascript",
            "variable": "var episodes =",
            "urlPatron": "/ver/{slug}-{n}",
            "endpoint": "",
            "enlace": ""
          },
          "servidores": {
            "tipo": "javascript",
            "variable": "var videos =",
            "endpoint": "",
            "selector": ""
          },
          "resolvers": [
            {
              "nombre": "YourUpload",
              "coincide": "yourupload.com",
              "selector": "video source, video",
              "patron": "file\\s*:\\s*[\"']([^\"']+)[\"']",
              "atributo": "src"
            },
            { "nombre": "Okru", "coincide": "ok.ru", "selector": "", "patron": "videoSrc\\s*=\\s*[\"']([^\"']+)[\"']", "atributo": "" }
          ]
        }
    """.trimIndent()

    private fun spec(): SpecModule = requireNotNull(SpecModule.parse(planilla))

    @Test
    fun `la planilla del ejemplo es valida`() {
        assertNull(SpecModule.validate(planilla))
        val parsed = spec()
        assertEquals("TioAnime", parsed.nombre)
        assertEquals("https://tioanime.com", parsed.baseUrl)
        assertEquals("/directorio", parsed.inicio.peliculas)
        assertEquals(2, parsed.resolvers.size)
        assertEquals("https://tioanime.com/ver/x-1", parsed.absolute("/ver/x-1"))
    }

    @Test
    fun `detecta planillas invalidas`() {
        assertTrue(SpecModule.validate("").isNullOrBlank().not())
        assertTrue(SpecModule.validate("{ no es json }").isNullOrBlank().not())
        assertTrue(SpecModule.validate("""{ "modulo": { "nombre": "X" } }""").isNullOrBlank().not())
        assertNull(SpecModule.parse("""{ "modulo": { "nombre": "X" } }"""))
    }

    @Test
    fun `extrae el catalogo con los selectores de la planilla`() {
        val html = """
            <html><body>
              <section class="directorio">
                <article>
                  <a href="/anime/one-piece">
                    <img data-src="/uploads/op.jpg" />
                    <h3>One Piece</h3>
                  </a>
                </article>
                <article>
                  <a href="/anime/naruto">
                    <img src="https://cdn.ejemplo.com/naruto.jpg" />
                    <h3>Naruto</h3>
                  </a>
                </article>
              </section>
            </body></html>
        """.trimIndent()

        val items = engine.parseCatalog(
            spec(),
            "https://tioanime.com/directorio",
            html,
            MediaType.SERIES
        )

        assertEquals(2, items.size)
        assertEquals("One Piece", items[0].title)
        assertEquals("https://tioanime.com/anime/one-piece", items[0].url)
        assertEquals("https://tioanime.com/uploads/op.jpg", items[0].posterUrl)
        assertEquals(MediaType.SERIES, items[0].type)
        assertEquals("https://cdn.ejemplo.com/naruto.jpg", items[1].posterUrl)
    }

    @Test
    fun `extrae capitulos desde la variable javascript con comas finales y comillas simples`() {
        val html = """
            <html><body>
              <h1>One Piece</h1>
              <script>
                var episodes = [
                  {"number": 1, "slug": "one-piece"},
                  {"number": 2, "slug": "one-piece"},
                ];
              </script>
              <script>var episodes2 = [{'number': 5, 'slug': 'one-piece'}]</script>
            </body></html>
        """.trimIndent()

        val episodes = engine.parseEpisodes(spec(), "https://tioanime.com/anime/one-piece", html)

        assertEquals(2, episodes.size)
        assertEquals(1, episodes[0].episodeNumber)
        assertEquals(2, episodes[1].episodeNumber)
        assertEquals("https://tioanime.com/ver/one-piece-1", episodes[0].url)
        assertEquals("https://tioanime.com/ver/one-piece-2", episodes[1].url)

        val singles = engine.extractJsArray(html, "var episodes2 =")
        assertNotNull(singles)
        assertEquals(1, singles!!.size)
    }

    @Test
    fun `extrae servidores desde la variable javascript`() {
        val html = """
            <html><body>
              <script>
                var videos = [
                  {"server": "YourUpload", "url": "https://yourupload.com/embed/abc"},
                  {"server": "Okru", "url": "https://ok.ru/videoembed/123"}
                ];
              </script>
            </body></html>
        """.trimIndent()

        val servers = engine.parseServers(spec(), "https://tioanime.com/ver/one-piece-1", html)

        assertEquals(2, servers.size)
        assertEquals("YourUpload", servers[0].name)
        assertEquals("https://yourupload.com/embed/abc", servers[0].url)
        assertEquals(StreamType.EMBED, servers[0].streamType)
        assertEquals("https://tioanime.com/ver/one-piece-1", servers[0].headers["Referer"])
        assertEquals("Okru", servers[1].name)
    }

    @Test
    fun `el resolver saca el m3u8 desde el html del embed usando el patron`() {
        val resolver = spec().resolvers.first { it.nombre == "YourUpload" }
        val html = """
            <html><body>
              <video><source src="/placeholder.mp4" /></video>
              <script>
                jwplayer("player").setup({ file: 'https://cdn.yourupload.com/hls/master.m3u8', type: "hls" });
              </script>
            </body></html>
        """.trimIndent()

        val server = engine.resolveEmbed(resolver, "https://yourupload.com/embed/abc", html)

        assertNotNull(server)
        assertEquals("https://cdn.yourupload.com/hls/master.m3u8", server!!.url)
        assertEquals(StreamType.HLS, server.streamType)
        assertEquals("https://yourupload.com/embed/abc", server.headers["Referer"])
        assertTrue(server.isDirectPlayable)
    }

    @Test
    fun `el resolver puede usar selector y atributo`() {
        val resolver = SpecResolver(
            nombre = "Directo",
            coincide = "player.ejemplo.com",
            selector = "video source",
            patron = "",
            atributo = "src"
        )
        val html = """<html><body><video><source src="/media/pelicula.mp4" /></video></body></html>"""

        val server = engine.resolveEmbed(resolver, "https://player.ejemplo.com/e/1", html)

        assertNotNull(server)
        assertEquals("https://player.ejemplo.com/media/pelicula.mp4", server!!.url)
        assertEquals(StreamType.MP4, server.streamType)
    }

    @Test
    fun `coincide solo con los hosts del resolver`() {
        val resolver = spec().resolvers.first { it.nombre == "Okru" }
        assertTrue(resolver.matches("https://ok.ru/videoembed/123"))
        assertTrue(resolver.matches("https://www.ok.ru/videoembed/123"))
        assertTrue(!resolver.matches("https://yourupload.com/embed/abc"))
    }

    @Test
    fun `usa la meta descripcion cuando el selector de sinopsis no coincide`() {
        val html = """
            <html><head>
              <meta property="og:description" content="Un estudiante descubre que puede ver espiritus y decide ayudarles a descansar en paz.">
            </head><body><div class="otra-cosa">texto corto</div></body></html>
        """.trimIndent()

        val media = engine.parseDetails(spec(), "https://tioanime.com/anime/x", html)

        assertNotNull(media.description)
        assertTrue(media.description!!.contains("estudiantes") || media.description!!.contains("estudiante"))
    }

    @Test
    fun `deduce los capitulos de los enlaces ver cuando la planilla no los define`() {
        val sinCapitulos = planilla
            .replace("\"variable\": \"var episodes =\",", "\"variable\": \"NO_APLICA\",")
        val specAuto = requireNotNull(SpecModule.parse(sinCapitulos))

        val html = """
            <html><body>
              <ul class="episodes-list">
                <li><a href="/ver/dandadan-1">1</a></li>
                <li><a href="/ver/dandadan-2">2</a></li>
                <li><a href="/ver/dandadan-3">3</a></li>
              </ul>
              <a href="/directorio">Directorio</a>
            </body></html>
        """.trimIndent()

        val episodes = engine.parseEpisodes(specAuto, "https://tioanime.com/anime/dandadan", html)

        assertEquals(3, episodes.size)
        assertEquals("https://tioanime.com/ver/dandadan-1", episodes[0].url)
        assertEquals(3, episodes[2].episodeNumber)
        assertEquals(1, episodes[0].seasonNumber)
    }

    @Test
    fun `deduce los servidores de iframes y del javascript de la pagina`() {
        val html = """
            <html><body>
              <div class="play">
                <a href="https://yourupload.com/embed/abc123" class="server">YourUpload</a>
                <iframe src="https://filemoon.sx/e/xyz789" allowfullscreen></iframe>
                <script>var sources = [{file: "https://cdn.ejemplo.com/pelicula.mp4"}];</script>
              </div>
            </body></html>
        """.trimIndent()

        val servers = engine.parseServers(spec(), "https://tioanime.com/ver/x-1", html)

        assertTrue(servers.any { it.url.contains("yourupload") })
        assertTrue(servers.any { it.url.contains("filemoon") })
        assertTrue(servers.any { it.url.endsWith("pelicula.mp4") })
    }

    @Test
    fun `lee el total de capitulos del texto cuando no hay lista`() {
        val html = """
            <html><body>
              <h1>Dandadan</h1>
              <p>Serie con 24 episodios disponibles en el sitio para ver en linea.</p>
            </body></html>
        """.trimIndent()

        val media = engine.parseDetails(spec(), "https://tioanime.com/anime/dandadan", html)

        assertEquals(24, media.totalEpisodes)
        assertEquals(MediaType.SERIES, media.type)
    }

    @Test
    fun `lee sinopsis total de capitulos y episodios desde json-ld`() {
        val html = """
            <html><head>
              <script type="application/ld+json">
              {
                "@context": "https://schema.org",
                "@type": "TVSeries",
                "name": "Dandadan",
                "description": "Un chico y una chica se enfrentan a espiritus y aliens en una comedia sobrenatural.",
                "numberOfEpisodes": 12,
                "episode": [
                  { "@type": "TVEpisode", "url": "https://tioanime.com/ver/dandadan-1" },
                  { "@type": "TVEpisode", "url": "https://tioanime.com/ver/dandadan-2" }
                ]
              }
              </script>
            </head><body><h1>Dandadan</h1></body></html>
        """.trimIndent()

        val media = engine.parseDetails(spec(), "https://tioanime.com/anime/dandadan", html)

        assertNotNull(media.description)
        assertTrue(media.description!!.contains("espiritus"))
        assertEquals(12, media.totalEpisodes)
        assertEquals(2, media.episodes.size)
        assertEquals("https://tioanime.com/ver/dandadan-2", media.episodes[1].url)
        assertEquals(2, media.episodes[1].episodeNumber)
    }

    @Test
    fun `extrae temporadas por bloques cuando la planilla las define`() {
        val conTemporadas = """
            {
              "modulo": { "nombre": "Temporadas", "baseUrl": "https://ejemplo.com" },
              "inicio": { "peliculas": "/directorio" },
              "temporadas": { "bloque": ".temporada" },
              "capitulos": { "tipo": "dom", "enlace": "a.ep" }
            }
        """.trimIndent()
        val spec = requireNotNull(SpecModule.parse(conTemporadas))

        val html = """
            <html><body>
              <div class="temporada">
                <h2>Temporada 1</h2>
                <a class="ep" href="/ver/1">Capítulo 1</a>
                <a class="ep" href="/ver/2">Capítulo 2</a>
              </div>
              <div class="temporada">
                <h2>Temporada 2</h2>
                <a class="ep" href="/ver/3">Capítulo 1</a>
              </div>
            </body></html>
        """.trimIndent()

        val episodes = engine.parseEpisodes(spec, "https://ejemplo.com/serie/x", html)

        assertEquals(3, episodes.size)
        assertEquals(1, episodes[0].seasonNumber)
        assertEquals(1, episodes[0].episodeNumber)
        assertEquals(1, episodes[1].seasonNumber)
        assertEquals(2, episodes[1].episodeNumber)
        assertEquals(2, episodes[2].seasonNumber)
        assertEquals(1, episodes[2].episodeNumber)
        assertEquals("https://ejemplo.com/ver/3", episodes[2].url)
    }

    @Test
    fun `parsea la ficha con sinopsis generos y portada`() {
        val html = """
            <html><head><title>One Piece</title></head><body>
              <h1>One Piece</h1>
              <div class="poster"><img src="/uploads/op.jpg" /></div>
              <div class="Description"><p>Un pirata que busca el tesoro mas grande del mundo.</p></div>
              <div class="generos"><a>Acción</a><a>Aventura</a></div>
              <script>var episodes = [{"number": 1, "slug": "one-piece"}];</script>
            </body></html>
        """.trimIndent()

        val media = engine.parseDetails(spec(), "https://tioanime.com/anime/one-piece", html)

        assertEquals("One Piece", media.title)
        assertEquals("https://tioanime.com/uploads/op.jpg", media.posterUrl)
        assertTrue(media.description?.contains("tesoro") == true)
        assertEquals("Acción, Aventura", media.genre)
        assertEquals(MediaType.SERIES, media.type)
        assertEquals(1, media.episodes.size)
    }

    // ---------------------------------------------------------- TioAnime real

    private val planillaTioAnime = """
        {
          "formato": "streamer-modular/2",
          "modulo": { "nombre": "TioAnime", "baseUrl": "https://tioanime.com", "version": 2 },
          "inicio": {
            "peliculas": "/directorio",
            "series": "/directorio",
            "tarjeta": "article.anime",
            "titulo": "h3.title",
            "poster": "img"
          },
          "buscador": { "ruta": "/directorio?q={q}", "tarjeta": "article.anime" },
          "ficha": { "sinopsis": "p.sinopsis", "generos": "p.genres a", "portada": ".thumb img" },
          "capitulos": { "tipo": "javascript", "variable": "var episodes =", "urlPatron": "/ver/{slug}-{n}" },
          "servidores": { "tipo": "javascript", "variable": "var videos =" }
        }
    """.trimIndent()

    private fun planillaTio(): SpecModule = requireNotNull(SpecModule.parse(planillaTioAnime))

    @Test
    fun `tioanime - catalogo con article anime`() {
        val html = """
            <html><body>
              <article class="anime">
                <a href="/anime/demons-crest">
                  <div class="thumb"><figure><img src="/uploads/portadas/4552.jpg" alt="img"></figure></div>
                  <h3 class="title">Demons' Crest</h3>
                </a>
              </article>
              <article class="episode">
                <a href="/ver/otro-anime-3"><h3 class="title">Otro episodio</h3></a>
              </article>
            </body></html>
        """.trimIndent()

        val items = engine.parseCatalog(planillaTio(), "https://tioanime.com/directorio", html, MediaType.SERIES)

        assertEquals(1, items.size)
        assertEquals("Demons' Crest", items[0].title)
        assertEquals("https://tioanime.com/anime/demons-crest", items[0].url)
        assertEquals("https://tioanime.com/uploads/portadas/4552.jpg", items[0].posterUrl)
    }

    @Test
    fun `tioanime - ficha con sinopsis generos y episodios numericos`() {
        val html = """
            <html><body>
              <article class="anime-single">
                <div class="thumb"><figure><img src="/uploads/portadas/4552.jpg" alt="img"></figure></div>
                <h1 class="title">Demons' Crest</h1>
                <p class="genres"><a href="/directorio?genero=accion">Acci&oacute;n</a></p>
                <p class="sinopsis">
                  Yuuma Ashihara, un alumno de sexto de primaria, y su hermana gemela, Sawa, comienzan a jugar Actual Magic.
                </p>
                <ul class="episodes-list list-unstyled"><!-- Results --></ul>
              </article>
              <script>
                var anime_info = ["4552","demons-crest","Demons' Crest","2026-12-25"];
                var episodes = [8,7,6,5,4,3,2,1];
              </script>
            </body></html>
        """.trimIndent()

        val media = engine.parseDetails(planillaTio(), "https://tioanime.com/anime/demons-crest", html)

        assertEquals("Demons' Crest", media.title)
        assertTrue(media.description?.contains("Yuuma Ashihara") == true)
        assertEquals("Acción", media.genre)
        assertEquals(8, media.episodes.size)
        assertEquals(1, media.episodes[0].episodeNumber)
        assertEquals("https://tioanime.com/ver/demons-crest-1", media.episodes[0].url)
        assertEquals("https://tioanime.com/ver/demons-crest-8", media.episodes[7].url)
        assertEquals(8, media.totalEpisodes)
        assertEquals(MediaType.SERIES, media.type)
    }

    @Test
    fun `tioanime - servidores en pares nombre url`() {
        val html = """
            <html><body>
              <div class="play"><ul><li><a href="#">OPCION1</a></li></ul></div>
              <script>
                var videos = [["Mega","https:\/\/mega.nz\/embed\/!abc",0,0],["Voe","https:\/\/voe.sx\/e\/9w2whxjykabd",0,0],["YourUpload","https:\/\/www.yourupload.com\/embed\/GBD5QD1wBpDi",0,0]];
              </script>
            </body></html>
        """.trimIndent()

        val servers = engine.parseServers(planillaTio(), "https://tioanime.com/ver/demons-crest-1", html)

        assertEquals(3, servers.size)
        assertEquals("Mega", servers[0].name)
        assertEquals("https://mega.nz/embed/!abc", servers[0].url)
        assertEquals("Voe", servers[1].name)
        assertEquals("YourUpload", servers[2].name)
        assertTrue(servers.all { it.url.startsWith("https://") })
    }

    @Test
    fun `auto arma los episodios desde el array JS si el sitio declara la ruta`() {
        val specAuto = requireNotNull(
            SpecModule.parse(
                """
                {
                  "modulo": { "nombre": "Auto", "baseUrl": "https://sitio.com" },
                  "inicio": { "peliculas": "/" },
                  "capitulos": { "tipo": "auto" }
                }
                """.trimIndent()
            )
        )
        val html = """
            <html><body>
              <h1>Mi Serie</h1>
              <script>
                var anime_info = ["1","mi-serie","Mi Serie","2026-01-01"];
                var episodes = [3,2,1];
                var rutas = "/ver/";
              </script>
            </body></html>
        """.trimIndent()

        val episodes = engine.parseEpisodes(specAuto, "https://sitio.com/anime/mi-serie", html)

        assertEquals(3, episodes.size)
        assertEquals("https://sitio.com/ver/mi-serie-1", episodes[0].url)
        assertEquals(1, episodes[0].episodeNumber)
        assertEquals("https://sitio.com/ver/mi-serie-3", episodes[2].url)
    }

    @Test
    fun `sin urlPatron el total de capitulos sale del array JS`() {
        val specSinPatron = requireNotNull(
            SpecModule.parse(
                """
                {
                  "modulo": { "nombre": "SinPatron", "baseUrl": "https://sitio.com" },
                  "inicio": { "peliculas": "/" },
                  "capitulos": { "tipo": "javascript", "variable": "var episodes =" }
                }
                """.trimIndent()
            )
        )
        val html = """
            <html><body>
              <h1>Mi Serie</h1>
              <p class="sinopsis">Una historia de prueba con suficiente texto para que el motor la acepte como sinopsis.</p>
              <script>var episodes = [4,3,2,1];</script>
            </body></html>
        """.trimIndent()

        val media = engine.parseDetails(specSinPatron, "https://sitio.com/anime/mi-serie", html)

        assertTrue(media.episodes.isEmpty())
        assertEquals(4, media.totalEpisodes)
    }

    @Test
    fun `el array js con objetos comas finales y llaves se limpia sin regex`() {
        val html = """
            <script>
              var videos = [
                {"nombre": "Mega", "url": "https://mega.nz/embed/abc"},
                {"nombre": "Voe", "url": "https://voe.sx/e/xyz"},
              ]
            </script>
        """.trimIndent()

        val array = engine.extractJsArray(html, "var videos =")

        assertNotNull(array)
        assertEquals(2, array!!.size)
    }

    @Test
    fun `los patrones estaticos del motor compilan`() {
        val html = """
            <script>
              var anime_info = ["1","serie","Serie","2026-01-01"];
              var episodes = [2,1,];
              var videos = [["Mega","https://mega.nz/embed/1",0,0],];
            </script>
            <p class="sinopsis">Sinopsis de prueba suficientemente larga para el motor de planillas.</p>
        """.trimIndent()

        // Si algún patrón usara una llave suelta '}' el motor lanza PatternSyntaxException
        // en Android (ICU) aunque la JVM de los tests lo acepte: aquí se ejercitan todos.
        val spec = planillaTio()
        val url = "https://tioanime.com/anime/serie"
        val detalle = engine.parseDetails(spec, url, html)

        assertNotNull(detalle.description)
        assertEquals(2, detalle.totalEpisodes)
        assertEquals(2, engine.parseEpisodes(spec, url, html).size)
        assertEquals(1, engine.parseServers(spec, url, html).size)
    }

    @Test
    fun `el resolver de netu coincide con todos sus dominios`() {
        val netu = SpecResolver(
            nombre = "Netu",
            coincide = "netu.tv,netu.io,hqq.tv,hqq.ac,waaw.to"
        )

        assertTrue(netu.matches("https://netu.tv/watch_video.php?v=ABC123"))
        assertTrue(netu.matches("https://www.hqq.tv/player/embed_player.php?vid=ABC123"))
        assertTrue(netu.matches("https://waaw.to/watch_video.php?v=ABC123"))
        assertTrue(!netu.matches("https://voe.sx/e/xyz"))
        assertTrue(!netu.matches("https://yourupload.com/embed/xyz"))
    }

    @Test
    fun `el resolver de netu saca el m3u8 cuando la pagina lo expone`() {
        val netu = SpecResolver(
            nombre = "Netu",
            coincide = "netu.tv,hqq.tv",
            patron = """(?:file|src)\s*:\s*["'](https?://[^"']+\.(?:m3u8|mp4)[^"']*)["']"""
        )
        val html = """<script>jw.setup({ file: "https://s12.hqq.tv/videos/abc.mp4/index.m3u8" });</script>"""
        val pedido = com.streammodular.app.model.VideoServer(
            name = "Netu",
            url = "https://netu.tv/watch_video.php?v=ABC123",
            streamType = com.streammodular.app.model.StreamType.EMBED
        )

        val resuelto = engine.resolveEmbed(netu, pedido.url, html)

        assertNotNull(resuelto)
        assertEquals("https://s12.hqq.tv/videos/abc.mp4/index.m3u8", resuelto!!.url)
    }

    @Test
    fun `los servidores en hexadecimal del capitulo se decodifican`() {
        val pagina = "https://vww.animeflv.one/ver/dragon-ball-super-12"
        // 68747470733a2f2f6279736573756b696f722e636f6d2f652f6162633132 = https://bysesukior.com/e/abc12
        val html = """
            <ul class="opt" data-encrypt="37333934">
              <li encrypt="68747470733a2f2f6279736573756b696f722e636f6d2f652f6162633132">FILEMOON 1</li>
              <li data-encrypt="68747470733a2f2f6d697864726f702e61672f652f7a7a7a">MIXDROP</li>
            </ul>
        """.trimIndent()

        val servidores = engine.serversDesdeEncrypt(pagina, html)

        // El id del capítulo (data-encrypt del ul) no es una URL y no debe colarse.
        assertEquals(2, servidores.size)
        assertEquals("https://bysesukior.com/e/abc12", servidores[0].url)
        assertEquals("FILEMOON 1", servidores[0].name)
        assertEquals("https://mixdrop.ag/e/zzz", servidores[1].url)
    }

    @Test
    fun `la plantilla flv se reconoce y la de TioAnime no pide WebView`() {
        val animeflv = SpecModule.parse(
            """
            {"formato":"streamer-modular/2","modulo":{"nombre":"AnimeFLV","baseUrl":"https://vww.animeflv.one"},
             "servidores":{"tipo":"dom","selector":".opt li, [encrypt]"}}
            """.trimIndent()
        )!!
        val tioanime = SpecModule.parse(
            """
            {"formato":"streamer-modular/2","modulo":{"nombre":"TioAnime","baseUrl":"https://tioanime.com"},
             "servidores":{"tipo":"javascript","variable":"var videos ="}}
            """.trimIndent()
        )!!

        assertTrue(engine.parecePlantillaFlv(animeflv, "<html><body>hola</body></html>"))
        assertTrue(engine.parecePlantillaFlv(animeflv, ""))
        assertTrue(engine.parecePlantillaFlv(tioanime, """<ul class="opt"><li>FILEMOON</li></ul>"""))
        assertTrue(!engine.parecePlantillaFlv(tioanime, "<html><div class='anime'>TioAnime</div></html>"))
    }

    @Test
    fun `los servidores en objetos JSON salen con cualquier nombre de variable`() {
        val pagina = "https://tioanime.com/ver/dragon-ball-super-2"
        val html = """
            <script>
              var videos = [
                {server: "Okru", url: "https://ok.ru/videoembed/123456"},
                {"server": "Streamtape", "url": "https://streamtape.com/e/AbCdEf"},
                {server: "filemoon", code: "xyz789"}
              ];
            </script>
        """.trimIndent()

        val servidores = engine.serversDesdeObjetosJson(pagina, html)

        assertEquals(3, servidores.size)
        assertEquals("https://ok.ru/videoembed/123456", servidores[0].url)
        assertEquals("Okru", servidores[0].name)
        assertEquals("https://streamtape.com/e/AbCdEf", servidores[1].url)
        assertEquals("https://filemoon.sx/e/xyz789", servidores[2].url)
    }

    @Test
    fun `los servidores publicados en base64 se abren solos`() {
        val pagina = "https://sitio.com/serie/1/"
        val html = """
            <script>
              var servers = [
                {"remote":"aHR0cHM6Ly9tZWRpYWZpcmUuY29tL2ZpbGUveWFsemljbDZ5c3E3eG1iLwo=","slug":"a","server":"Mediafire","lang":3},
                {"remote":"aHR0cHM6Ly92b2Uuc3gvZS85eTNxbnR2dzJmeXY=","slug":"b","server":"VOE","lang":3},
                {"remote":"aHR0cHM6Ly9kLXMuaW8vZS83cXF6YjR5NXdid2w=","slug":"c","server":"Doodstream","lang":3}
              ];
            </script>
        """.trimIndent()
        val spec = SpecModule.parse(
            """
            {"formato":"streamer-modular/2","modulo":{"nombre":"Sitio","baseUrl":"https://sitio.com"},
             "servidores":{"tipo":"javascript","variable":"var servers ="}}
            """.trimIndent()
        )!!

        val abiertos = engine.parseServers(spec, pagina, html)

        assertEquals(3, abiertos.size)
        assertTrue(abiertos.any { it.url == "https://voe.sx/e/9y3qntvw2fyv" })
        assertTrue(abiertos.any { it.url == "https://d-s.io/e/7qqzb4y5wbwl" })
        // Mediafire sólo descarga: no se muestra como botón muerto.
        val limpios = FiltroServidores.limpiar(abiertos)
        assertEquals(2, limpios.size)
        assertFalse(limpios.any { it.url.contains("mediafire") })
    }

    @Test
    fun `el catalogo se deduce cuando la planilla no acierta`() {
        val pagina = "https://sitio.com/buscar?q=na"
        val html = """
            <div class="row mode1">
              <div class="anime__item">
                <a href="/naruto/" title="Naruto">
                  <div class="anime__item__pic set-bg" data-setbg="https://cdn.sitio.com/naruto.jpg">
                    <div class="anime__item__text"><ul><li>Serie</li></ul></div>
                  </div>
                </a>
                <h5><a href="/naruto/">Naruto</a></h5>
              </div>
              <div class="anime__item">
                <a href="/bleach/" title="Bleach">
                  <div class="anime__item__pic set-bg" data-setbg="https://cdn.sitio.com/bleach.jpg"></div>
                </a>
                <h5><a href="/bleach/">Bleach</a></h5>
              </div>
              <nav><a href="/genero/accion/">Accion</a></nav>
            </div>
        """.trimIndent()
        val spec = SpecModule.parse(
            """
            {"formato":"streamer-modular/2","modulo":{"nombre":"Sitio","baseUrl":"https://sitio.com"},
             "inicio":{"series":"/directorio","tarjeta":".no-existe","titulo":".no-existe","poster":"img"}}
            """.trimIndent()
        )!!

        val items = engine.parseCatalog(spec, pagina, html, MediaType.SERIES)

        assertEquals(2, items.size)
        assertEquals("Naruto", items[0].title)
        assertEquals("https://sitio.com/naruto/", items[0].url)
        assertEquals("https://cdn.sitio.com/naruto.jpg", items[0].posterUrl)
        // Los enlaces de géneros no son fichas.
        assertFalse(items.any { it.url.contains("/genero/") })
    }

    @Test
    fun `la busqueda que contesta en json se lee igual`() {
        val cuerpo = """
            [{"title":"Naruto","url":"/naruto/","image":"https://cdn.sitio.com/naruto.jpg"},
             {"name":"Bleach","link":"https://sitio.com/bleach/"}]
        """.trimIndent()

        val items = engine.itemsDesdeJson(cuerpo, "https://sitio.com/buscar?q=na", MediaType.SERIES)

        assertEquals(2, items.size)
        assertEquals("https://sitio.com/naruto/", items[0].url)
        assertEquals("https://sitio.com/bleach/", items[1].url)
    }

    @Test
    fun `un endpoint paginado con token se reconoce como tal`() {
        val spec = SpecModule.parse(
            """
            {"formato":"streamer-modular/2","modulo":{"nombre":"Sitio","baseUrl":"https://sitio.com"},
             "capitulos":{"tipo":"endpoint","metodo":"post","token":"meta[name=csrf-token]",
                          "identificador":"#guardar","endpoint":"https://sitio.com/ajax/episodes/{id}/{pagina}",
                          "total":"total","lista":"data","porPagina":16,"urlPatron":"{slug}/{n}/"}}
            """.trimIndent()
        )!!

        assertTrue(spec.capitulos.paginado)
        assertTrue(spec.capitulos.usaPost)
        assertEquals(16, spec.capitulos.porPagina)
        // Una planilla sin esas claves sigue comportándose como antes.
        val clasica = SpecModule.parse(
            """{"modulo":{"baseUrl":"https://sitio.com"},"capitulos":{"tipo":"dom","enlace":"a"}}"""
        )!!
        assertFalse(clasica.capitulos.paginado)
        assertFalse(clasica.capitulos.usaPost)
    }

    @Test
    fun `todas las planillas del repositorio son validas`() {
        val carpeta = listOf(java.io.File("../planes"), java.io.File("planes"))
            .firstOrNull { it.isDirectory } ?: return
        val archivos = carpeta.listFiles()
            ?.filter { it.name.endsWith(".json") && !it.name.endsWith(".min.json") }
            ?.filterNot { it.name.startsWith("PLANTILLA") }
            .orEmpty()
        assertTrue("no se encontraron planillas en ${carpeta.absolutePath}", archivos.isNotEmpty())
        for (archivo in archivos) {
            val texto = archivo.readText()
            assertNull("planilla invalida: ${archivo.name}", SpecModule.validate(texto))
            assertNotNull("no se pudo leer: ${archivo.name}", SpecModule.parse(texto))
        }
    }
}
