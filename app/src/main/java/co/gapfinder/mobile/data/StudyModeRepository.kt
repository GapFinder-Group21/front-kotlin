package co.gapfinder.mobile.data

import android.util.Log
import co.gapfinder.mobile.data.local.LocalStore
import co.gapfinder.mobile.data.local.StudyModeStore
import co.gapfinder.mobile.data.local.toEntity
import co.gapfinder.mobile.data.local.toPeriod
import co.gapfinder.mobile.data.outbox.Delivery
import co.gapfinder.mobile.data.outbox.Outbox
import co.gapfinder.mobile.data.outbox.toDelivery
import co.gapfinder.mobile.domain.FreeWindow
import co.gapfinder.mobile.domain.StudyDuration
import co.gapfinder.mobile.domain.StudyPeriod
import co.gapfinder.mobile.domain.StudyPlan
import co.gapfinder.mobile.domain.StudyPlanner
import co.gapfinder.mobile.domain.StudySync
import co.gapfinder.mobile.foundation.Chrono
import co.gapfinder.mobile.foundation.Connectivity
import co.gapfinder.mobile.foundation.HttpGateway
import co.gapfinder.mobile.foundation.decodeOffMain
import co.gapfinder.mobile.foundation.intOrNull
import co.gapfinder.mobile.foundation.jsonOf
import co.gapfinder.mobile.foundation.mapNodes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDateTime

private const val TAG = "StudyModeRepository"

/** Result of turning a study period on or off, to tell the user what happened. */
enum class StudyOutcome { Synced, Queued, Rejected }

/**
 * Study Mode (Sprint 4, Kotlin port of the Flutter feature). While a study period lasts the backend
 * hides the user from match candidates and nearby friends.
 *
 * - Local storage: the periods live in Room (study_periods). The phone is the source, so it works offline.
 * - Eventual connectivity: every change is saved first with a sync state (PENDING / REMOVING) and then
 *   [push] reconciles the phone with the backend. Without connection one "study.sync" action goes to the
 *   outbox and is sent by OutboxWorker when the connection comes back. The clientId (UUID) makes a retried
 *   POST idempotent: the backend answers 409 and the period is linked to the id it already has.
 * - Caching: an in-memory snapshot of the visible periods, valid until the nearest period ends
 *   (or 5 minutes), so the Match tab does not read Room every time it wakes up.
 * - Multithreading: the JSON decoding and the study plan (merge of periods + crossing with the gaps)
 *   run on Dispatchers.Default; Room and HTTP on Dispatchers.IO.
 */
object StudyModeRepository {
    /** Outbox action type: reconcile the study periods of the user. */
    const val COURIER = "study.sync"

    private const val EMPTY_CACHE_MINUTES = 5L

    // Only one reconciliation at a time (the screen and the OutboxWorker could push together)
    private val mutex = Mutex()

    // Goes up every time the periods change, so the Match tab and the study screen read them again
    private val version = MutableStateFlow(0)
    val changes: StateFlow<Int> = version.asStateFlow()

    private class Snapshot(val memberId: Int, val periods: List<StudyPeriod>, val validUntil: LocalDateTime)

    @Volatile
    private var memory: Snapshot? = null

    /** Registered once when the app opens, before Outbox.attach flushes old actions. */
    fun registerCourier() {
        Outbox.register(COURIER) { payload -> push(payload.getInt("memberId")) }
    }

    /** GET / POST /users/{userId}/study-mode and DELETE /users/{userId}/study-mode/{id} */
    fun path(memberId: Int) = "/users/$memberId/study-mode"

    // ============================================================ Reading

    /** Periods that have not ended (removed ones excluded), from memory if still valid, otherwise from Room. */
    suspend fun periods(memberId: Int): List<StudyPeriod> {
        val now = Chrono.now()
        memory?.let { if (it.memberId == memberId && now.isBefore(it.validUntil)) return it.periods }
        val saved = withContext(Dispatchers.IO) { LocalStore.studyPeriods().periodsOf(memberId).map { it.toPeriod() } }
        val visible = saved.filter { it.sync != StudySync.Removing && !it.hasEndedAt(now) }.sortedBy { it.startsAt }
        // A period that ends changes the answer, so the snapshot expires at the nearest end
        val fallback = now.plusMinutes(EMPTY_CACHE_MINUTES)
        val nearestEnd = visible.minOfOrNull { it.endsAt }
        memory = Snapshot(memberId, visible, if (nearestEnd != null && nearestEnd.isBefore(fallback)) nearestEnd else fallback)
        return visible
    }

    /** End of the study block the user is in right now (null when not studying). Used by the Match tab. */
    suspend fun activeUntil(memberId: Int): LocalDateTime? =
        StudyPlanner.activeUntil(periods(memberId), Chrono.now())

    /** Builds the plan of the study screen off the main thread (sort + merge + two pointers over the gaps). */
    suspend fun planFor(periods: List<StudyPeriod>, gaps: List<FreeWindow>): StudyPlan =
        withContext(Dispatchers.Default) { StudyPlanner.build(periods, gaps, Chrono.now()) }

