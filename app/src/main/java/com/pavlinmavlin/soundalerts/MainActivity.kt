package com.pavlinmavlin.soundalerts

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.pavlinmavlin.soundalerts.ui.MainScreen
import com.pavlinmavlin.soundalerts.ui.SoundAlertsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SoundAlertsTheme { MainScreen() }
        }
    }

    override fun onResume() {
        super.onResume()
        MonitorService.ensure(this)
    }
}
