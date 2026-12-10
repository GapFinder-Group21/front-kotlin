package co.gapfinder.mobile.data

import android.content.Context
import co.gapfinder.mobile.domain.LearnedPace

/**
 * Guarda en el teléfono el ritmo al caminar que la app aprendió de cada estudiante (SharedPreferences, una entrada
 * por cuenta, así dos estudiantes en el mismo teléfono no se mezclan). Se lee al abrir la brújula, aun sin red.
 */
object WalkPaceStore {
    private const val FILE = "gapfinder_walk_pace"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Lo aprendido de [memberId], o el ritmo fijo con 0 recorridos si todavía no se aprendió nada. */
    fun read(context: Context, memberId: Int?): LearnedPace {
        if (memberId == null) return LearnedPace.Initial
        val saved = prefs(context)
        val walks = saved.getInt("walks_$memberId", 0)
        if (walks <= 0) return LearnedPace.Initial
        return LearnedPace(saved.getFloat("pace_$memberId", LearnedPace.Initial.mps.toFloat()).toDouble(), walks)
    }

    fun save(context: Context, memberId: Int, pace: LearnedPace) {
        prefs(context).edit()
            .putFloat("pace_$memberId", pace.mps.toFloat())
            .putInt("walks_$memberId", pace.walks)
            .apply()
    }
}