    /**
     * Sends what is pending and then brings the periods of the backend (for example, made on another phone).
     * Without connection, or if the backend fails, it returns what the phone has.
     */
    suspend fun refresh(memberId: Int): List<StudyPeriod> {
        if (!Connectivity.isOnline()) return periods(memberId)
        try {
            if (push(memberId) !is Delivery.Retry) {
                val server = fetchServer(memberId)
                if (server != null) {
                    mutex.withLock {
                        withContext(Dispatchers.IO) {
                            val dao = LocalStore.studyPeriods()
                            val local = dao.periodsOf(memberId).map { it.toPeriod() }
                            val merged = withContext(Dispatchers.Default) { StudyPlanner.merge(local, server, Chrono.now()) }
                            dao.replace(memberId, merged.map { it.toEntity() })
                        }
                    }
                    changed()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Could not refresh study periods: $e")
        }
        return periods(memberId)
    }

    // ============================================================ Changes

    /** Saves a new study period on the phone and tries to send it. */
    suspend fun add(memberId: Int, start: LocalDateTime, end: LocalDateTime, gapId: Int?): StudyOutcome {
        val period = StudyPeriod(
            clientId = StudyPeriod.newClientId(),
            serverId = null,
            memberId = memberId,
            startsAt = start,
            endsAt = StudyPeriod.clampEnd(start, end),
            gapId = gapId,
            sync = StudySync.Pending,
        )
        withContext(Dispatchers.IO) { LocalStore.studyPeriods().save(period.toEntity()) }
        changed()
        return sync(memberId, period.clientId)
    }

    /**
     * Marks the period as removed (it disappears from the screen at once) and tries to delete it on the
     * backend. A period that never reached the backend is checked by clientId before deleting, in case the
     * POST arrived but its answer was lost.
     */
    suspend fun remove(memberId: Int, period: StudyPeriod): StudyOutcome {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val dao = LocalStore.studyPeriods()
                val fresh = dao.find(period.clientId) ?: return@withContext
                dao.save(fresh.copy(sync = StudySync.Removing.name))
            }
        }
        changed()
        return sync(memberId, null)
    }

    private suspend fun sync(memberId: Int, clientId: String?): StudyOutcome {
        val delivery = push(memberId)
        if (delivery is Delivery.Retry) {
            Outbox.enqueue(COURIER, jsonOf("memberId" to memberId), memberId = memberId)
            Log.d(TAG, "📥 Study periods queued (${delivery.reason})")
            return StudyOutcome.Queued
        }
        // The new period was refused by the backend (400): push already dropped it from the phone
        if (clientId != null && withContext(Dispatchers.IO) { LocalStore.studyPeriods().find(clientId) } == null) {
            return StudyOutcome.Rejected
        }
        return StudyOutcome.Synced
    }

    /**
     * Reconciles the phone with the backend: POST the PENDING periods, DELETE the REMOVING ones.
     * Stops at the first answer worth retrying (no connection, 401/403/408/429/5xx) so the outbox tries again.
     */
    suspend fun push(memberId: Int): Delivery {
        if (!Connectivity.isOnline()) return Delivery.Retry("offline")
        val delivery = try {
            mutex.withLock { withContext(Dispatchers.IO) { pushLocked(memberId) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Delivery.Retry(e.toString())
        }
        changed()
        Log.d(TAG, "Study periods push → $delivery")
        return delivery
    }

    private suspend fun pushLocked(memberId: Int): Delivery {
        val dao = LocalStore.studyPeriods()
        val now = Chrono.now()
        // The backend list is only asked for when needed (after a 409 or to find the id of a lost POST)
        var listing: List<StudyPeriod>? = null
        suspend fun serverList(): List<StudyPeriod>? = listing ?: fetchServer(memberId)?.also { listing = it }

        for (period in dao.periodsOf(memberId).map { it.toPeriod() }) {
            when (period.sync) {
                StudySync.Synced -> if (period.hasEndedAt(now)) dao.delete(period.clientId)

                StudySync.Pending -> {
                    // A period that already ended hides nothing: it is not sent
                    if (period.hasEndedAt(now)) {
                        dao.delete(period.clientId)
                        continue
                    }
                    val reply = HttpGateway.send(path(memberId), period.encodeForCreate())
                    when (reply.code) {
                        200, 201 -> dao.save(
                            period.copy(serverId = reply.json.intOrNull("id"), sync = StudySync.Synced).toEntity()
                        )

                        // Same clientId already received (a retry after a lost answer): link it to the backend id
                        409 -> {
                            val server = serverList() ?: return Delivery.Retry("GET after 409 failed")
                            val found = server.firstOrNull { it.clientId == period.clientId }
                            if (found != null) dao.save(found.toEntity()) else dao.delete(period.clientId)
                        }

                        else -> when (val d = reply.toDelivery()) {
                            is Delivery.Retry -> return d
                            else -> {
                                Log.w(TAG, "Study period rejected: HTTP ${reply.code} ${reply.text.take(200)}")
                                dao.delete(period.clientId)
                            }
                        }
                    }
                }

                StudySync.Removing -> {
                    val serverId = period.serverId
                        ?: (serverList() ?: return Delivery.Retry("GET before DELETE failed"))
                            .firstOrNull { it.clientId == period.clientId }?.serverId
                    if (serverId != null) {
                        // 204 even if it no longer exists, so it is safe to repeat
                        val d = HttpGateway.erase("${path(memberId)}/$serverId").toDelivery()
                        if (d is Delivery.Retry) return d
                    }
                    dao.delete(period.clientId)
                }
            }
        }
        return Delivery.Sent
    }

    private suspend fun fetchServer(memberId: Int): List<StudyPeriod>? {
        val reply = HttpGateway.fetch(path(memberId))
        if (reply.code != 200) {
            Log.d(TAG, "GET study periods: HTTP ${reply.code}")
            return null
        }
        return decodeOffMain { reply.jsonList.mapNodes(StudyPeriod::decode) }
    }

    // ============================================================ Preference and session

    fun duration(memberId: Int): StudyDuration = StudyModeStore.duration(memberId)

    fun saveDuration(memberId: Int, duration: StudyDuration) = StudyModeStore.saveDuration(memberId, duration)

    private fun changed() {
        memory = null
        version.value++
    }

    /** On sign out (Room is cleared by LocalStore.wipe). */
    fun clear() {
        StudyModeStore.wipe()
        changed()
    }
}
