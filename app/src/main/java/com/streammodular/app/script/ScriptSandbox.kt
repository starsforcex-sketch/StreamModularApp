package com.streammodular.app.script

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import com.streammodular.app.network.HttpClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject
import com.streammodular.app.util.intentarSeguro

/** Resultado de ejecutar un script de usuario. */
data class ScriptResult(
    val ok: Boolean,
    val payload: JsonElement?,
    val error: String? = null
)

/**
 * Puente Kotlin <-> JavaScript expuesto como `AndroidBridge` dentro de la WebView.
 * Los nombres de los métodos NO deben tocarse: los scripts los llaman directamente.
 */
class ScriptBridge(
    private val onResult: (String) -> Unit,
    private val onFetch: (requestId: String, url: String, headersJson: String) -> Unit
) {
    @JavascriptInterface
    fun __smResult(payload: String) {
        onResult(payload)
    }

    @JavascriptInterface
    fun __smFetch(requestId: String, url: String, headersJson: String) {
        onFetch(requestId, url, headersJson)
    }
}

/**
 * Ejecuta scripts JS del usuario en una WebView headless.
 *
 * Contrato del script: el cuerpo se ejecuta como función `async` con estos parámetros:
 *   input      -> objeto con los datos de entrada (url, html, mode, headers...)
 *   fetchText  -> suspendible: descarga una URL y devuelve el texto (sin problemas de CORS)
 *   fetchJson  -> igual que fetchText pero parsea JSON
 *   fetchHtml  -> alias de fetchText
 *   pageUrl    -> URL de contexto
 *
 * Debe devolver (return) un objeto o array serializable a JSON.
 *
 * Nota: el script se ejecuta con el acceso a red de la app. Solo deben instalarse scripts
 * cuyo origen se conozca.
 */
