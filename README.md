# StreamModular

Reproductor y agregador de streaming **modular** para Android: agrega cualquier URL (o tu propio
módulo), escanea la página, detecta catálogo, episodios y servidores de video, y reproduce lo que
encuentre con ExoPlayer o en una WebView interna.

<p align="center">
  <img src="docs/app-icon.png" alt="Icono de StreamModular" width="480">
</p>

## Funcionalidad

- **Inicio**: catálogo agregado de los módulos activos (demo incluido con películas y series libres).
- **Escáner**: pega una URL y obtiene título, póster, sinopsis, episodios y servidores detectados.
- **Favoritos**: persistente entre reinicios de la app.
- **Config. / Módulos**: agrega módulos por URL (escaneo automático HTML, reglas CSS o API JSON),
  activa uno para Inicio, explora subdominios y rutas descubiertas automáticamente.

### Detección de servidores

| Fuente detectada | Extractores |
| --- | --- |
| `<video>` / `<source>` | `HtmlVideoTagExtractor` |
| URLs `.m3u8 / .mpd / .mp4 / .webm` en scripts o JSON embebido | `InlineScriptStreamExtractor` |
| `<iframe>`, `data-embed`, `data-player`… (con salto de 1 nivel al embed) | `IframeServerExtractor` |

### Reproducción

| Tipo | Reproductor |
| --- | --- |
| HLS (`.m3u8`), DASH (`.mpd`), MP4, WebM | ExoPlayer / Media3 |
| `EMBED` (páginas de servidores externos) | WebView interna (con fallback a navegador externo) |

Si un stream falla, el reproductor muestra el código de error de Media3 y ofrece **Reintentar**
sin salir de la pantalla.

## Arquitectura

```
app/src/main/java/com/streammodular/app/
├── MainActivity.kt              # Navegación por pestañas y pantalla de detalle/reproductor
├── model/StreamModels.kt        # MediaItem, Episode, VideoServer, UrlModuleConfig, UrlScanResult
├── network/HttpClient.kt        # OkHttp con User-Agent de navegador móvil
├── provider/
│   ├── StreamProvider.kt        # Interfaz + DynamicUrlProvider + DemoPublicCatalogProvider
│   └── ProviderManager.kt       # Persistencia de módulos (SharedPreferences) y catálogos
├── scanner/
│   ├── UrlScanner.kt            # HTML/JSON-LD/JSON API, catálogo, episodios, subdominios, rutas
│   └── ServerExtractor.kt       # Extractores de servidores + StreamUrlUtils
└── ui/
    ├── StreamViewModel.kt       # Estado (StateFlow) + favoritos persistentes
    ├── Screens.kt               # Inicio, Escáner, Favoritos, Módulos, Detalle
    └── PlayerScreen.kt          # ExoPlayer + WebView para EMBED + errores/reintento
```

## Compilar

Requisitos: **JDK 17**, **Android SDK 35** y **Gradle 8.9+**.

El repositorio no incluye el Gradle Wrapper (`gradlew` / `gradle/wrapper/gradle-wrapper.jar`).
Genéralo una vez con Gradle instalado o abre el proyecto directamente en Android Studio:

```bash
# opción A: generar el wrapper con Gradle local
gradle wrapper --gradle-version 8.9

# opción B: compilar sin wrapper
gradle :app:assembleDebug

# salida
app/build/outputs/apk/debug/app-debug.apk
```

También hay una compilación previa en `apk/StreamModular-debug.apk`.

### Tests

```bash
gradle :app:testDebugUnitTest
```

Los tests de `UrlScannerTest` corren sin red: cubren detección de streams directos, extracción de
`<video>`/scripts/iframes, catálogo por CSS, JSON API, y las banderas de reproducción de
`VideoServer`.

### Iconos

Los iconos se generan por script (requiere Pillow):

```bash
python3 tools/generate_icons.py
```

Genera `mipmap-*` (heredado, redondo y foreground para el adaptive icon) y la vista previa en
`docs/app-icon.png`.

## Limitaciones conocidas / próximos pasos

- Los catálogos se vuelven a escanear en cada recarga, sin caché ni TTL.
- Un favorito solo se lista en **Favoritos** si el ítem sigue apareciendo en el catálogo de un módulo
  activo (se guarda el `id`, no el ítem completo).
- Los módulos usan solo `SharedPreferences`; no hay importación/exportación de configuración.
- No hay descargas offline ni Chromecast.

## Aviso legal

La app no incluye ni distribuye contenido: solo procesa URLs que el usuario aporta. Verifica que
tienes derecho a acceder al contenido que agregues y respeta las condiciones de cada sitio.
