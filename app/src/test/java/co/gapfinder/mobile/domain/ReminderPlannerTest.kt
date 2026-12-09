package co.gapfinder.mobile.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Qué gaps tienen recordatorio y a qué hora suena cada uno. */
class ReminderPlannerTest {
    private val now = LocalDateTime.of(2026, 12, 7, 9, 0)

    private fun gap(id: Int, startHour: Int, minutes: Long, dayOffset: Long = 0) = ReminderGap(
        id,
        now.toLocalDate().plusDays(dayOffset).atTime(startHour, 0),
        now.toLocalDate().plusDays(dayOffset).atTime(startHour, 0).plusMinutes(minutes),
    )

    @Test
    fun theReminderSoundsTheOffsetAfterTheGapStarts() {
        val plan = ReminderPlanner.plan(listOf(gap(1, 10, 120)), offsetMinutes = 12, now = now)

        assertEquals(1, plan.size)
        assertEquals(LocalDateTime.of(2026, 12, 7, 10, 12), plan[0].fireAt)
        assertEquals(12, plan[0].offsetMinutes)
    }

    @Test
    fun aGapWhoseReminderAlreadyPassedIsSkipped() {
        val started = ReminderGap(2, now.minusMinutes(30), now.plusMinutes(60))
        assertTrue(ReminderPlanner.plan(listOf(started), offsetMinutes = 5, now = now).isEmpty())
    }

    @Test
    fun inAShortGapTheReminderLeavesTenUsefulMinutes() {
        val plan = ReminderPlanner.plan(listOf(gap(3, 11, 30)), offsetMinutes = 25, now = now)
        assertEquals(20, plan[0].offsetMinutes) // 30 min de gap - 10 útiles
    }

    @Test
    fun onlyTheNextSevenDaysAreScheduledAndInOrder() {
        val gaps = listOf(gap(4, 15, 60, dayOffset = 2), gap(5, 10, 60), gap(6, 10, 60, dayOffset = 8), gap(5, 10, 60))
        val plan = ReminderPlanner.plan(gaps, offsetMinutes = 0, now = now)

        assertEquals(listOf(5, 4), plan.map { it.gapId })
    }
}
