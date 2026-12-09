package co.gapfinder.mobile.data.outbox

import co.gapfinder.mobile.data.VisibilityRepository
import co.gapfinder.mobile.data.local.VisibilityStore
import co.gapfinder.mobile.foundation.HttpGateway
import co.gapfinder.mobile.foundation.jsonOf
import co.gapfinder.mobile.ui.nav.Toaster
import co.gapfinder.mobile.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Estrategia: eventual connectivity (Sprint 4, Nicolás Godoy). Cambios de visibilidad hechos sin red.
 * La acción de la cola solo lleva el id del estudiante: al mandarla se lee la opción guardada en ese momento,
 * así si el estudiante cambió dos veces sin red solo sale la última (y las demás acciones ya no tienen nada que
 * mandar). El PUT lleva changedAt, y en el backend gana el cambio más reciente.
 */
object VisibilityCouriers {
    const val SYNC = "visibility.sync"

    internal fun registerAll() {
        Outbox.register(SYNC, SyncCourier)
    }

    /** Encola el cambio. La pantalla ya lo guardó en VisibilityStore con pendingSync = true. */
    suspend fun enqueueSync(memberId: Int) {
        Outbox.enqueue(SYNC, jsonOf("memberId" to memberId), memberId = memberId)
    }

    private object SyncCourier : Courier {
        override suspend fun deliver(payload: JSONObject): Delivery {
            val memberId = payload.getInt("memberId")
            val local = VisibilityStore.read(memberId) ?: return Delivery.Sent
            // Ya se mandó (otra acción de la cola o la pantalla con red): no queda nada pendiente
            if (!local.pendingSync || local.changedAt == null) return Delivery.Sent

            val reply = HttpGateway.overwrite(VisibilityRepository.path(memberId), VisibilityRepository.body(local.option, local.changedAt))
            val delivery = reply.toDelivery()
            if (delivery == Delivery.Sent) {
                // Lo que quedó en el backend (gana el cambio más reciente) pasa a ser lo guardado
                val server = VisibilityRepository.decode(reply)
                VisibilityStore.save(memberId, server.copy(pendingSync = false))
                VisibilityRepository.remember(memberId, server)
                tell("Your visibility was updated: ${server.option.title}")
            }
            return delivery
        }

        // Rechazado (valor inválido) o sin más intentos: se deja de mostrar como pendiente
        override suspend fun discarded(payload: JSONObject) {
            val memberId = payload.getInt("memberId")
            VisibilityStore.read(memberId)?.let { VisibilityStore.save(memberId, it.copy(pendingSync = false)) }
            VisibilityRepository.forget(memberId)
            tell("Your visibility change could not be saved. Please try again", failed = true)
        }
    }

    /** Aviso en la app (si está abierta) cuando la cola termina. */
    private suspend fun tell(text: String, failed: Boolean = false) = withContext(Dispatchers.Main) {
        if (failed) Toaster.show(text) else Toaster.show(text, background = Palette.Teal)
    }
}
