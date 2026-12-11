package com.researchradar.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.researchradar.app.sync.Notifier
import com.researchradar.app.ui.RadarApp
import com.researchradar.app.ui.RadarTheme
import com.researchradar.app.ui.RadarViewModel

class MainActivity : ComponentActivity() {
    private val vm: RadarViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        openFromNotification(intent)
        setContent { RadarTheme { RadarApp(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFromNotification(intent)
    }

    private fun openFromNotification(intent: Intent?) {
        intent?.getStringExtra(Notifier.EXTRA_PAPER_ID)?.let { vm.openById(it) }
    }
}
