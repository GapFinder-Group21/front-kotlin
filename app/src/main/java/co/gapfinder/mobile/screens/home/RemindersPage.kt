package co.gapfinder.mobile.screens.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import co.gapfinder.mobile.data.local.GapReminderEntity
import co.gapfinder.mobile.data.reminders.GapReminders
import co.gapfinder.mobile.data.reminders.ReminderNotifier
import co.gapfinder.mobile.data.reminders.ReminderOffset
import co.gapfinder.mobile.data.reminders.ReminderSettings
import co.gapfinder.mobile.data.reminders.ReminderTiming
import co.gapfinder.mobile.foundation.SessionVault
import co.gapfinder.mobile.foundation.rememberOnline
import co.gapfinder.mobile.ui.kit.Glyphs
import co.gapfinder.mobile.ui.kit.InkHeader
import co.gapfinder.mobile.ui.kit.OfflineNote
import co.gapfinder.mobile.ui.kit.inkTap
import co.gapfinder.mobile.ui.nav.Toaster
import co.gapfinder.mobile.ui.theme.Palette
import co.gapfinder.mobile.ui.theme.Typo
import co.gapfinder.mobile.ui.theme.fade
import java.time.format.DateTimeFormatter
import java.util.Locale

private val WHEN_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM · H:mm", Locale.ENGLISH)
private val CLOCK = DateTimeFormatter.ofPattern("H:mm", Locale.ENGLISH)

/**
 * "Gap reminders" (Sprint 3, Nicolás Godoy): prender o apagar los recordatorios, elegir cuándo suenan
 * (a la hora habitual o al empezar el gap) y ver los que vienen. Se abre con la campana del horario.
 */
@Composable
fun RemindersPage() {
    val context = LocalContext.current
    val me = remember { SessionVault.memberIdNow() }
    var enabled by remember { mutableStateOf(me != null && ReminderSettings.enabled(me)) }
    var timing by remember { mutableStateOf(me?.let { ReminderSettings.timing(it) } ?: ReminderTiming.Usual) }
    var offset by remember { mutableStateOf(me?.let { GapReminders.knownOffset(it) }) }
    var upcoming by remember { mutableStateOf<List<GapReminderEntity>?>(null) }
    var blocked by remember { mutableStateOf(!ReminderNotifier.canNotify(context)) }
    var tick by remember { mutableIntStateOf(0) }
    val online by rememberOnline()

    // Al abrir, al cambiar un ajuste (tick) o al volver la red: se replanea y se lee el plan guardado en Room
    LaunchedEffect(tick, online) {
        val id = me ?: return@LaunchedEffect
        GapReminders.refresh(force = tick > 0)
        offset = GapReminders.knownOffset(id)
        upcoming = GapReminders.upcoming(id)
        blocked = !ReminderNotifier.canNotify(context)
    }

    fun turn(on: Boolean) {
        val id = me ?: return
        ReminderSettings.setEnabled(id, on)
        enabled = on
        tick++
    }

    // Android 13+ pide permiso para mostrar notificaciones: se pide al prender el switch
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) turn(true) else Toaster.show("Allow notifications for GapFinder to get gap reminders")
    }

    fun onSwitch(on: Boolean) {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (on && needsPermission) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else turn(on)
    }

    fun pick(choice: ReminderTiming) {
        val id = me ?: return
        ReminderSettings.setTiming(id, choice)
        timing = choice
        tick++
    }

    Column(Modifier.fillMaxSize().background(Palette.Fog)) {
        InkHeader(title = "Gap reminders", subtitle = "A nudge when one of your gaps starts")
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(20.dp),
        ) {
            if (!online) {
                OfflineNote("No connection · reminders still ring, they use your saved schedule")
                Spacer(Modifier.height(16.dp))
            }

            SwitchCard(enabled, onSwitch = { onSwitch(it) })
            if (enabled && blocked) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Notifications are off for GapFinder, so the reminders can't ring. Turn them on in Settings.",
                    style = Typo.paragraph(FontWeight.SemiBold).copy(fontSize = 13.sp, color = Palette.Coral),
                )
            }

            Spacer(Modifier.height(24.dp))
            Caption("WHEN")
            Spacer(Modifier.height(10.dp))
            TimingOption(
                selected = timing == ReminderTiming.Usual,
                title = "At your usual time",
                subtitle = usualText(offset),
                active = enabled,
            ) { pick(ReminderTiming.Usual) }
            Spacer(Modifier.height(10.dp))
            TimingOption(
                selected = timing == ReminderTiming.Start,
                title = "When the gap starts",
                subtitle = "Right at the start of each gap",
                active = enabled,
            ) { pick(ReminderTiming.Start) }

            Spacer(Modifier.height(24.dp))
            Caption("COMING UP")
            Spacer(Modifier.height(10.dp))
            val list = upcoming
            when {
                !enabled -> Hint("Turn on the reminders to see when they will ring.")
                list == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                }
                list.isEmpty() -> Hint("No more gaps this week. New gaps are added when your week is generated.")
                else -> list.forEach { row ->
                    ReminderRow(row)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

/** Texto de la hora habitual según de dónde salió (los mismos valores que manda la BQ 3). */
private fun usualText(offset: ReminderOffset?): String {
    val minutes = offset?.minutes ?: GapReminders.DEFAULT_OFFSET_MINUTES
    return when (offset?.source) {
        "USER" -> "$minutes min after the gap starts · learned from when you open GapFinder"
        "GLOBAL" -> "$minutes min after the gap starts · the average of all students, until we learn your habit"
        else -> "$minutes min after the gap starts · default, until we have data"
    }
}

// ============================================================ Piezas de la pantalla

@Composable
private fun SwitchCard(enabled: Boolean, onSwitch: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .background(Palette.White, shape)
            .border(1.5.dp, Palette.Teal.fade(0.3f), shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = Palette.Teal, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Remind me of my gaps", style = Typo.heading(FontWeight.Bold).copy(fontSize = 15.sp, color = Palette.Ink))
            Text(
                "They ring even without connection",
                style = Typo.paragraph().copy(fontSize = 12.sp, color = Palette.Ink.fade(0.5f)),
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onSwitch,
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.Teal),
        )
    }
}

