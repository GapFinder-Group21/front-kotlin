package co.gapfinder.mobile.data.reminders

import android.content.Context
import android.content.SharedPreferences

/** Cuándo quiere el estudiante que suene el recordatorio. */
enum class ReminderTiming {
    /** A la hora en que suele abrir la app después de que empieza un gap (BQ 3). */
    Usual,

    /** Apenas empieza el gap. */
    Start,
}

/** Minutos después del inicio del gap y de dónde salen (USER, GLOBAL o DEFAULT, como los manda el backend). */
data class ReminderOffset(val minutes: Int, val source: String, val savedAtMillis: Long)

/**
 * Estrategia: local storage (Sprint 3, Nicolás Godoy). Ajustes de los recordatorios en SharedPreferences:
 * son pocos valores sueltos (switch, horario y la última hora habitual que mandó el backend), no una tabla.
 * Las claves llevan el id del estudiante, así dos cuentas en el mismo teléfono no se mezclan.
 * La última hora habitual guardada es la que se usa sin red.
 */
object ReminderSettings {
    private const val FILE = "gap_reminders"
    private lateinit var prefs: SharedPreferences

    fun attach(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }

    fun enabled(memberId: Int): Boolean = prefs.getBoolean("enabled_$memberId", false)

    fun setEnabled(memberId: Int, value: Boolean) {
        prefs.edit().putBoolean("enabled_$memberId", value).apply()
    }

    fun timing(memberId: Int): ReminderTiming =
        ReminderTiming.entries.firstOrNull { it.name == prefs.getString("timing_$memberId", null) } ?: ReminderTiming.Usual

    fun setTiming(memberId: Int, value: ReminderTiming) {
        prefs.edit().putString("timing_$memberId", value.name).apply()
    }

    /** La última hora habitual que mandó el backend, o null si nunca llegó una. */
    fun savedOffset(memberId: Int): ReminderOffset? {
        if (!prefs.contains("offset_$memberId")) return null
        return ReminderOffset(
            minutes = prefs.getInt("offset_$memberId", 0),
            source = prefs.getString("offset_source_$memberId", null) ?: "DEFAULT",
            savedAtMillis = prefs.getLong("offset_saved_$memberId", 0L),
        )
    }

    fun saveOffset(memberId: Int, offset: ReminderOffset) {
        prefs.edit()
            .putInt("offset_$memberId", offset.minutes)
            .putString("offset_source_$memberId", offset.source)
            .putLong("offset_saved_$memberId", offset.savedAtMillis)
            .apply()
    }
}
