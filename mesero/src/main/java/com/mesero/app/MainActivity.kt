package com.mesero.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.mesero.app.datos.Bitacora
import com.mesero.app.ui.AppMesero
import com.mesero.app.ui.TemaMesero

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Si algo se rompe, queda anotado para poder verlo al abrir de nuevo.
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, error ->
            Bitacora.anotarFalla(applicationContext, error)
            anterior?.uncaughtException(hilo, error)
        }

        val archivoFalla = Bitacora.archivoDeError(this)
        if (archivoFalla.exists() && archivoFalla.length() > 0) {
            mostrarPantallaDeFalla(this, archivoFalla)
            return
        }

        Bitacora.anotar(this, "Arranca la app")
        runCatching {
            setContent {
                TemaMesero {
                    AppMesero()
                }
            }
        }.onFailure { error ->
            Bitacora.anotarFalla(this, error)
            mostrarPantallaDeFalla(this, Bitacora.archivoDeError(this))
        }
        Bitacora.anotar(this, "Pantalla armada")
    }
}
