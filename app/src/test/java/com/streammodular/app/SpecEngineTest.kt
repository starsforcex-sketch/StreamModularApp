package com.streammodular.app

import com.streammodular.app.model.MediaType
import com.streammodular.app.model.StreamType
import com.streammodular.app.spec.SpecEngine
import com.streammodular.app.spec.SpecModule
import com.streammodular.app.spec.SpecResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpecEngineTest {

    private val engine = SpecEngine()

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
}
