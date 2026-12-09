package co.gapfinder.mobile.data.reminders

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import co.gapfinder.mobile.data.WindowRepository
import co.gapfinder.mobile.data.local.GapReminderEntity
import co.gapfinder.mobile.data.local.LocalStore
import co.gapfinder.mobile.data.local.ReminderStatus
import co.gapfinder.mobile.domain.FreeWindow
import co.gapfinder.mobile.domain.ReminderGap
import co.gapfinder.mobile.domain.ReminderPlanner
import co.gapfinder.mobile.foundation.Connectivity
import co.gapfinder.mobile.foundation.HttpGateway
import co.gapfinder.mobile.foundation.SessionVault
import co.gapfinder.mobile.foundation.TtlCache
import co.gapfinder.mobile.foundation.decodeOffMain
import co.gapfinder.mobile.foundation.expect
import co.gapfinder.mobile.foundation.intOr
import co.gapfinder.mobile.foundation.textOr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val TAG = "GapReminders"

/**
 * Recordatorios de gap a la hora habitual (Sprint 3, Nicolás Godoy; espejo de la funcionalidad 20 de Flutter).
 * Cuando empieza un gap, el teléfono avisa a la hora en que el estudiante suele abrir la app (BQ 3), así el
 * aviso llega cuando el gap todavía sirve. Los recordatorios son notificaciones locales programadas con
 * WorkManager: suenan sin red y aunque la app esté cerrada.
 */
object GapReminders {
    /** Minutos por defecto si el backend nunca respondió (el mismo valor por defecto de la BQ 3). */
    const val DEFAULT_OFFSET_MINUTES = 5

    private const val WORK_TAG = "gap-reminder"
    private const val OFFSET_TTL_MS = 6L * 60 * 60 * 1000
    private const val MIN_REFRESH_MS = 10L * 60 * 1000
    private const val KEEP_DAYS = 2L

    private lateinit var appContext: Context

    /**
     * Estrategia: caching. La hora habitual cambia poco (sale de semanas de aperturas), así que se guarda en
     * memoria 6 h: abrir la app varias veces no vuelve a pedirla. Una entrada por estudiante.
     */
    private val offsets = TtlCache<Int, ReminderOffset>(maxEntries = 2, ttlMillis = OFFSET_TTL_MS)

    /**
     * Estrategia: multithreading. onStart de la Activity y la pantalla de recordatorios pueden pedir un refresh
     * al mismo tiempo; el Mutex deja pasar uno a la vez para que no se pisen al reemplazar el plan.
     */
    private val refreshing = Mutex()

    @Volatile
    private var lastRefreshAt = 0L

    /** Gap que hay que abrir porque el estudiante tocó su recordatorio (HomeShell lo abre y lo consume). */
    private val openRequest = MutableStateFlow<Int?>(null)
    val openRequests: StateFlow<Int?> = openRequest.asStateFlow()

    /** Se llama una vez en GapFinderApplication.onCreate. */
    fun attach(context: Context) {
        appContext = context.applicationContext
        ReminderSettings.attach(appContext)
        ReminderNotifier.createChannel(appContext)
        ReminderReports.registerCourier()
    }

    /**
     * El estudiante tocó la notificación: se guarda cuándo la abrió (solo la primera vez), se reporta (BQ 19)
     * y se pide abrir el detalle del gap. Los extras se quitan para no contar dos veces el mismo toque.
     */
    suspend fun handleTap(intent: Intent?) {
        val clientId = intent?.getStringExtra(ReminderNotifier.EXTRA_CLIENT_ID) ?: return
        val gapId = intent.getIntExtra(ReminderNotifier.EXTRA_GAP_ID, -1)
        intent.removeExtra(ReminderNotifier.EXTRA_CLIENT_ID)
        intent.removeExtra(ReminderNotifier.EXTRA_GAP_ID)

        val dao = LocalStore.gapReminders()
        val row = dao.byClientId(clientId)
        if (row != null && row.status == ReminderStatus.SHOWN) {
            val opened = row.copy(status = ReminderStatus.OPENED, openedAt = LocalDateTime.now())
            dao.put(opened)
            ReminderReports.send(opened)
        }
        if (gapId > 0) openRequest.value = gapId
    }

    fun consumeOpenRequest() {
        openRequest.value = null
    }

