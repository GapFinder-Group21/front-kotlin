package co.gapfinder.mobile

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import co.gapfinder.mobile.data.AppOpenReporter
import co.gapfinder.mobile.data.GeoProbe
import co.gapfinder.mobile.data.reminders.GapReminders
import co.gapfinder.mobile.ui.nav.AppStage
import co.gapfinder.mobile.ui.theme.GapFinderTheme
import kotlinx.coroutines.launch

/** Única Activity: aloja toda la UI en Compose. */
class HostActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        GeoProbe.bind(this)
        setContent {
            GapFinderTheme {
                AppStage()
            }
        }
        // La app se abrió tocando un recordatorio de gap (al rotar, savedInstanceState no es null y ya se contó)
        if (savedInstanceState == null) handleReminderTap(intent)
    }

    // Con la app abierta, tocar la notificación llega aquí (launchMode singleTop)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleReminderTap(intent)
    }

    private fun handleReminderTap(intent: Intent?) {
        lifecycleScope.launch { GapReminders.handleTap(intent) }
    }

    // Cada vez que la app vuelve a verse se reporta la apertura (BQ 3) y se reprograman los recordatorios de gap
    // (Sprint 3 de Nicolás Godoy). Va en lifecycleScope: no bloquea el hilo principal (la red va en
    // Dispatchers.IO y el plan en Dispatchers.Default) y se cancela con la Activity
    override fun onStart() {
        super.onStart()
        lifecycleScope.launch {
            AppOpenReporter.report()
            GapReminders.refresh()
        }
    }

    override fun onDestroy() {
        GeoProbe.unbind(this)
        super.onDestroy()
    }
}
