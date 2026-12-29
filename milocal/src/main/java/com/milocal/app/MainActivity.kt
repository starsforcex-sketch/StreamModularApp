package com.milocal.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.milocal.app.ui.AppMilocal
import com.milocal.app.ui.TemaMilocal

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TemaMilocal {
                AppMilocal()
            }
        }
    }
}
