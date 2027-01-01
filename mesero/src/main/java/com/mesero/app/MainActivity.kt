package com.mesero.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.mesero.app.ui.AppMesero
import com.mesero.app.ui.TemaMesero

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TemaMesero {
                AppMesero()
            }
        }
    }
}
