package co.gapfinder.mobile.data

import android.util.Log
import co.gapfinder.mobile.data.outbox.Delivery
import co.gapfinder.mobile.data.outbox.Outbox
import co.gapfinder.mobile.data.outbox.toDelivery
import co.gapfinder.mobile.foundation.Chrono
import co.gapfinder.mobile.foundation.Connectivity
import co.gapfinder.mobile.foundation.HttpGateway
import co.gapfinder.mobile.foundation.SessionVault
import co.gapfinder.mobile.foundation.jsonOf
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.time.LocalDateTime

private const val TAG = "AppOpenReporter"

/**
 * Reporta cada vez que el estudiante abre la app (POST /app-sessions/user/{userId}), como ya lo hacía Flutter.
 * Con esas aperturas el backend calcula a qué hora suele abrir la app después de que empieza un gap (BQ 3),
 * y esa es la hora de los recordatorios de gap (Sprint 3, Nicolás Godoy).
 *
 * Eventual connectivity: sin red, o si el envío falla por la red, la apertura va a la cola (Outbox) con la hora
 * del teléfono (openedAt), así cuenta para el momento en que se abrió y no para cuando volvió la conexión.
 */
object AppOpenReporter {
    /** Volver a la app antes de 5 minutos no es otra apertura (por ejemplo, después de aceptar un permiso). */
    private const val MIN_BETWEEN_MS = 5 * 60 * 1000L

    @Volatile
    private var lastReportAt = 0L

    suspend fun report() {
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastReportAt < MIN_BETWEEN_MS) return
        val me = SessionVault.memberId() ?: return
        lastReportAt = nowMs

        val path = "/app-sessions/user/$me"
        val body = jsonOf("openedAt" to Chrono.writeMoment(LocalDateTime.now()))
        if (!Connectivity.isOnline()) {
            Outbox.enqueueRequest("POST", path, body)
            Log.d(TAG, "App opening queued (offline)")
            return
        }
        val delivery = try {
            HttpGateway.send(path, body).toDelivery()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Delivery.Retry(e.toString())
        }
        when (delivery) {
            Delivery.Sent -> Log.d(TAG, "App opening reported")
            is Delivery.Retry -> Outbox.enqueueRequest("POST", path, body)
            is Delivery.Rejected -> Log.w(TAG, "App opening rejected: ${delivery.reason}")
        }
    }
}
