package com.streammodular.app

import com.streammodular.app.model.MediaType
import com.streammodular.app.model.ResolverConfig
import com.streammodular.app.model.StreamType
import com.streammodular.app.script.ScriptMapping
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptMappingTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `resolver payload with array of objects becomes playable servers`() {
        val payload = json.parseToJsonElement(
            """
            [
              { "name": "HLS 1080", "url": "https://cdn.ejemplo.com/master.m3u8", "type": "hls" },
              { "label": "MP4", "file": "https://cdn.ejemplo.com/video.mp4", "headers": { "Origin": "https://ejemplo.com" } }
            ]
            """.trimIndent()
        )

        val servers = ScriptMapping.servers(payload, "https://ejemplo.com/ver/1")

        assertEquals(2, servers.size)
        assertEquals(StreamType.HLS, servers[0].streamType)
        assertTrue(servers[0].isDirectPlayable)
        assertEquals("https://ejemplo.com/ver/1", servers[0].headers["Referer"])
        assertEquals(StreamType.MP4, servers[1].streamType)
        assertEquals("https://ejemplo.com", servers[1].headers["Origin"])
    }

    @Test
    fun `resolver payload with plain url strings is accepted`() {
        val payload = json.parseToJsonElement(
            """["https://cdn.ejemplo.com/a.m3u8", "https://cdn.ejemplo.com/b.mp4"]"""
        )
        val servers = ScriptMapping.servers(payload, null)
        assertEquals(2, servers.size)
        assertEquals(StreamType.HLS, servers[0].streamType)
        assertEquals(StreamType.MP4, servers[1].streamType)
    }

    @Test
    fun `resolver payload without media extension is treated as embed`() {
        val payload = json.parseToJsonElement(
            """{ "servers": [ { "url": "https://player.ejemplo.com/embed/xyz" } ] }"""
        )
        val servers = ScriptMapping.servers(payload, "https://ejemplo.com")
        assertEquals(1, servers.size)
        assertEquals(StreamType.EMBED, servers[0].streamType)
        assertTrue(servers[0].canPlayInApp)
        assertFalse(servers[0].isDirectPlayable)
    }

    @Test
    fun `page script payload becomes catalog items with resolved urls`() {
        val payload = json.parseToJsonElement(
            """
            {
              "items": [
                {
                  "title": "Serie Modular",
                  "href": "/serie/42",
                  "poster": "/img/42.jpg",
                  "type": "serie",
                  "year": "2024"
                },
                {
                  "name": "Película Abierta",
                  "href": "/peli/7",
                  "type": "movie"
                }
              ]
            }
            """.trimIndent()
        )

        val items = ScriptMapping.catalog(payload, "mod_script", "https://ejemplo.com/")

        assertEquals(2, items.size)
        assertEquals("Serie Modular", items[0].title)
        assertEquals("https://ejemplo.com/serie/42", items[0].url)
        assertEquals("https://ejemplo.com/img/42.jpg", items[0].posterUrl)
        assertEquals(MediaType.SERIES, items[0].type)
        assertEquals("2024", items[0].year)
        assertEquals(MediaType.MOVIE, items[1].type)
        assertEquals("mod_script", items[1].providerId)
    }

    @Test
    fun `page script details become a series with episodes and servers`() {
        val payload = json.parseToJsonElement(
            """
            {
              "title": "Crónicas del Sur",
              "description": "Una historia de exploradores.",
              "poster": "https://ejemplo.com/p.jpg",
              "episodes": [
                {
                  "title": "Capítulo 1",
                  "url": "/ep/1",
                  "season": 2,
                  "episode": 1,
                  "servers": [ { "url": "https://cdn.ejemplo.com/ep1.m3u8" } ]
                },
                { "title": "Capítulo 2", "url": "/ep/2", "season": 2, "episode": 2 }
              ]
            }
            """.trimIndent()
        )

        val media = ScriptMapping.mediaItem(payload, "mod_script", "https://ejemplo.com/serie/1")

        requireNotNull(media)
        assertEquals("Crónicas del Sur", media.title)
        assertEquals(MediaType.SERIES, media.type)
        assertEquals(2, media.episodes.size)
        assertEquals(2, media.episodes[0].seasonNumber)
        assertEquals(1, media.episodes[0].episodeNumber)
        assertEquals(1, media.episodes[0].servers.size)
        assertEquals(StreamType.HLS, media.episodes[0].servers[0].streamType)
        assertEquals(2, media.effectiveEpisodeCount)
    }

    @Test
    fun `payload without recognizable media returns null`() {
        val payload = json.parseToJsonElement("""{ "message": "sin resultados" }""")
        assertNull(ScriptMapping.mediaItem(payload, "mod", "https://ejemplo.com/x"))
        assertTrue(ScriptMapping.servers(payload, null).isEmpty())
        assertTrue(ScriptMapping.catalog(payload, "mod", "https://ejemplo.com").isEmpty())
    }

    @Test
    fun `resolver matches only its configured hosts`() {
        val resolver = ResolverConfig(
            id = "res_1",
            name = "Waaw",
            hosts = listOf("*.waaw.to", "netu.tv"),
            script = "return [];"
        )

        assertTrue(resolver.matches("https://waaw.to/e/abc"))
        assertTrue(resolver.matches("https://www.waaw.to/e/abc"))
        assertTrue(resolver.matches("https://netu.tv/watch_video.php?v=1"))
        assertFalse(resolver.matches("https://otro-sitio.com/v/1"))

        val noHosts = ResolverConfig(id = "res_2", name = "Global", hosts = emptyList(), script = "")
        assertFalse(noHosts.matches("https://waaw.to/e/abc"))
    }
}
