package co.gapfinder.mobile.domain

import co.gapfinder.mobile.foundation.Chrono
import co.gapfinder.mobile.foundation.intOrNull
import co.gapfinder.mobile.foundation.jsonOf
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID

/** How long the study mode lasts when the user turns on "I'm studying now". */
enum class StudyDuration(val minutes: Int, val label: String) {
    ThirtyMinutes(30, "30 min"),
    OneHour(60, "1 h"),

    /** Until the gap the user is in ends (0: the length is the gap, not a number). */
    UntilGapEnds(0, "Until the gap ends");

    companion object {
        fun fromMinutes(minutes: Int?): StudyDuration? = entries.firstOrNull { it.minutes == minutes }
    }
}

/** Where a study period is with respect to the backend. */
enum class StudySync {
    /** Saved on the phone, the POST has not been confirmed yet. */
    Pending,

    /** The backend has it (it gave the id). */
    Synced,

    /** The user removed it; the DELETE has not been confirmed yet. Not shown on screen. */
    Removing,
}

/**
 * A period in which the user is studying (Study Mode, Sprint 4). While it lasts the backend hides
 * the user from the match candidates and from the nearby friends. It is saved by time, not as a flag
 * on the gap, so it still works when the gaps of the week are regenerated.
 */
data class StudyPeriod(
    /** Id made on the phone (UUID): a retried POST is never stored twice by the backend (409). */
    val clientId: String,
    /** Id given by the backend (null until it received the period). */
    val serverId: Int?,
    val memberId: Int,
    val startsAt: LocalDateTime,
    val endsAt: LocalDateTime,
    /** The gap the user chose to hide (informational, the backend never filters by it). */
    val gapId: Int?,
    val sync: StudySync,
) {
    val synced: Boolean get() = sync == StudySync.Synced

    fun isActiveAt(now: LocalDateTime): Boolean = !startsAt.isAfter(now) && endsAt.isAfter(now)

    fun hasEndedAt(now: LocalDateTime): Boolean = !endsAt.isAfter(now)

    /** Body of POST /users/{userId}/study-mode. */
    fun encodeForCreate(): JSONObject = jsonOf(
        "startTime" to wireTime(startsAt),
        "endTime" to wireTime(endsAt),
        "gapId" to gapId,
        "clientId" to clientId,
    )

    companion object {
        /** The longest period the backend accepts. */
        const val MAX_HOURS = 12L

        fun newClientId(): String = UUID.randomUUID().toString()

        /** The end never goes beyond 12 hours after the start (the backend answers 400 otherwise). */
        fun clampEnd(start: LocalDateTime, end: LocalDateTime): LocalDateTime {
            val longest = start.plusHours(MAX_HOURS)
            return if (end.isAfter(longest)) longest else end
        }

        /** The backend reads LocalDateTime: local date and time, no zone and no fractions of a second. */
        fun wireTime(moment: LocalDateTime): String = Chrono.writeMoment(moment.truncatedTo(ChronoUnit.SECONDS))

        /** StudyPeriodDTO: {id, userId, startTime, endTime, gapId, clientId, createdAt}. */
        fun decode(j: JSONObject) = StudyPeriod(
            clientId = j.getString("clientId"),
            serverId = j.intOrNull("id"),
            memberId = j.getInt("userId"),
            startsAt = Chrono.readMoment(j.getString("startTime")),
            endsAt = Chrono.readMoment(j.getString("endTime")),
            gapId = j.intOrNull("gapId"),
            sync = StudySync.Synced,
        )
    }
}

/** A block of study time after joining the periods that overlap or touch. */
data class StudyInterval(val start: LocalDateTime, val end: LocalDateTime)

/** What the study mode screen needs, computed off the main thread by [StudyPlanner.build]. */
data class StudyPlan(
    /** The study time, sorted and without overlaps. */
    val intervals: List<StudyInterval>,
    /** Gaps that stay hidden: gap id → moment until which they stay hidden. */
    val hiddenUntil: Map<Int, LocalDateTime>,
    /** End of the block the user is in right now (null if they are not studying now). */
    val activeUntil: LocalDateTime?,
) {
    fun isHidden(gapId: Int): Boolean = hiddenUntil.containsKey(gapId)

    companion object {
        val Empty = StudyPlan(emptyList(), emptyMap(), null)
    }
}

