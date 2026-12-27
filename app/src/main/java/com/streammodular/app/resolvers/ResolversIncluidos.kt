package com.streammodular.app.resolvers

import com.streammodular.app.model.ResolverConfig

/**
 * Resolvers que vienen con la app.
 *
 * Son predeterminados: no se pueden borrar (sí activar y desactivar) y en cada arranque se
 * refresca su script, así una actualización de la app mejora la extracción sin que el usuario
 * tenga que pegar nada. Los resolvers que agrega el usuario van primero en la lista, por lo
 * que siempre tienen prioridad sobre estos.
 *
 * Cada script corre dentro de un WebView invisible con `fetchText(url, headers)`, recibe
 * `input.url` (el embed), `input.html` (ya descargado) y `input.referer`.
 */
object ResolversIncluidos {

    val todos: List<ResolverConfig> get() = LISTA

    fun porId(id: String): ResolverConfig? = LISTA.firstOrNull { it.id == id }

    // ---------------------------------------------------------------- motor común

    /**
     * Base de todos los scripts: desempaqueta el JavaScript ofuscado del player
     * (P.A.C.K.E.R. / eval), desescapa `\x` y `\u`, y saca de ahí los enlaces de video.
     */
    private const val NUCLEO = """
var NOMBRE = __NOMBRE__;
var UA = 'Mozilla/5.0 (Linux; Android 13; SM-A536B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36';
var referer = input.referer || input.pageUrl || '';
var cabeceras = { 'Referer': referer, 'User-Agent': UA };

function balanceado(texto, inicio) {
  var profundidad = 1, comilla = '';
  for (var i = inicio; i < texto.length; i++) {
    var ch = texto.charAt(i);
    if (comilla) {
      if (ch === '\\') { i++; continue; }
      if (ch === comilla) comilla = '';
      continue;
    }
    if (ch === '"' || ch === "'" || ch === '`') { comilla = ch; continue; }
    if (ch === '(' || ch === '{' || ch === '[') profundidad++;
    else if (ch === ')' || ch === '}' || ch === ']') {
      profundidad--;
      if (profundidad === 0) return texto.slice(inicio, i);
    }
  }
  return '';
}

function desempaquetar(texto) {
  var salidas = [], desde = 0, vueltas = 0, idx, arg, codigo;
  while (vueltas < 12) {
    idx = texto.indexOf('eval(', desde);
    if (idx === -1) break;
    vueltas++;
    desde = idx + 5;
    arg = balanceado(texto, desde);
    if (!arg || arg.indexOf('function') === -1) continue;
    try { codigo = eval('(' + arg + ')'); } catch (e) { codigo = ''; }
    if (typeof codigo === 'string' && codigo.length > 30) salidas.push(codigo);
  }
  return salidas;
}

function desescapes(texto) {
  return texto
    .replace(/\\x([0-9a-fA-F]{2})/g, function (m, h) { return String.fromCharCode(parseInt(h, 16)); })
    .replace(/\\u([0-9a-fA-F]{4})/g, function (m, h) { return String.fromCharCode(parseInt(h, 16)); })
    .replace(/\\\//g, '/');
}

function soloUrls(texto, base) {
  var salida = [], m, u;
  var re = /((?:https?:)?\/\/[^"'\s<>()\\]+?\.(?:m3u8|mp4|webm)[^"'\s<>()\\]*)/gi;
  while ((m = re.exec(texto)) !== null) salida.push(m[1]);
  var re2 = /["'(](\/[^"'\s<>()\\]+?\.(?:m3u8|mp4)[^"'\s<>()\\]*)/gi;
  while ((m = re2.exec(texto)) !== null) salida.push(m[1]);
  return salida.map(function (u) {
    if (u.indexOf('//') === 0) return 'https:' + u;
    if (u.charAt(0) === '/') {
      try { return new URL(u, base).href; } catch (e) { return u; }
    }
    return u;
  });
}

function textosDelPlayer(inicial) {
  var textos = [], pendientes = [inicial], vueltas = 0;
  while (pendientes.length && vueltas < 8) {
    var t = pendientes.shift();
    vueltas++;
    if (!t || typeof t !== 'string' || t.length < 20) continue;
    textos.push(t);
    var plano = desescapes(t);
    if (plano !== t) textos.push(plano);
    var hijos = desempaquetar(t);
    if (plano !== t) hijos = hijos.concat(desempaquetar(plano));
    hijos.forEach(function (h) { pendientes.push(h); });
  }
  return textos;
}

function basura(url) {
  return /(preview|thumb|poster|sprite|logo|banner|\/ads?\/|blank\.|pixel\.|\.gif|facebook|google|doubleclick)/i.test(url);
}

function ordenar(urls) {
  var vistos = {}, salida = [];
  urls.forEach(function (u) {
    if (!u) return;
    if (u.indexOf('//') === 0) u = 'https:' + u;
    if (basura(u) || vistos[u]) return;
    vistos[u] = 1;
    salida.push(u);
  });
  salida.sort(function (a, b) {
    return (/\.m3u8/i.test(a) ? 0 : 1) - (/\.m3u8/i.test(b) ? 0 : 1);
  });
  return salida;
}

var html = input.html || '';
if (html.length < 400) html = await fetchText(input.url, cabeceras);
var textos = textosDelPlayer(html);
var candidatos = [];
textos.forEach(function (t) { candidatos = candidatos.concat(soloUrls(t, input.url)); });
"""

