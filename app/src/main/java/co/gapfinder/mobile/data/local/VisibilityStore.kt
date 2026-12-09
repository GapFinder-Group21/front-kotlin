package co.gapfinder.mobile.data.local

import android.content.Context
import android.content.SharedPreferences
import co.gapfinder.mobile.domain.Visibility
import co.gapfinder.mobile.domain.VisibilityState
import java.time.LocalDateTime

/**
 * Estrategia: local storage (Sprint 4, Nicolás Godoy). La visibilidad elegida se guarda en SharedPreferences:
 * son tres valores sueltos por estudiante (opción, cuándo se cambió y si falta mandarla), no una tabla.
 * Se escribe antes de ir a la red, así la pantalla muestra el cambio al instante y, sin red, el cambio no se
 * pierde aunque se cierre la app: la cola (VisibilityCouriers) lo lee de aquí cuando vuelve la conexión.
 */
object VisibilityStore {
    private const val FILE = "visibility"
    private lateinit var prefs: SharedPreferences

    fun attach(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }

    /** Lo guardado del estudiante, o null si nunca se guardó nada en este teléfono. */
    fun read(memberId: Int): VisibilityState? {
        val option = prefs.getString("option_$memberId", null) ?: return null
        return VisibilityState(
            option = Visibility.parse(option),
            changedAt = prefs.getString("changed_$memberId", null)?.let(LocalDateTime::parse),
            pendingSync = prefs.getBoolean("pending_$memberId", false),
        )
    }

    /** Guarda la opción. [pendingSync] = true mientras no la confirme el backend. */
    fun save(memberId: Int, state: VisibilityState) {
        prefs.edit()
            .putString("option_$memberId", state.option.wire)
            .putString("changed_$memberId", state.changedAt?.toString())
            .putBoolean("pending_$memberId", state.pendingSync)
            .apply()
    }
}
