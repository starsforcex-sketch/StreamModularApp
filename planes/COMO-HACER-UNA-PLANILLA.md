# Cómo hacer una planilla (streamer-modular/2)

Una planilla describe **cómo leer un sitio**. Se pega en **Configuración → Módulos JSON**.
Sólo puede haber **un módulo activo** a la vez.

## Estructura

```json
{
  "formato": "streamer-modular/2",
  "modulo": { "nombre": "MiSitio", "baseUrl": "https://misitio.com", "version": 1 },
  "inicio":   { "peliculas": "", "series": "/series", "tarjeta": "...", "titulo": "...", "poster": "img" },
  "buscador": { "ruta": "/buscar?q={q}", "tarjeta": "..." },
  "ficha":    { "sinopsis": "...", "generos": "...", "portada": "..." },
  "temporadas": { "bloque": "NO_APLICA" },
  "capitulos":  { "tipo": "dom", "enlace": "a[href*='/ver/']" },
  "servidores": { "tipo": "dom", "selector": "iframe[src], video[src]" },
  "resolvers": []
}
```

## Campos, uno por uno

- `modulo.baseUrl`: dominio del sitio. Si el sitio cambia de espejo, sólo se toca esto.
- `modulo.version`: número. **Súbelo cuando cambies la planilla**: la app actualiza sola
  el módulo cuando trae una versión más alta.
- `inicio.series` / `peliculas`: ruta del listado. Deja una vacía si no aplica.
- `inicio.tarjeta`: selector CSS de cada tarjeta del listado.
- `inicio.titulo`, `inicio.poster`: selectores **dentro** de la tarjeta.
- `buscador.ruta`: ruta de búsqueda; `{q}` se reemplaza por el texto.
- `ficha.sinopsis` / `generos` / `portada`: selectores de la ficha.
- `temporadas.bloque`: `"NO_APLICA"` si el sitio no separa temporadas.
- `capitulos.tipo`:
  - `dom` → los capítulos son enlaces: usa `enlace` (selector CSS).
  - `javascript` → están en una variable: usa `variable` (p. ej. `var eps =`).
  - `endpoint` → están en una API JSON: usa `endpoint`.
- `capitulos.urlPatron`: si el sitio sólo publica números, plantilla de la URL:
  `/ver/{slug}-{n}`. `{slug}` = slug de la ficha, `{n}` = número de capítulo.
- `servidores.tipo`: `dom` (iframes/videos/atributos), `javascript` (variable con la lista)
  o `endpoint` (API JSON).
- `servidores.selector`: selectores de los servidores, p. ej.
  `iframe[src], video[src], [data-server], .opt li`.
- `servidores.variable`: p. ej. `var videos =` (TioAnime y clones).
- `resolvers`: lista de reglas para sacar el video directo de un hosting concreto.

## Resolver

```json
{
  "nombre": "Mixdrop",
  "coincide": "mixdrop.ag,mixdrop.co,mixdrop.to",
  "patron": "wurl\\s*[=:]\\s*[\"']((?://|https?://)[^\"']+)[\"']",
  "selector": "",
  "atributo": ""
}
```

- `coincide`: hosts (separados por coma) que activan la regla.
- `patron`: regex sobre el HTML del embed. El **grupo 1** es la URL del video.
  Se aplica también al JavaScript desempaquetado (`eval(function(p,a,c,k,e,d)…)`).
- `selector` + `atributo`: alternativa al patrón (p. ej. `video` + `src`).

## Atajos que ya trae la app

Antes de mirar `resolvers`, la app intenta:
1. Resolver de planilla.
2. Extractores propios: Voe, Streamtape, Netu, Doodstream, Mixdrop, Okru, Uqload,
   Lulustream, Filemoon/bysesukior, Streamwish/vidhide/dhcplay/movearnpre.
3. MoonGetter (mp4upload, sendvid, hexload, 1cloudfile…).
4. Captura del video real reproduciendo el embed en una WebView oculta.
5. El embed en la WebView interna (siempre dentro de la app).

Por eso una planilla mínima ya sirve: con `inicio`, `capitulos` y `servidores` alcanza.
