package com.mesero.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.mesero.app.datos.Bitacora
import java.io.File

/**
 * Pantalla de emergencia, hecha con vistas comunes (sin Compose): si la app se cerró
 * la vez pasada, al abrir de nuevo muestra el motivo y deja copiarlo.
 */
fun mostrarPantallaDeFalla(actividad: ComponentActivity, archivo: File) {
    val detalle = runCatching { archivo.readText() }.getOrDefault("(sin detalle)")
    val bitacora = Bitacora.leer(actividad)
    val texto = buildString {
        appendLine(detalle.trim())
        if (bitacora.isNotBlank()) {
            appendLine()
            appendLine("--- pasos ---")
            append(bitacora.trim())
        }
    }

    val columna = LinearLayout(actividad).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(48, 72, 48, 48)
    }

    columna.addView(
        TextView(actividad).apply {
            text = "Mesero se cerró la última vez"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
        }
    )
    columna.addView(
        TextView(actividad).apply {
            text = "Este es el motivo. Tocá \"Copiar\" y mandámelo."
            textSize = 13f
            setPadding(0, 12, 0, 20)
        }
    )

    val caja = TextView(actividad).apply {
        text = texto
        textSize = 11f
        typeface = Typeface.MONOSPACE
        setTextIsSelectable(true)
        setPadding(16, 16, 16, 16)
    }
    val scroll = ScrollView(actividad).apply {
        addView(caja)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        )
    }
    columna.addView(scroll)

    val fila = LinearLayout(actividad).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(0, 20, 0, 0)
    }

    fila.addView(
        Button(actividad).apply {
            text = "Copiar"
            setOnClickListener {
                val portapapeles = actividad.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                portapapeles.setPrimaryClip(ClipData.newPlainText("error de Mesero", texto))
                text = "Copiado"
            }
        }
    )
    fila.addView(
        Button(actividad).apply {
            text = "Seguir igual"
            setOnClickListener {
                archivo.delete()
                actividad.recreate()
            }
        }
    )

    columna.addView(fila)

    actividad.setContentView(columna)
}
