package co.gapfinder.mobile.data.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import co.gapfinder.mobile.HostActivity
import co.gapfinder.mobile.R
import co.gapfinder.mobile.data.local.GapReminderEntity
import java.time.Duration
import java.time.format.DateTimeFormatter

/** Notificación del recordatorio de gap y su canal (Sprint 3, Nicolás Godoy). */
object ReminderNotifier {
    const val CHANNEL_ID = "gap_reminders"

    /** Extras del Intent que abre la app al tocar la notificación. */
    const val EXTRA_CLIENT_ID = "gapReminderClientId"
    const val EXTRA_GAP_ID = "gapReminderGapId"

    private val CLOCK = DateTimeFormatter.ofPattern("H:mm")

    /** Desde Android 8 cada notificación va en un canal que el estudiante puede silenciar en Ajustes. */
    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL_ID, "Gap reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "A reminder when one of your free gaps starts"
        }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    /** Si la app puede mostrar notificaciones (Android 13+ pide el permiso POST_NOTIFICATIONS). */
    fun canNotify(context: Context): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Muestra el recordatorio. Devuelve false si no se pudo (sin permiso o notificaciones apagadas). */
    @SuppressLint("MissingPermission")
    fun show(context: Context, row: GapReminderEntity): Boolean {
        if (!canNotify(context)) return false
        val open = Intent(context, HostActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CLIENT_ID, row.clientId)
            putExtra(EXTRA_GAP_ID, row.gapId)
        }
        val tap = PendingIntent.getActivity(
            context,
            row.gapId,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val minutes = Duration.between(row.gapStart, row.gapEnd).toMinutes()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.brand_mark)
            .setContentTitle("Your free gap is on")
            .setContentText("$minutes min free until ${row.gapEnd.format(CLOCK)} · see who can meet you")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(row.gapId, notification)
            true
        } catch (e: SecurityException) {
            false
        }
    }
}
