package com.streamer.extractor

import com.streamer.model.*

/** Catálogo de ejemplo para probar el diseño y el reproductor sin configurar una fuente. */
class SampleExtractor : SourceExtractor {
    override val id = "sample"
    override val name = "Ejemplo"

    private val testServers = listOf(
        VideoServer("Servidor 1", "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8", "HLS"),
        VideoServer("Servidor 2", "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8", "HLS"),
        VideoServer("Servidor 3", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4", "MP4")
    )
    private val testServer = testServers.first()

    private fun poster(seed: String) = "https://picsum.photos/seed/$seed/500/700"

    private val movies = listOf(
        MediaItem("m1", "Horizonte final", MediaType.MOVIE, posterUrl = poster("horizonte"),
            year = 2026, rating = 4.8, genres = listOf("Acción"), progress = 0.45f,
            synopsis = "Un equipo cruza un territorio hostil para llegar a la última ciudad segura antes de que caiga la noche."),
        MediaItem("m2", "Ciudad de sombras", MediaType.MOVIE, posterUrl = poster("sombras"),
            year = 2025, rating = 4.8, genres = listOf("Sci-Fi"),
            synopsis = "En una metrópoli que nunca duerme, una detective sigue una señal que no debería existir."),
        MediaItem("m3", "El misterio del tiempo", MediaType.MOVIE, posterUrl = poster("tiempo"),
            year = 2026, rating = 4.9, genres = listOf("Misterio"), progress = 0.62f,
            synopsis = "Cada vez que el reloj marca las 10:24, el día vuelve a empezar. Solo una persona lo recuerda."),
        MediaItem("m4", "Aventura estelar", MediaType.MOVIE, posterUrl = poster("estelar"),
            year = 2026, rating = 4.8, genres = listOf("Aventura"), progress = 0.30f,
            synopsis = "Una tripulación joven acepta una misión imposible entre planetas que nadie ha cartografiado."),
        MediaItem("m5", "Reino de cristal", MediaType.MOVIE, posterUrl = poster("cristal"),
            year = 2024, rating = 4.7, genres = listOf("Fantasía"),
            synopsis = "Dos herederos rivales deben aliarse para salvar un reino que se está quebrando por dentro."),
        MediaItem("m6", "Última señal", MediaType.MOVIE, posterUrl = poster("senal"),
            year = 2025, rating = 4.6, genres = listOf("Suspenso"),
            synopsis = "Una transmisión perdida desde el océano reabre un caso cerrado hace veinte años.")
    )

    private val series = listOf(
        MediaItem("s1", "Crónicas del norte", MediaType.SERIES, posterUrl = poster("norte"),
            year = 2026, rating = 4.9, genres = listOf("Drama"), progress = 0.55f,
            status = "Finalizada", lastSeenEpisode = 4, synopsis = "Tres familias, un puerto helado y secretos que el invierno no logra enterrar."),
        MediaItem("s2", "La academia oculta", MediaType.SERIES, posterUrl = poster("academia"),
            year = 2025, rating = 4.8, genres = listOf("Fantasía"),
            status = "En emisión", synopsis = "Estudiantes con dones peligrosos aprenden a controlarlos lejos de los ojos del mundo."),
        MediaItem("s3", "Distrito 9: Origen", MediaType.SERIES, posterUrl = poster("distrito"),
            year = 2026, rating = 4.7, genres = listOf("Sci-Fi"), progress = 0.20f,
            status = "En emisión", lastSeenEpisode = 2, synopsis = "Antes del distrito hubo un experimento. Esta es la historia de quienes lo empezaron."),
        MediaItem("s4", "Corazones en órbita", MediaType.SERIES, posterUrl = poster("orbita"),
            year = 2024, rating = 4.5, genres = listOf("Romance"),
            synopsis = "Dos ingenieros, una estación espacial y seis meses sin gravedad ni escapatoria."),
        MediaItem("s5", "El archivo perdido", MediaType.SERIES, posterUrl = poster("archivo"),
            year = 2025, rating = 4.8, genres = listOf("Misterio"),
            synopsis = "Cada capítulo abre un expediente que alguien quiso borrar para siempre."),
        MediaItem("s6", "Guardianes del alba", MediaType.SERIES, posterUrl = poster("alba"),
            year = 2026, rating = 4.6, genres = listOf("Acción"), progress = 0.75f,
            status = "Finalizada", lastSeenEpisode = 9, synopsis = "Cuando la ciudad duerme, ellos patrullan la línea entre la luz y lo que acecha fuera.")
    )

    override suspend fun home(config: SourceConfig) = listOf(
        CatalogSection("Películas", movies),
        CatalogSection("Series", series)
    )

    override suspend fun detail(config: SourceConfig, item: MediaItem): MediaDetail =
        if (item.type == MediaType.MOVIE) MediaDetail(item, servers = testServers)
        else MediaDetail(item, seasons = (1..3).map { season ->
            Season(season, episodes = (1..6).map { ep ->
                Episode(
                    id = "${item.id}-s${season}e$ep", number = ep, title = "Capítulo $ep",
                    synopsis = "Sinopsis breve del capítulo $ep de la temporada $season.",
                    durationMinutes = 42, servers = testServers,
                    thumbnailUrl = item.posterUrl
                )
            })
        })

    override suspend fun servers(config: SourceConfig, pageUrl: String) = testServers

    override suspend fun search(config: SourceConfig, query: String): List<MediaItem> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return emptyList()
        return (movies + series).filter {
            it.title.lowercase().contains(q) || it.genres.any { g -> g.lowercase().contains(q) }
        }
    }
}