/** Pure functions of the study mode (no Android, so they are unit tested on the JVM). */
object StudyPlanner {

    /**
     * Same cross as the backend: a gap is hidden while a period that has not ended crosses it, and it stays
     * hidden until that period ends (or the gap does, if it ends first).
     * 1) Sort the periods by start and join the ones that overlap or touch (one sweep, O(n log n)).
     * 2) Walk the gaps sorted by start with a pointer over the joined blocks (two pointers, no nested search).
     */
    fun build(periods: List<StudyPeriod>, gaps: List<FreeWindow>, now: LocalDateTime): StudyPlan {
        val intervals = joinedIntervals(periods, now)
        val activeUntil = intervals.firstOrNull { !it.start.isAfter(now) && it.end.isAfter(now) }?.end

        val upcoming = gaps.filter { it.endsAt.isAfter(now) }.sortedBy { it.startsAt }
        val hidden = HashMap<Int, LocalDateTime>()
        var first = 0 // first block that can still cross the current gap (and every later one)
        for (gap in upcoming) {
            while (first < intervals.size && !intervals[first].end.isAfter(gap.startsAt)) first++
            var until: LocalDateTime? = null
            var i = first
            while (i < intervals.size && intervals[i].start.isBefore(gap.endsAt)) {
                val candidate = if (intervals[i].end.isBefore(gap.endsAt)) intervals[i].end else gap.endsAt
                if (until == null || candidate.isAfter(until)) until = candidate
                i++
            }
            if (until != null) hidden[gap.id] = until
        }
        return StudyPlan(intervals, hidden, activeUntil)
    }

    /** End of the study block the user is in right now (null if they are not studying now). */
    fun activeUntil(periods: List<StudyPeriod>, now: LocalDateTime): LocalDateTime? =
        joinedIntervals(periods, now).firstOrNull { !it.start.isAfter(now) && it.end.isAfter(now) }?.end

    private fun joinedIntervals(periods: List<StudyPeriod>, now: LocalDateTime): List<StudyInterval> {
        val sorted = periods
            .filter { it.sync != StudySync.Removing && it.endsAt.isAfter(now) && it.endsAt.isAfter(it.startsAt) }
            .sortedBy { it.startsAt }
        val out = ArrayList<StudyInterval>(sorted.size)
        for (p in sorted) {
            val last = out.lastOrNull()
            if (last != null && !p.startsAt.isAfter(last.end)) {
                if (p.endsAt.isAfter(last.end)) out[out.size - 1] = StudyInterval(last.start, p.endsAt)
            } else {
                out += StudyInterval(p.startsAt, p.endsAt)
            }
        }
        return out
    }

    /**
     * What stays on the phone after a GET. The backend wins for what it knows, except a period the user
     * already removed here (its DELETE is still pending). A period saved here that the backend does not have
     * yet stays while it waits (Pending). A synced or removed period the backend no longer lists was deleted
     * or ended, so it is dropped.
     */
    fun merge(local: List<StudyPeriod>, server: List<StudyPeriod>, now: LocalDateTime): List<StudyPeriod> {
        val localById = local.associateBy { it.clientId }
        val serverIds = HashSet<String>()
        val out = ArrayList<StudyPeriod>()
        for (period in server) {
            if (period.hasEndedAt(now)) continue
            serverIds += period.clientId
            val mine = localById[period.clientId]
            out += if (mine?.sync == StudySync.Removing) mine.copy(serverId = period.serverId) else period
        }
        for (period in local) {
            if (period.clientId in serverIds || period.hasEndedAt(now)) continue
            if (period.sync == StudySync.Pending) out += period
        }
        return out.sortedBy { it.startsAt }
    }
}
