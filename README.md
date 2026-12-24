# StreamModular

Reproductor y agregador de streaming **modular** para Android: agrega cualquier URL (o tu propio
módulo), escanea la página, detecta catálogo, episodios y servidores de video, y reproduce lo que
encuentre con ExoPlayer o en una WebView interna.

<p align="center">
  <img src="docs/app-icon.png" alt="Icono de StreamModular" width="480">
</p>

## Funcionalidad

La app tiene cuatro pestañas: **Inicio · Favoritos · Vistos · Config.**

- **Inicio**: catálogo que arma la planilla JSON (sección `inicio`) de cada módulo activo, con las
  pestañas Películas/Series. El buscador de arriba filtra en local y el botón **Buscar** consulta el
  sitio real usando el `buscador.ruta` de la planilla.
- **Favoritos**: persistente entre reinicios de la app.
- **Vistos**: historial de lo reproducido (título, temporada, episodio y servidor, con fecha relativa);
  se guarda en el dispositivo y se puede vaciar.
- **Config.**: solo dos bloques.
  - **Módulos JSON**: agregar (pegando la planilla), activar/desactivar y borrar.
  - **Resolvers**: agregar, activar/desactivar y borrar los scripts que convierten embeds en video directo.

Cada ficha muestra póster, sinopsis, géneros, temporadas (selector) y la lista de episodios; dentro de
un episodio aparecen los servidores extraídos del sitio.

### TioAnime: planilla verificada

`planillas/tioanime.json` (y el botón **Ejemplo** en Configuración) está hecha sobre el HTML real del
sitio:

| Parte | Valor |
| --- | --- |
| Inicio | `/directorio`, tarjeta `article.anime`, título `h3.title`, póster `img` |
| Buscador | `/directorio?q={q}` |
| Ficha | sinopsis `p.sinopsis`, géneros `p.genres a`, portada `.thumb img` |
| Capítulos | `var episodes = [8,7,6…]` → URLs con `urlPatron: "/ver/{slug}-{n}"` (slug desde `var anime_info`) |
| Servidores | `var videos = [["Mega","https://…"],["Voe","…"],["YourUpload","…"]]` |

El motor entiende los episodios como números (no solo como objetos con URL) y los servidores en pares
`[nombre, url]`, que es justo lo que publica TioAnime.

### Plantillas incluidas

- `planillas/universal.json` — base mínima en modo automático: solo cambias `modulo.baseUrl` y las rutas
  de `inicio`. En la app se inserta con el botón **Plantilla** del diálogo de módulos.
- La planilla de ejemplo (**Ejemplo**, TioAnime) trae selectores y resolvers listos.

### Diagnóstico de la ficha

Si una ficha sale vacía, debajo del aviso la app muestra una línea técnica como
`HTTP 200 · 84 KB · 120 enlaces · 0 capítulos · 0 servidores · sin sinopsis · sitio.com/anime/x`.
Sirve para saber si el sitio bloquea (403/Cloudflare), si la página se arma con JavaScript o si el
enlace abierto no es la ficha. También hay **Abrir en navegador** para revisar la página real.

### Extracción tolerante (tipo `auto`)

Si en la planilla pones `"capitulos": { "tipo": "auto" }` y `"servidores": { "tipo": "auto" }`, o si los
selectores definidos no coinciden con el sitio, la app deduce la información del propio HTML:

- **Sinopsis**: selector de la planilla → `JSON-LD` (`description`) → selectores habituales
  (`.sinopsis`, `.Description p`, …) → `og:description` / `meta description` → el párrafo más largo.
- **Datos embebidos**: si el sitio es Next.js/Nuxt o publica `application/ld+json`, de ahí salen también
  `numberOfEpisodes`, la lista de episodios y hasta los servidores (`contentUrl`/`embedUrl`).
- **Capítulos**: enlaces que parecen episodios (`/ver/…`, `/episodio…`, `/watch/…`, texto "Episodio N")
  y, si no hay lista, el total que el sitio escribe ("24 episodios").