class ScriptSandbox(
    private val context: Context,
    private val httpClient: HttpClient = HttpClient()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Descarga el HTML de una URL para inyectarlo en `input.html`. Nunca lanza excepción. */
    suspend fun prefetchHtml(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxChars: Int = 1_500_000
    ): String {
        if (url.isBlank()) return ""
        return intentarSeguro {
            httpClient.fetchText(url, headers).body.take(maxChars)
        }.getOrDefault("")
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun run(
        script: String,
        input: JsonObject,
        timeoutMs: Long = 25_000L
    ): ScriptResult = withContext(Dispatchers.Main.immediate) {
        if (script.isBlank()) {
            return@withContext ScriptResult(false, null, "El script está vacío")
        }

        val resultDeferred = CompletableDeferred<String>()
        val pageReady = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var webView: WebView? = null

        try {
            val bridge = ScriptBridge(
                onResult = { payload ->
                    if (!resultDeferred.isCompleted) resultDeferred.complete(payload)
                },
                onFetch = { requestId, requestUrl, headersJson ->
                    scope.launch {
                        val body = intentarSeguro {
                            httpClient.fetchText(requestUrl, parseHeaders(headersJson)).body
                        }.getOrDefault("")
                        val quotedId = JSONObject.quote(requestId)
                        val quotedBody = JSONObject.quote(body)
                        webView?.evaluateJavascript(
                            "window.__smDeliver($quotedId, $quotedBody);",
                            null
                        )
                    }
                }
            )

            val view = WebView(context)
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.settings.allowFileAccess = false
            view.setWebViewClient(object : WebViewClient() {
                override fun onPageFinished(webView: WebView?, url: String?) {
                    if (!pageReady.isCompleted) pageReady.complete(Unit)
                }
            })
            view.addJavascriptInterface(bridge, BRIDGE_NAME)
            webView = view

            view.loadData(BOOTSTRAP_HTML, "text/html", "utf-8")
            withTimeoutOrNull(5_000L) { pageReady.await() }

            view.evaluateJavascript(buildRunnerScript(script, input.toString()), null)

            val raw = withTimeoutOrNull(timeoutMs) { resultDeferred.await() }
                ?: return@withContext ScriptResult(
                    false,
                    null,
                    "Tiempo de espera agotado (${timeoutMs / 1000}s)"
                )

            parseResult(raw)
        } catch (e: Exception) {
            ScriptResult(false, null, e.message ?: "Error al ejecutar el script")
        } finally {
            scope.cancel()
            webView?.let { view ->
                intentarSeguro {
                    view.stopLoading()
                    view.removeJavascriptInterface(BRIDGE_NAME)
                    view.destroy()
                }
            }
        }
    }

    private fun parseResult(raw: String): ScriptResult {
        val element = intentarSeguro { json.parseToJsonElement(raw) }.getOrNull()
            ?: return ScriptResult(false, null, "El script no devolvió JSON válido")
        val obj = element as? JsonObject ?: return ScriptResult(false, element, null)

        val ok = intentarSeguro { obj["ok"]?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: false
        if (ok) {
            return ScriptResult(true, obj["data"], null)
        }
        val message = intentarSeguro { obj["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
        return ScriptResult(false, null, message ?: "El script falló sin mensaje")
    }

    private fun parseHeaders(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val obj = intentarSeguro { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: return emptyMap()
        return obj.mapNotNull { (key, value) ->
            val text = intentarSeguro { value.jsonPrimitive.contentOrNull }.getOrNull()
            if (text.isNullOrBlank()) null else key to text
        }.toMap()
    }

    private fun buildRunnerScript(script: String, inputJson: String): String {
        val quotedScript = JSONObject.quote(script)
        return """(function () {
  var AsyncFunction = Object.getPrototypeOf(async function () {}).constructor;
  var userSource = $quotedScript;
  var input = $inputJson;
  var fn;
  try {
    fn = new AsyncFunction('input', 'fetchText', 'fetchJson', 'fetchHtml', 'pageUrl', 'log', userSource);
  } catch (syntaxError) {
    AndroidBridge.__smResult(JSON.stringify({ ok: false, error: 'Error de sintaxis: ' + syntaxError.message }));
    return;
  }
  var pageUrl = (input && (input.url || input.pageUrl)) || '';
  var log = function () {};
  var fetchJson = function (url, headers) {
    return window.__smFetch(url, headers).then(function (body) { return JSON.parse(body); });
  };
  Promise.resolve()
    .then(function () {
      return fn(input, window.__smFetch, fetchJson, window.__smFetch, pageUrl, log);
    })
    .then(function (out) {
      var payload;
      try {
        payload = JSON.stringify({ ok: true, data: out === undefined ? null : out });
      } catch (e) {
        payload = JSON.stringify({ ok: false, error: 'El script devolvió datos no serializables' });
      }
      AndroidBridge.__smResult(payload);
    })
    .catch(function (e) {
      AndroidBridge.__smResult(
        JSON.stringify({ ok: false, error: String(e && e.message ? e.message : e) })
      );
    });
})();"""
    }

    companion object {
        private const val BRIDGE_NAME = "AndroidBridge"

        private const val BOOTSTRAP_HTML = """<!DOCTYPE html>
<html><head><meta charset="utf-8"></head>
<body>
<script>
window.__smPending = {};
window.__smDeliver = function (id, body) {
  var cb = window.__smPending[id];
  if (cb) {
    delete window.__smPending[id];
    try { cb(body); } catch (e) {}
  }
};
window.__smFetch = function (url, headers) {
  return new Promise(function (resolve, reject) {
    var id = 'r' + Math.random().toString(36).slice(2) + Date.now();
    window.__smPending[id] = function (body) { resolve(body); };
    try {
      AndroidBridge.__smFetch(id, String(url), JSON.stringify(headers || {}));
    } catch (e) {
      delete window.__smPending[id];
      reject(e);
    }
  });
};
</script>
</body></html>"""
    }
}
