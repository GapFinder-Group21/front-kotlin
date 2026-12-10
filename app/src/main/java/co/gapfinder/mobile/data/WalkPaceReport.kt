package co.gapfinder.mobile.data

import android.content.Context
import android.util.Log
import co.gapfinder.mobile.data.outbox.Delivery
import co.gapfinder.mobile.data.outbox.Outbox
import co.gapfinder.mobile.data.outbox.toDelivery
import co.gapfinder.mobile.domain.WalkPace
import co.gapfinder.mobile.domain.WalkSession
import co.gapfinder.mobile.foundation.Chrono
import co.gapfinder.mobile.foundation.Connectivity
import co.gapfinder.mobile.foundation.HttpGateway
import co.gapfinder.mobile.foundation.SessionVault
import co.gapfinder.mobile.foundation.jsonOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDateTime
import java.util.UUID

private const val TAG = "WalkPaceReport"

/**
 * Cierra el recorrido de la brújula (Sprint 2, Nicolás Godoy, smart feature + BQ 21): aprende el ritmo del estudiante,
 * lo guarda en el teléfono y reporta el recorrido al backend (PUT /walk-paces/user/{userId}/{clientId}).
 *
 * Eventual connectivity: sin red, o si el envío falla por la red, el reporte va a la cola (Outbox) con la hora del
 * teléfono (occurredAt). El clientId es un UUID por recorrido: si la cola lo manda dos veces, el backend lo guarda una.
 */
object WalkPaceReport {
    // La pantalla ya se cerró cuando se termina de medir: el reporte no puede depender de su scope
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Se llama al salir de la brújula con lo que se midió ([session], null si fue muy corto) y el ritmo que la
     * pantalla mostró ([usedPaceMps]).
     */
    fun finish(context: Context, session: WalkSession?, usedPaceMps: Double) {
        if (session == null) return
        val me = SessionVault.memberIdNow() ?: return

        val learned = WalkPace.learn(WalkPaceStore.read(context, me), session)
        WalkPaceStore.save(context, me, learned)
        Log.d(TAG, "Learned pace ${"%.2f".format(learned.mps)} m/s after ${learned.walks} walks")

        val body = jsonOf(
            "meters" to session.meters,
            "seconds" to session.seconds,
            "usedPaceMps" to usedPaceMps,
            "occurredAt" to Chrono.writeMoment(LocalDateTime.now()),
        )
        scope.launch { report(me, UUID.randomUUID().toString(), body) }
    }

    private suspend fun report(me: Int, clientId: String, body: JSONObject) {
        val path = "/walk-paces/user/$me/$clientId"
        if (!Connectivity.isOnline()) {
            Outbox.enqueueRequest("PUT", path, body)
            Log.d(TAG, "Walk queued (offline)")
            return
        }
        val delivery = try {
            HttpGateway.overwrite(path, body).toDelivery()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Delivery.Retry(e.toString())
        }
        when (delivery) {
            Delivery.Sent -> Log.d(TAG, "Walk reported")
            is Delivery.Retry -> Outbox.enqueueRequest("PUT", path, body)
            is Delivery.Rejected -> Log.w(TAG, "Walk rejected: ${delivery.reason}")
        }
    }
}
