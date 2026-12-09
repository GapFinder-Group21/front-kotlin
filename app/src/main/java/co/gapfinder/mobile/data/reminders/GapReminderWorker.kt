package co.gapfinder.mobile.data.reminders

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import co.gapfinder.mobile.data.local.LocalStore
import co.gapfinder.mobile.data.local.ReminderStatus
import co.gapfinder.mobile.foundation.SessionVault
import java.time.LocalDateTime

/**
 * Suena un recordatorio de gap (Sprint 3, Nicolás Godoy). WorkManager lo corre en un hilo de fondo a la hora
 * planeada, aunque la app esté cerrada o el teléfono se haya reiniciado (estrategia: multithreading).
 * Antes de sonar revisa que el recordatorio siga planeado, que el switch siga prendido, que la sesión sea la
 * misma y que el gap no haya terminado.
 */
class GapReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val clientId = inputData.getString(KEY_CLIENT_ID) ?: return Result.success()
        val dao = LocalStore.gapReminders()
        val row = dao.byClientId(clientId) ?: return Result.success()
        if (row.status != ReminderStatus.PLANNED) return Result.success()
        if (SessionVault.memberId() != row.memberId || !ReminderSettings.enabled(row.memberId)) return Result.success()

        val now = LocalDateTime.now()
        if (!now.isBefore(row.gapEnd)) return Result.success()
        // Sin permiso de notificaciones no se muestra y queda planeado (no cuenta como mostrado)
        if (!ReminderNotifier.show(applicationContext, row)) return Result.success()

        val shown = row.copy(status = ReminderStatus.SHOWN, shownAt = now)
        dao.put(shown)
        // BQ 19: se reporta que se mostró (directo o por la cola si no hay red)
        ReminderReports.send(shown)
        return Result.success()
    }

    companion object {
        const val KEY_CLIENT_ID = "clientId"
    }
}
