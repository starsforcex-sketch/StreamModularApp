# Streamer Modular para Android

App Android modular (Kotlin + Jetpack Compose + Media3/ExoPlayer) con:
- Inicio con secciones de películas y series
- Catálogo de películas y de series
- Ficha con sinopsis, año, valoración y géneros
- Temporadas y capítulos para series
- Selector de servidores de video
- Reproductor interno HLS/MP4 (Media3)
- Ajustes para URL base, subdominios y rutas de inicio/películas/series

## Diseño
La interfaz sigue la imagen de `docs/diseno-referencia.jpg`: fondo casi negro,
buscador en píldora, pestañas Películas/Series con subrayado degradado
cian→morado, tarjetas en cuadrícula de 2 columnas con nota ★, género,
título sobre el póster, botón ▶ y barra de progreso, y barra inferior
Inicio · Descargas · Favoritos · Config. Los favoritos se guardan en el
teléfono y el buscador filtra por título.

## Módulos
- `app`: interfaz, navegación y pantallas (Inicio, Películas, Series, Detalle, Reproductor, Ajustes)
- `core-model`: modelos de datos (MediaItem, Season, Episode, VideoServer, SourceConfig)
- `core-extractor`: interfaz `SourceExtractor`, resolvedor de URL/subdominios,
  extractor HTML genérico con selectores configurables y extractor de ejemplo
- `core-player`: reproductor interno reutilizable

## Cómo abrirla
1. Abre esta carpeta en Android Studio (Hedgehog o superior).
2. Deja que Gradle sincronice. Si Android Studio pide generar el wrapper, acepta.
3. Ejecuta el módulo `app` en un teléfono o emulador Android.
Sin configurar nada, carga un catálogo de ejemplo con un video de prueba público
para comprobar el reproductor interno.

## Conectar tu fuente
En Ajustes escribe la URL base de **tu** sitio o de una fuente que tengas
permiso de usar, sus subdominios (separados por comas) y las rutas.
Para una fuente concreta, crea una clase que implemente `SourceExtractor`
en `core-extractor` y ajusta los selectores CSS de `ExtractorSelectors`
a la estructura de esa página: inicio, ficha/sinopsis, temporadas,
capítulos y lista de servidores autorizados.

> Úsala solo con contenido propio o con licencia/permiso. La app no incluye
> catálogos de terceros, no salta DRM, inicios de sesión ni protecciones.
