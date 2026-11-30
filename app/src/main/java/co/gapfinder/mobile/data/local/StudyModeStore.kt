package co.gapfinder.mobile.data.local

import android.content.Context
import android.content.SharedPreferences
import co.gapfinder.mobile.domain.StudyDuration

/**
 * Study mode duration the user chose last time ("30 min", "1 h" or "until the gap ends"), one per user.
 * It is a single value, so it goes in the app's private SharedPreferences instead of a Room table,
 * and it is cleared on sign out.
 */
object StudyModeStore {
    private const val FILE = "study_mode"

    private lateinit var prefs: SharedPreferences

    fun attach(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }

    fun duration(memberId: Int): StudyDuration =
        StudyDuration.fromMinutes(prefs.getInt(key(memberId), StudyDuration.OneHour.minutes)) ?: StudyDuration.OneHour

    fun saveDuration(memberId: Int, duration: StudyDuration) {
        prefs.edit().putInt(key(memberId), duration.minutes).apply()
    }

    fun wipe() {
        prefs.edit().clear().apply()
    }

    private fun key(memberId: Int) = "$memberId.defaultMinutes"
}