    /** Cierre común: devuelve hasta 4 enlaces con sus cabeceras. */
    private const val COLA = """
candidatos = ordenar(candidatos);
if (!candidatos.length) {
  var hls = html.match(/https?:\/\/[^"'\s<>]+?\/hls[^"'\s<>]*/i);
  if (hls) candidatos.push(hls[0]);
}
candidatos = ordenar(candidatos);
if (!candidatos.length) return { sources: [] };
return {
  sources: candidatos.slice(0, 4).map(function (u) {
    return { file: u, label: NOMBRE, headers: cabeceras };
  })
};
"""

    /** Algunos hosts publican el mp4 en una variable propia (`MDCore.wurl`). */
    private const val ESPECIAL_MIXDROP = """
var wurl = html.match(/(?:MDCore\.)?(?:wurl|wurl2)\s*[:=]\s*["']([^"']+)["']/);
if (wurl) candidatos.push(wurl[1].charAt(0) === '/' ? 'https:' + wurl[1] : wurl[1]);
var directo = html.match(/["']((?:https?:)?\/\/[^"']+?\.mp4[^"']*)["']/);
if (directo) candidatos.push(directo[1]);
"""

    // ---------------------------------------------------------------- definiciones

    private fun crear(
        id: String,
        nombre: String,
        hosts: List<String>,
        especial: String = ""
    ): ResolverConfig {
        val script = buildString {
            append(NUCLEO.replace("__NOMBRE__", "'" + nombre.replace("'", "") + "'"))
            if (especial.isNotBlank()) append(especial)
            append(COLA)
        }
        return ResolverConfig(
            id = "incl_$id",
            name = "$nombre (incluido)",
            hosts = hosts,
            script = script,
            enabled = true,
            isBuiltIn = true
        )
    }

    private val LISTA: List<ResolverConfig> = listOf(
        crear(
            "mixdrop", "Mixdrop",
            listOf(
                "mixdrop.co", "mixdrop.to", "mixdrop.ag", "mixdrop.sx", "mixdrop.bz",
                "mixdrop.ch", "mixdrop.ps", "mixdrop.club", "mixdrop.net", "mxdrop.to"
            ),
            ESPECIAL_MIXDROP
        ),
        crear(
            "filemoon", "Filemoon",
            listOf(
                "filemoon.sx", "filemoon.to", "filemoon.in", "filemoon.nl", "filemoon.io",
                "filemoon.link", "bysesukior.com"
            )
        ),
        crear(
            "streamwish", "Streamwish",
            listOf(
                "streamwish.to", "streamwish.com", "streamwish.site", "dhcplay.com",
                "awish.pro", "sfastwish.com", "embedwish.com", "wishembed.pro", "strwish.com",
                "playerwish.com", "wishfast.com", "swhoi.com", "mwish.net"
            )
        ),
        crear(
            "vidhide", "Vidhide",
            listOf(
                "vidhide.com", "vidhide.pro", "vidhidevip.com", "vidhidepre.com",
                "vidhideplus.com", "vidhide.fun", "vidhidehub.com", "movearnpre.com",
                "hidein.tv", "callistanise.com", "playerhide.com"
            )
        ),
        crear(
            "filelions", "Filelions",
            listOf(
                "filelions.to", "filelions.com", "filelions.live", "filelions.online",
                "filelions.site", "lionsfile.com", "als4k.com", "dhtpre.com", "ryderjet.com"
            )
        ),
        crear(
            "netu", "Netu / HQQ",
            listOf("netu.tv", "netu.ac", "netu.host", "hqq.tv", "hqq.watch", "waaw.tv")
        ),
        crear(
            "lulustream", "Lulustream",
            listOf("lulustream.com", "luluvdo.com", "lulu.st", "luluvid.com")
        ),
        crear(
            "vidguard", "Vidguard / Listeamed",
            listOf(
                "vidguard.to", "vidguard.com", "vidguard.biz", "vgembed.com",
                "listeamed.net", "vid-guard.com"
            )
        ),
        crear(
            "streamhide", "Streamhide",
            listOf("streamhide.to", "streamhide.com", "guccihide.com", "ahvsh.com", "watchsb.com")
        ),
        crear(
            "vidoza", "Vidoza",
            listOf("vidoza.net", "vidoza.co", "vidoza.org")
        ),
        crear(
            "turbo", "Turbo",
            listOf("turbo.vi", "turboviplay.com", "embturbotv.com", "turbovip.net")
        ),
        crear(
            "waffle", "Waffle",
            listOf("waffle.wtf", "streamwaffle.com", "waffle1.com")
        ),
        crear(
            "sendvid", "Sendvid",
            listOf("sendvid.com")
        ),
        crear(
            "hexload", "Hexload",
            listOf("hexload.com")
        ),
        crear(
            "1cloudfile", "1CloudFile",
            listOf("1cloudfile.com", "1cloudfile.xyz")
        ),
        crear(
            "abyss", "Abyss",
            listOf("abysscdn.com", "abyssplayer.com", "abyss.to")
        ),
        crear(
            "streamhub", "Streamhub",
            listOf("streamhub.to", "streamhub.gg", "streamhub.world")
        ),
        crear(
            "streamvid", "Streamvid",
            listOf("streamvid.net", "streamvid.co")
        ),
        crear(
            "upstream", "Upstream",
            listOf("upstream.to")
        ),
        crear(
            "vidmoly", "Vidmoly",
            listOf("vidmoly.to", "vidmoly.me", "vidmoly.net", "vidmoly.biz")
        ),
    )
}
