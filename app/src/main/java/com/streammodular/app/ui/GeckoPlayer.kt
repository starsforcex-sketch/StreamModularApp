package com.streammodular.app.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension

/**
 * Motor de navegador de la app (GeckoView, el de Firefox).
 *
 * Es lo que hace posible reproducir los hostings que no entregan el enlace a una petición
 * normal (Mixdrop, Filemoon, Streamwish, Vidhide…): en lugar de perseguir el `.m3u8`, se
 * ejecuta el reproductor real del sitio **dentro de la app**, sin Chrome y sin ventanas
 * emergentes. Una extensión empaquetada cierra los carteles de publicidad y arranca el video.
 */
object MotorGecko {

    @Volatile
    private var runtime: GeckoRuntime? = null

    @Volatile
    private var extensionLista = false

    /** Un único runtime para toda la app: crear dos rompe el motor. */
    fun runtime(contexto: Context): GeckoRuntime? {
        runtime?.let { existente ->
            instalarLimpieza(existente)
            return existente
        }
        val creado = runCatching {
            GeckoRuntime.create(contexto.applicationContext)
        }.getOrNull() ?: return null
        runtime = creado
        instalarLimpieza(creado)
        return creado
    }

    /** Extensión propia (assets/messaging) con el JS que despeja anuncios y da play. */
    private fun instalarLimpieza(motor: GeckoRuntime) {
        if (extensionLista) return
        extensionLista = true
        runCatching {
            val extension = WebExtension("resource://android/assets/messaging/")
            motor.webExtensionController.install(extension)
        }
    }
}

/**
 * Pantalla que reproduce el player del sitio con el motor de navegador de la app.
 * Ocupa todo el ancho/alto; la barra de arriba es nuestra (título, recargar, cerrar),
 * no la del navegador: el usuario nunca sale de la app.
 */
@Composable
fun GeckoPlayerScreen(
    url: String,
    titulo: String,
    onBack: () -> Unit
) {
    val contexto = LocalContext.current
    var recarga by remember { mutableIntStateOf(0) }
    var cargando by remember { mutableStateOf(true) }
    var sinMotor by remember { mutableStateOf(false) }

    val sesion = remember(url, recarga) {
        runCatching { GeckoSession() }.getOrNull()
    }

    LaunchedEffect(url, recarga, sesion) {
        val motor = MotorGecko.runtime(contexto)
        if (motor == null || sesion == null) {
            sinMotor = true
            cargando = false
            return@LaunchedEffect
        }
        runCatching {
            sesion.open(motor)
            sesion.loadUri(url)
        }.onFailure { sinMotor = true }
    }

    DisposableEffect(sesion) {
        onDispose {
            runCatching {
                sesion?.close()
            }
        }
    }

    // Si el sitio tarda, se avisa en vez de dejar el negro sin explicación.
    LaunchedEffect(url, recarga, cargando) {
        if (cargando) {
            delay(12_000)
            cargando = false
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (sesion != null && !sinMotor) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    GeckoView(ctx).apply {
                        setSession(sesion)
                    }
                }
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color(0xCC0E0B14))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titulo.ifBlank { "Reproductor" },
                    color = Color.White,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Reproductor del sitio dentro de la app",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
            IconButton(onClick = { recarga++ }) {
                Icon(Icons.Default.Refresh, contentDescription = "Recargar", tint = Color.White)
            }
        }

        if (cargando && !sinMotor) {
            CircularProgressIndicator(
                color = AccentPurple,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(38.dp)
            )
        }

        if (sinMotor) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "El motor de navegador no arrancó en este teléfono",
                    color = Color.White,
                    fontSize = 16.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Probá otro servidor: los que tienen enlace directo se ven igual.",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 13.sp
                )
            }
        }
    }
}