@Composable
private fun TimingOption(selected: Boolean, title: String, subtitle: String, active: Boolean, onTap: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val alpha = if (active) 1f else 0.45f
    Row(
        Modifier
            .fillMaxWidth()
            .background(Palette.White, shape)
            .border(1.5.dp, if (selected) Palette.Sky.fade(alpha) else Palette.Ink.fade(0.12f), shape)
            .inkTap(shape, onTap = if (active) onTap else null)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .border(2.dp, (if (selected) Palette.Sky else Palette.Ink.fade(0.3f)).fade(alpha), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(10.dp).background(Palette.Sky.fade(alpha), CircleShape))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Typo.heading(FontWeight.Bold).copy(fontSize = 14.sp, color = Palette.Ink.fade(alpha)))
            Text(subtitle, style = Typo.paragraph().copy(fontSize = 12.sp, color = Palette.Ink.fade(0.55f * alpha)))
        }
    }
}

@Composable
private fun ReminderRow(row: GapReminderEntity) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .background(Palette.White, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Glyphs.accessTimeRounded, contentDescription = null, tint = Palette.Sky, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(row.fireAt.format(WHEN_FORMAT), style = Typo.heading(FontWeight.Bold).copy(fontSize = 14.sp, color = Palette.Ink))
            Text(
                "Gap ${row.gapStart.format(CLOCK)}–${row.gapEnd.format(CLOCK)}",
                style = Typo.paragraph().copy(fontSize = 12.sp, color = Palette.Ink.fade(0.55f)),
            )
        }
    }
}

@Composable
private fun Caption(text: String) {
    Text(
        text,
        style = Typo.label(FontWeight.Bold).copy(fontSize = 12.sp, color = Palette.Ink.fade(0.5f), letterSpacing = 1.sp),
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = Typo.paragraph().copy(fontSize = 14.sp, color = Palette.Ink.fade(0.5f)))
}