    /**
     * Vuelve a planear y programar los recordatorios de la semana. Devuelve cuántos quedaron programados.
     * Sin [force] no repite el trabajo si se hizo hace menos de 10 minutos (por ejemplo, al volver a la app).
     */
    suspend fun refresh(force: Boolean = false): Int = refreshing.withLock {
        val me = SessionVault.memberId() ?: return@withLock 0
        val dao = LocalStore.gapReminders()
        if (!ReminderSettings.enabled(me)) {
            cancelAll()
            dao.replacePlan(me, emptyList())
            return@withLock 0
        }
        val nowMs = System.currentTimeMillis()
        if (!force && nowMs - lastRefreshAt < MIN_REFRESH_MS) {
            return@withLock dao.upcoming(me, LocalDateTime.now()).size
        }
        lastRefreshAt = nowMs

        // Multithreading: los gaps de la semana y la hora habitual se piden en paralelo
        val (gaps, offset) = coroutineScope {
            val gaps = async { weekGaps(me) }
            val offset = async { offsetFor(me) }
            gaps.await() to offset.await()
        }
        val atStart = ReminderSettings.timing(me) == ReminderTiming.Start
        val minutes = if (atStart) 0 else offset.minutes
        val timing = if (atStart) "START" else offset.source
        val now = LocalDateTime.now()
        val reminded = dao.remindedGapIds(me).toSet()

        // Multithreading: planear recorre todos los gaps de la semana, así que corre en Dispatchers.Default
        val plan = withContext(Dispatchers.Default) {
            ReminderPlanner.plan(gaps.map { ReminderGap(it.id, it.startsAt, it.endsAt) }, minutes, now)
                .filter { it.gapId !in reminded }
        }
        val rows = plan.map { p ->
            GapReminderEntity(
                clientId = UUID.randomUUID().toString(),
                memberId = me,
                gapId = p.gapId,
                gapStart = p.gapStart,
                gapEnd = p.gapEnd,
                fireAt = p.fireAt,
                offsetMinutes = p.offsetMinutes,
                timing = timing,
                status = ReminderStatus.PLANNED,
            )
        }
        dao.replacePlan(me, rows)
        dao.dropOld(me, now.minusDays(KEEP_DAYS))
        schedule(rows, now)
        Log.d(TAG, "${rows.size} reminders scheduled ($timing, $minutes min after the gap starts)")
        rows.size
    }

    /** Recordatorios que todavía van a sonar (para la pantalla). */
    suspend fun upcoming(memberId: Int): List<GapReminderEntity> =
        LocalStore.gapReminders().upcoming(memberId, LocalDateTime.now())

    /** La hora habitual que se conoce sin ir a la red: la del caché o la guardada en el teléfono. */
    fun knownOffset(memberId: Int): ReminderOffset? = offsets.fresh(memberId) ?: ReminderSettings.savedOffset(memberId)

    /** Quita todos los recordatorios programados (al apagar el switch o al cerrar sesión). */
    fun cancelAll() {
        if (::appContext.isInitialized) WorkManager.getInstance(appContext).cancelAllWorkByTag(WORK_TAG)
    }

    /**
     * Estrategia: eventual connectivity. Con red, los gaps de la semana vienen del backend; sin red, o si la red
     * falla, se usan los guardados en Room por la pestaña de horario. Los recordatorios nunca dependen de la red.
     */
    private suspend fun weekGaps(me: Int): List<FreeWindow> {
        if (Connectivity.isOnline()) {
            try {
                return WindowRepository.weekOf(me)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "Couldn't load the gaps, using the saved ones: $e")
            }
        }
        return LocalStore.timetableOf(me)?.windows.orEmpty()
    }

    /**
     * Hora habitual: primero el caché en memoria; con red, GET /analytics/app-open-delay/user/{id} (BQ 3), que
     * se guarda en memoria y en SharedPreferences; sin red, la última guardada; si nunca llegó, 5 minutos.
     */
    private suspend fun offsetFor(me: Int): ReminderOffset {
        offsets.fresh(me)?.let { return it }
        if (Connectivity.isOnline()) {
            try {
                val reply = HttpGateway.fetch("/analytics/app-open-delay/user/$me").expect(200, "Error getting the reminder time")
                val offset = decodeOffMain {
                    val json = reply.json
                    ReminderOffset(
                        minutes = json.intOr("offsetMinutes", DEFAULT_OFFSET_MINUTES),
                        source = json.textOr("source", "DEFAULT"),
                        savedAtMillis = System.currentTimeMillis(),
                    )
                }
                offsets.put(me, offset)
                ReminderSettings.saveOffset(me, offset)
                return offset
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 404 cuando todavía no hay gaps terminados: se usa lo guardado o el valor por defecto
                Log.d(TAG, "Couldn't load the reminder time: $e")
            }
        }
        return ReminderSettings.savedOffset(me) ?: ReminderOffset(DEFAULT_OFFSET_MINUTES, "DEFAULT", 0L)
    }

    /** Un trabajo de WorkManager por gap, que espera hasta la hora del recordatorio. No pide red: suena sin ella. */
    private fun schedule(rows: List<GapReminderEntity>, now: LocalDateTime) {
        val work = WorkManager.getInstance(appContext)
        work.cancelAllWorkByTag(WORK_TAG)
        rows.forEach { row ->
            val delayMs = Duration.between(now, row.fireAt).toMillis().coerceAtLeast(0L)
            val request = OneTimeWorkRequestBuilder<GapReminderWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(GapReminderWorker.KEY_CLIENT_ID to row.clientId))
                .addTag(WORK_TAG)
                .build()
            work.enqueueUniqueWork("$WORK_TAG-${row.gapId}", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
