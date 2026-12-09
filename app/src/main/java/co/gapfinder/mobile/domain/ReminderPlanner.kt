package co.gapfinder.mobile.domain

import java.time.Duration
import java.time.LocalDateTime

/** Un gap del estudiante, con lo único que necesita el planificador. */
data class ReminderGap(val id: Int, val start: LocalDateTime, val end: LocalDateTime)

/** Un recordatorio planeado: a qué gap pertenece y a qué hora suena. */
data class PlannedReminder(
    val gapId: Int,
    val gapStart: LocalDateTime,
    val gapEnd: LocalDateTime,
    val fireAt: LocalDateTime,
    /** Minutos después del inicio del gap a los que suena (puede ser menor al pedido si el gap es corto). */
    val offsetMinutes: Int,
)

/**
 * Decide qué gaps tienen recordatorio y a qué hora suena cada uno (Sprint 3, Nicolás Godoy).
 * Es Kotlin puro, así se prueba con JUnit en la JVM (ReminderPlannerTest); GapReminders lo corre en
 * Dispatchers.Default porque recorre todos los gaps de la semana.
 */
object ReminderPlanner {
    /** El recordatorio debe dejar al menos estos minutos del gap para que sirva. */
    const val MIN_USEFUL_MINUTES = 10L

    /** Solo se planean los gaps de los próximos 7 días. */
    const val HORIZON_DAYS = 7L

    /** Tope de recordatorios programados a la vez (uno por gap). */
    const val MAX_REMINDERS = 40

    fun plan(gaps: List<ReminderGap>, offsetMinutes: Int, now: LocalDateTime): List<PlannedReminder> {
        val horizon = now.plusDays(HORIZON_DAYS)
        return gaps
            .distinctBy { it.id }
            .filter { it.start.isBefore(horizon) }
            .mapNotNull { gap -> remind(gap, offsetMinutes, now) }
            .sortedBy { it.fireAt }
            .take(MAX_REMINDERS)
    }

    /** El recordatorio de un gap, o null si ya no sirve (el gap es muy corto o la hora ya pasó). */
    private fun remind(gap: ReminderGap, offsetMinutes: Int, now: LocalDateTime): PlannedReminder? {
        val length = Duration.between(gap.start, gap.end).toMinutes()
        if (length < MIN_USEFUL_MINUTES) return null
        // En un gap corto el recordatorio suena antes, para que siempre queden MIN_USEFUL_MINUTES
        val offset = offsetMinutes.toLong().coerceIn(0L, length - MIN_USEFUL_MINUTES)
        val fireAt = gap.start.plusMinutes(offset)
        if (!fireAt.isAfter(now)) return null
        return PlannedReminder(gap.id, gap.start, gap.end, fireAt, offset.toInt())
    }
}