- **Servidores**: `<iframe>`, `<video>`, atributos `data-video`/`data-src`/`data-player` y URLs de hosts
  conocidos (yourupload, filemoon, ok.ru, streamtape, voe, mega…) dentro del HTML y del JS.
- **Películas**: si la ficha no trae servidores, se sigue el botón "Ver" y se leen en la página de
  reproducción.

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

## Sistema modular: planilla JSON, script de página y resolver

### 0) Planilla JSON de sitio (`ModuleType.SPEC`) — recomendado

Un único JSON describe **cómo leer el sitio completo**: catálogo, buscador, ficha, capítulos,
servidores y sus resolvers. Se agrega desde **Config. → + → tipo `SPEC`** (hay un botón
**Usar ejemplo** con una planilla real). Puedes tener varias planillas y activar/desactivar cada una.

```json
{
  "formato": "streamer-modular/2",
  "modulo": { "nombre": "TioAnime", "baseUrl": "https://tioanime.com", "version": 1 },
  "inicio":   { "peliculas": "/directorio", "series": "/directorio", "tarjeta": "article", "titulo": "h3", "poster": "img" },
  "buscador": { "ruta": "/directorio?q={q}", "tarjeta": "article" },
  "ficha":    { "sinopsis": ".sinopsis, .Description p", "generos": ".generos a", "portada": ".poster img" },
  "temporadas": { "bloque": "NO_APLICA" },
  "capitulos":  { "tipo": "javascript", "variable": "var episodes =", "urlPatron": "/ver/{slug}-{n}", "endpoint": "", "enlace": "" },
  "servidores": { "tipo": "javascript", "variable": "var videos =", "endpoint": "", "selector": "" },
  "resolvers": [
    { "nombre": "YourUpload", "coincide": "yourupload.com", "selector": "video source, video",
      "patron": "file\\s*:\\s*[\"']([^\"']+)[\"']", "atributo": "src" }
  ]
}
```

| Campo | Qué hace |
| --- | --- |
| `inicio.peliculas` / `inicio.series` | rutas del catálogo; `tarjeta`, `titulo`, `poster` son selectores CSS |
| `buscador.ruta` | ruta de búsqueda; `{q}` se sustituye por el texto buscado |
| `ficha.*` | selectores de sinopsis, géneros y portada en la página de detalle |
| `capitulos.tipo` | `javascript` (lee `variable`, p. ej. `var episodes =`), `dom` (`enlace` CSS) o `endpoint` (API JSON) |
| `capitulos.urlPatron` | plantilla de URL del capítulo con `{slug}` y `{n}` |
| `servidores.tipo` | `javascript` (lee `variable`, p. ej. `var videos =`), `dom` (`selector`) o `endpoint` |
| `resolvers[]` | por host (`coincide`): saca el stream directo con `selector`+`atributo` o con la regex `patron` (grupo 1) |

Los arrays de las variables JS se leen tolerando comillas simples, comas finales y claves sin
comillas. Si un resolver no encuentra nada, el servidor se conserva como EMBED (se puede abrir en la
WebView interna).

## Sistema modular: script de página + resolver

La app se compone de dos tipos de módulo que se complementan:

### 1) Módulo "script de página" (`ModuleType.SCRIPT`)

Extrae catálogo, detalle, episodios y servidores de un sitio. El HTML de `input.url` ya viene
descargado, así el script no tiene que pedirlo otra vez.

```js
// input = { mode, url, pageUrl, html, moduleId, moduleName }
// helpers: fetchText(url, headers), fetchJson(url, headers), pageUrl, log
const items = [...input.html.matchAll(/<a class="card" href="([^"]+)">([^<]+)<\/a>/g)]
  .map(m => ({ title: m[2], url: m[1] }));

return {
  title: "Mi catálogo",
  items: items,
  episodes: [],          // [{ title, url, season, episode }]
  servers: []            // [{ name, url, type, quality, headers }]
};
```

