package com.streammodular.app

import com.streammodular.app.model.ResolverConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** El resolver se pega como JSON en Configuración: sin campos sueltos. */
class ResolverJsonTest {

    private val netu = """
        {
          "nombre": "Netu",
          "coincide": "netu.tv,netu.io,hqq.tv",
          "selector": "",
          "patron": "(?:file|src)\\s*:\\s*[\"'](https?://[^\"']+\\.(?:m3u8|mp4)[^\"']*)[\"']",
          "atributo": ""
        }
    """.trimIndent()

    @Test
    fun `lee un resolver suelto con regex`() {
        val resolvers = ResolverConfig.parse(netu)

        assertEquals(1, resolvers.size)
        val netuConfig = resolvers.first()
        assertEquals("Netu", netuConfig.name)
        assertEquals(listOf("netu.tv", "netu.io", "hqq.tv"), netuConfig.hosts)
        assertTrue(netuConfig.isPatternResolver)
        assertTrue(netuConfig.patron.contains("""\s"""))
        assertTrue(netuConfig.matches("https://netu.tv/watch_video.php?v=ABC123"))
        assertTrue(netuConfig.matches("https://www.hqq.tv/player/embed_player.php?vid=1"))
        assertTrue(!netuConfig.matches("https://voe.sx/e/xyz"))
    }

    @Test
    fun `lee un array de resolvers y una planilla completa`() {
        val array = ResolverConfig.parse("""[$netu, {"nombre": "Voe", "hosts": ["voe.sx"], "patron": "\"hls\"\\s*:\\s*\"([^\"]+\\.m3u8[^\"]*)\""}]""")
        assertEquals(2, array.size)
        assertEquals("Voe", array[1].name)
        assertEquals(listOf("voe.sx"), array[1].hosts)

        val planilla = ResolverConfig.parse("""{ "formato": "streamer-modular/2", "resolvers": [$netu] }""")
        assertEquals(1, planilla.size)
        assertEquals("Netu", planilla.first().name)
    }

    @Test
    fun `un resolver con script tambien es valido`() {
        val conScript = ResolverConfig.parse(
            """{"nombre":"Custom","coincide":"ejemplo.com","script":"return [{ url: pageUrl }];"}"""
        )

        assertEquals(1, conScript.size)
        assertTrue(!conScript.first().isPatternResolver)
    }

    @Test
    fun `rechaza json sin hosts sin patron o roto`() {
        assertTrue(ResolverConfig.parse("").isEmpty())
        assertTrue(ResolverConfig.parse("no es json").isEmpty())
        assertTrue(ResolverConfig.parse("""{"nombre":"X","patron":"a"}""").isEmpty())
        assertTrue(ResolverConfig.parse("""{"nombre":"X","coincide":"x.com"}""").isEmpty())
    }
}
