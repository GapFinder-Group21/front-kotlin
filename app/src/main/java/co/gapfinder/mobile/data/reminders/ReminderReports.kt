package co.gapfinder.mobile.data.reminders

import android.util.Log
import co.gapfinder.mobile.data.local.GapReminderEntity
import co.gapfinder.mobile.data.local.LocalStore
import co.gapfinder.mobile.data.outbox.Courier
import co.gapfinder.mobile.data.outbox.Delivery
import co.gapfinder.mobile.data.outbox.Outbox
import co.gapfinder.mobile.data.outbox.toDelivery
import co.gapfinder.mobile.foundation.Chrono
import co.gapfinder.mobile.foundation.Connectivity
import co.gapfinder.mobile.foundation.HttpGateway
import co.gapfinder.mobile.foundation.Reply
import co.gapfinder.mobile.foundation.jsonOf
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.io.IOException

private const val TAG = "ReminderReports"

/**
 * Reporta al backend cada recordatorio mostrado y tocado (BQ 19, Sprint 3 de Nicolás Godoy):
 * PUT /gap-reminders/user/{userId}/{clientId} con el recordatorio completo.
 *
 * Estrategia: eventual connectivity. Con red se manda directo; sin red, o si falla por la red, va a la cola
 * (Outbox) con solo el clientId. Cuando la cola lo manda, lee el recordatorio de Room en ese momento: si se tocó
 * mientras esperaba, el mismo envío ya lleva openedAt. Es un PUT idempotente, así que repetirlo no duplica nada.
 */
object ReminderReports {
    const val TYPE = "reminder.report"

    /** Lo llama GapReminders.attach antes de Outbox.attach. */
    internal fun registerCourier() {
        Outbox.register(TYPE, ReportCourier)
    }

    suspend fun send(row: GapReminderEntity) {
        if (row.shownAt == null) return
        if (Connectivity.isOnline()) {
            val delivery = try {
                HttpGateway.overwrite(path(row), body(row)).asReportDelivery()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Delivery.Retry(e.toString())
            }
            when (delivery) {
                Delivery.Sent -> return
                is Delivery.Rejected -> {
                    Log.w(TAG, "Reminder report rejected: ${delivery.reason}")
                    return
                }
                is Delivery.Retry -> Unit
            }
        }
        Outbox.enqueue(TYPE, jsonOf("clientId" to row.clientId), row.memberId)
        Log.d(TAG, "Reminder report queued")
    }

    private fun path(row: GapReminderEntity) = "/gap-reminders/user/${row.memberId}/${row.clientId}"

    // 409: llegaron dos copias del mismo reporte a la vez y el backend ya guardó la otra, o sea que ya está hecho
    private fun Reply.asReportDelivery(): Delivery = if (code == 409) Delivery.Sent else toDelivery()

    private fun body(row: GapReminderEntity): JSONObject = jsonOf(
        "gapStart" to Chrono.writeMoment(row.gapStart),
        "offsetMinutes" to row.offsetMinutes,
        "timing" to row.timing,
        "shownAt" to row.shownAt?.let(Chrono::writeMoment),
        "openedAt" to row.openedAt?.let(Chrono::writeMoment),
    )

    private object ReportCourier : Courier {
        override suspend fun deliver(payload: JSONObject): Delivery {
            // Si ya no está (se cerró sesión y Room se borró) no queda nada que mandar
            val row = LocalStore.gapReminders().byClientId(payload.getString("clientId")) ?: return Delivery.Sent
            if (row.shownAt == null) return Delivery.Sent
            return HttpGateway.overwrite(path(row), body(row)).asReportDelivery()
        }
    }
}