### 2) Módulo "resolver" (`ResolverConfig`)

Se registra por **host** y se aplica a los servidores EMBED/desconocidos de ese host. También se
puede lanzar a mano desde el reproductor (botón **Resolver**) cuando un video falla.

```js
// input = { url, serverUrl, pageUrl, referer, html, serverName, serverType }
const m = input.html.match(/file:\s*["']([^"']+\.m3u8[^"']*)["']/i);
if (!m) return [];
return [{ name: "Principal", url: m[1], type: "hls", headers: { Referer: input.referer } }];
```

- Los scripts corren en una **WebView headless**; las peticiones HTTP pasan por el cliente OkHttp
  de la app (`fetchText`), así que no hay problemas de CORS y se conservan las cabeceras.
- Devuelven JSON; el mapeo a `MediaItem` / `Episode` / `VideoServer` es tolerante a nombres de
  campo alternativos (`url`/`file`/`src`/`link`, `title`/`name`, `poster`/`image`/`thumb`...).
- Como los scripts usan la red de la app, instala únicamente scripts de fuentes que conozcas.

## Arquitectura

```
app/src/main/java/com/streammodular/app/
├── MainActivity.kt              # Navegación por pestañas y pantalla de detalle/reproductor
├── model/StreamModels.kt        # MediaItem, Episode, VideoServer, UrlModuleConfig, UrlScanResult
├── network/HttpClient.kt        # OkHttp con User-Agent de navegador móvil
├── provider/
│   ├── StreamProvider.kt        # Interfaz + DynamicUrlProvider + DemoPublicCatalogProvider
│   ├── ScriptedUrlProvider.kt   # Módulo basado en script JS (catálogo/detalle/servidores)
│   └── ProviderManager.kt       # Módulos, resolvers (persistencia) y aplicación por host
├── scanner/
│   ├── UrlScanner.kt            # HTML/JSON-LD/JSON API, catálogo, episodios, subdominios, rutas
│   └── ServerExtractor.kt       # Extractores de servidores + StreamUrlUtils
├── script/
│   ├── ScriptSandbox.kt         # Motor JS (WebView headless + puente HTTP) con timeout
│   └── ScriptMapping.kt         # JSON devuelto por los scripts -> modelos de la app
└── ui/
    ├── StreamViewModel.kt       # Estado (StateFlow) + favoritos persistentes
    ├── Screens.kt               # Inicio, Escáner, Favoritos, Resolvers, Módulos, Detalle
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

Los tests corren sin red ni Android:

- `UrlScannerTest`: detección de streams directos, extracción de `<video>`/scripts/iframes,
  catálogo por CSS, JSON API y banderas de reproducción de `VideoServer`.
- `ScriptMappingTest`: mapeo del JSON devuelto por scripts (servers, catálogo, episodios) y el
  emparejamiento de hosts de los resolvers.

### Iconos

Los iconos se generan por script (requiere Pillow):

```bash
python3 tools/generate_icons.py
```

Genera `mipmap-*` (heredado, redondo y foreground para el adaptive icon) y la vista previa en
`docs/app-icon.png`.

## Limitaciones conocidas / próximos pasos

- Los catálogos se vuelven a escanear en cada recarga, sin caché ni TTL.
- Los scripts del usuario no están aislados (corren con los permisos de red de la app y pueden
  llamar `fetchText` a cualquier URL). No hay firma ni validación de scripts.
- Un favorito solo se lista en **Favoritos** si el ítem sigue apareciendo en el catálogo de un módulo
  activo (se guarda el `id`, no el ítem completo).
- Los módulos y el historial usan solo `SharedPreferences`; no hay importación/exportación de configuración.
- El historial guarda como máximo los últimos 100 registros.
- No hay descargas offline ni Chromecast.

## Aviso legal

La app no incluye ni distribuye contenido: solo procesa URLs que el usuario aporta. Verifica que
tienes derecho a acceder al contenido que agregues y respeta las condiciones de cada sitio.
