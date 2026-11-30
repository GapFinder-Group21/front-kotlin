package co.gapfinder.mobile.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class StudyPlannerTest {
    private val now = LocalDateTime.of(2026, 11, 30, 10, 0)

    private fun period(
        id: String,
        start: LocalDateTime,
        end: LocalDateTime,
        sync: StudySync = StudySync.Synced,
        serverId: Int? = null,
        gapId: Int? = null,
    ) = StudyPeriod(id, serverId, 7, start, end, gapId, sync)

    private fun gap(id: Int, start: LocalDateTime, end: LocalDateTime) = FreeWindow(id, start, end, 7)

    @Test
    fun overlappingPeriodsAreJoined() {
        val plan = StudyPlanner.build(
            listOf(
                period("a", now.minusMinutes(30), now.plusMinutes(30)),
                period("b", now.plusMinutes(30), now.plusMinutes(90)),
                period("c", now.plusHours(3), now.plusHours(4)),
            ),
            emptyList(),
            now,
        )
        assertEquals(2, plan.intervals.size)
        assertEquals(now.plusMinutes(90), plan.activeUntil)
    }

    @Test
    fun endedAndRemovedPeriodsHideNothing() {
        val plan = StudyPlanner.build(
            listOf(
                period("old", now.minusHours(2), now.minusHours(1)),
                period("gone", now.minusMinutes(5), now.plusHours(1), StudySync.Removing),
            ),
            listOf(gap(1, now, now.plusHours(1))),
            now,
        )
        assertNull(plan.activeUntil)
        assertFalse(plan.isHidden(1))
    }

    @Test
    fun gapIsHiddenUntilThePeriodOrTheGapEnds() {
        val plan = StudyPlanner.build(
            listOf(period("a", now, now.plusMinutes(30)), period("b", now.plusHours(5), now.plusHours(9))),
            listOf(
                gap(1, now.minusMinutes(10), now.plusHours(1)),
                gap(2, now.plusHours(2), now.plusHours(3)),
                gap(3, now.plusHours(6), now.plusHours(7)),
            ),
            now,
        )
        assertEquals(now.plusMinutes(30), plan.hiddenUntil[1])
        assertFalse(plan.isHidden(2))
        assertEquals(now.plusHours(7), plan.hiddenUntil[3])
    }

    @Test
    fun mergeKeepsPendingAndRemovingAndDropsDeleted() {
        val pending = period("p", now, now.plusHours(1), StudySync.Pending)
        val removing = period("r", now, now.plusHours(1), StudySync.Removing)
        val deletedElsewhere = period("d", now, now.plusHours(1), StudySync.Synced, serverId = 3)
        val server = listOf(
            period("r", now, now.plusHours(1), serverId = 9),
            period("new", now.plusHours(2), now.plusHours(3), serverId = 10),
        )
        val merged = StudyPlanner.merge(listOf(pending, removing, deletedElsewhere), server, now)
        val byId = merged.associateBy { it.clientId }
        assertEquals(setOf("p", "r", "new"), byId.keys)
        assertEquals(StudySync.Removing, byId.getValue("r").sync)
        assertEquals(9, byId.getValue("r").serverId)
        assertTrue(byId.getValue("new").synced)
    }

    @Test
    fun endIsClampedToTwelveHours() {
        assertEquals(now.plusHours(12), StudyPeriod.clampEnd(now, now.plusHours(20)))
        assertEquals(now.plusHours(2), StudyPeriod.clampEnd(now, now.plusHours(2)))
    }
}
