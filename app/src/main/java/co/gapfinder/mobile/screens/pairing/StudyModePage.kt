package co.gapfinder.mobile.screens.pairing

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.gapfinder.mobile.data.StudyModeRepository
import co.gapfinder.mobile.data.StudyOutcome
import co.gapfinder.mobile.data.WindowRepository
import co.gapfinder.mobile.data.local.LocalStore
import co.gapfinder.mobile.domain.FreeWindow
import co.gapfinder.mobile.domain.StudyDuration
import co.gapfinder.mobile.domain.StudyPeriod
import co.gapfinder.mobile.domain.StudyPlan
import co.gapfinder.mobile.foundation.Chrono
import co.gapfinder.mobile.foundation.Connectivity
import co.gapfinder.mobile.foundation.SessionVault
import co.gapfinder.mobile.foundation.rememberOnline
import co.gapfinder.mobile.ui.kit.Glyphs
import co.gapfinder.mobile.ui.kit.InkHeader
import co.gapfinder.mobile.ui.kit.OfflineNote
import co.gapfinder.mobile.ui.kit.PillButton
import co.gapfinder.mobile.ui.kit.StudyCountdown
import co.gapfinder.mobile.ui.kit.inkTap
import co.gapfinder.mobile.ui.nav.Toaster
import co.gapfinder.mobile.ui.theme.Palette
import co.gapfinder.mobile.ui.theme.Typo
import co.gapfinder.mobile.ui.theme.fade
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val LOG_TAG = "StudyModePage"

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/**
 * Study Mode (Sprint 4, port of the Flutter feature of Miguel): "I'm studying now" for a chosen time,
 * hide gaps of the week and see the study periods. While a period lasts the backend hides the user from
 * match candidates and nearby friends. Everything works offline: it is saved on the phone and synced later.
 */
@Composable
fun StudyModePage() {
    val scope = rememberCoroutineScope()
    val online by rememberOnline()
    val version by StudyModeRepository.changes.collectAsState()

    var memberId by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var gaps by remember { mutableStateOf<List<FreeWindow>>(emptyList()) }
    var periods by remember { mutableStateOf<List<StudyPeriod>>(emptyList()) }
    var plan by remember { mutableStateOf(StudyPlan.Empty) }
    var duration by remember { mutableStateOf(StudyDuration.OneHour) }
    // Goes up when a period or a gap ends, so the screen is computed again
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        val me = SessionVault.memberId() ?: return@LaunchedEffect
        memberId = me
        duration = StudyModeRepository.duration(me)
        // What the phone has first, then the gaps and the backend at the same time
        periods = StudyModeRepository.periods(me)
        coroutineScope {
            val gapsJob = async { loadGaps(me) }
            val periodsJob = async { StudyModeRepository.refresh(me) }
            gaps = gapsJob.await()
            periodsJob.await()
        }
        loading = false
    }

    // When the connection comes back the pending changes are sent and the list is read again
    LaunchedEffect(online) {
        val me = memberId ?: return@LaunchedEffect
        if (online && !loading) {
            StudyModeRepository.refresh(me)
            gaps = loadGaps(me)
        }
    }

    // Periods from the cache/Room and the plan computed off the main thread
    LaunchedEffect(version, gaps, tick, memberId) {
        val me = memberId ?: return@LaunchedEffect
        periods = StudyModeRepository.periods(me)
        plan = StudyModeRepository.planFor(periods, gaps)
    }

    // Wakes up at the next moment the screen changes by itself (a period starts or ends, a gap ends)
    LaunchedEffect(plan, periods, gaps) {
        val now = Chrono.now()
        val next = (periods.flatMap { listOf(it.startsAt, it.endsAt) } + gaps.map { it.endsAt } + plan.hiddenUntil.values)
            .filter { it.isAfter(now) }
            .minOrNull() ?: return@LaunchedEffect
        delay(Duration.between(now, next).toMillis().coerceAtLeast(0) + 500)
        tick++
    }

    val now = Chrono.now()
    val currentGap = gaps.firstOrNull { it.isLiveAt(now) }
    val selected = if (duration == StudyDuration.UntilGapEnds && currentGap == null) StudyDuration.OneHour else duration
    val activeUntil = plan.activeUntil?.takeIf { it.isAfter(now) }
    val upcomingGaps = gaps.filter { it.endsAt.isAfter(now) }.sortedBy { it.startsAt }
    val todayGaps = upcomingGaps.filter { it.startsAt.toLocalDate() == now.toLocalDate() }
    val laterGaps = upcomingGaps.filter { it.startsAt.toLocalDate() != now.toLocalDate() }

    fun announce(outcome: StudyOutcome, done: String) {
        Toaster.show(
            when (outcome) {
                StudyOutcome.Synced -> done
                StudyOutcome.Queued -> "Saved on your phone. It syncs when you're back online."
                StudyOutcome.Rejected -> "The server didn't accept this study period."
            },
            background = if (outcome == StudyOutcome.Rejected) Palette.Coral else Palette.Teal,
        )
    }

    fun act(block: suspend (Int) -> Unit) {
        val me = memberId ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                block(me)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(LOG_TAG, "Study mode action failed: $e")
                Toaster.show("Could not save the study period", background = Palette.Coral)
            } finally {
                busy = false
            }
        }
    }

    fun startStudying() = act { me ->
        val start = Chrono.now()
        val gap = currentGap
        val (end, gapId) = if (selected == StudyDuration.UntilGapEnds && gap != null) gap.endsAt to gap.id
        else start.plusMinutes(selected.minutes.toLong()) to null
        announce(StudyModeRepository.add(me, start, end, gapId), "Study mode on. You're hidden from matches.")
    }

    fun stopStudying() = act { me ->
        val moment = Chrono.now()
        var outcome = StudyOutcome.Synced
        periods.filter { it.isActiveAt(moment) }.forEach { period ->
            val result = StudyModeRepository.remove(me, period)
            if (result != StudyOutcome.Synced) outcome = result
        }
        announce(outcome, "Study mode off")
    }

    fun hideGap(gap: FreeWindow) = act { me ->
        announce(StudyModeRepository.add(me, gap.startsAt, gap.endsAt, gap.id), "Gap hidden")
    }

    fun showGap(gap: FreeWindow) = act { me ->
        var outcome = StudyOutcome.Synced
        periods.filter { it.gapId == gap.id }.forEach { period ->
            val result = StudyModeRepository.remove(me, period)
            if (result != StudyOutcome.Synced) outcome = result
        }
        announce(outcome, "Gap visible again")
    }

    fun removePeriod(period: StudyPeriod) = act { me ->
        announce(StudyModeRepository.remove(me, period), "Study period removed")
    }

    fun choose(option: StudyDuration) {
        if (option == StudyDuration.UntilGapEnds && currentGap == null) return
        duration = option
        memberId?.let { StudyModeRepository.saveDuration(it, option) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Palette.Fog)
    ) {
        InkHeader(title = "Study mode", subtitle = "Hidden from matches and nearby friends", showBack = true)

        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(20.dp)
        ) {
            if (!online) {
                OfflineNote("No connection. Changes are saved on this phone and sync when you're back online.")
                Spacer(Modifier.height(16.dp))
            }

            StudyNowCard(
                activeUntil = activeUntil,
                selected = selected,
                canUseGap = currentGap != null,
                busy = busy,
                onToggle = { on -> if (on) startStudying() else stopStudying() },
                onChoose = ::choose,
                onEnded = { tick++ },
            )

            Spacer(Modifier.height(24.dp))

            if (loading && gaps.isEmpty()) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(32.dp))
            } else {
                SectionTitle("Today's gaps")
                if (todayGaps.isEmpty()) EmptyLine("No more gaps today.")
                todayGaps.forEach { gap ->
                    GapRow(gap, plan, periods, now, busy, onHide = { hideGap(gap) }, onShow = { showGap(gap) })
                }

                Spacer(Modifier.height(20.dp))
                SectionTitle("Later this week")
                if (laterGaps.isEmpty()) EmptyLine("No other gaps this week.")
                laterGaps.forEach { gap ->
                    GapRow(gap, plan, periods, now, busy, onHide = { hideGap(gap) }, onShow = { showGap(gap) })
                }
            }

            Spacer(Modifier.height(20.dp))
            SectionTitle("Your study periods")
            if (periods.isEmpty()) EmptyLine("You have no study periods.")
            periods.forEach { period ->
                PeriodRow(period, now, busy, onRemove = { removePeriod(period) }, onEnded = { tick++ })
            }
        }
    }
}

/** Gaps of the week: from the backend with connection, the ones saved with the timetable without it. */
private suspend fun loadGaps(memberId: Int): List<FreeWindow> {
    if (Connectivity.isOnline()) {
        try {
            return WindowRepository.weekOf(memberId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(LOG_TAG, "Could not load gaps, using the saved ones: $e")
        }
    }
    return try {
        LocalStore.timetableOf(memberId)?.windows.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }
}

@Composable
private fun StudyNowCard(
    activeUntil: LocalDateTime?,
    selected: StudyDuration,
    canUseGap: Boolean,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onChoose: (StudyDuration) -> Unit,
    onEnded: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Palette.White, shape)
            .border(1.dp, Palette.Ink.fade(0.08f), shape)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyphs.menuBookRounded, contentDescription = null, tint = Palette.Teal, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                text = "I'm studying now",
                style = Typo.heading(FontWeight.ExtraBold).copy(fontSize = 16.sp, color = Palette.Ink),
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = activeUntil != null,
                onCheckedChange = onToggle,
                enabled = !busy,
                colors = SwitchDefaults.colors(checkedTrackColor = Palette.Teal),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "You won't show up in matches or as a nearby friend while you study.",
            style = Typo.paragraph().copy(fontSize = 13.sp, color = Palette.Ink.fade(0.6f)),
        )
        Spacer(Modifier.height(14.dp))

        if (activeUntil != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyphs.timerRounded, contentDescription = null, tint = Palette.Teal, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Ends in ",
                    style = Typo.paragraph(FontWeight.Bold).copy(fontSize = 14.sp, color = Palette.Ink.fade(0.7f)),
                )
                StudyCountdown(
                    until = activeUntil,
                    style = Typo.heading(FontWeight.ExtraBold).copy(fontSize = 16.sp, color = Palette.Teal),
                    onEnded = onEnded,
                )
                Text(
                    text = " · until ${activeUntil.format(CLOCK)}",
                    style = Typo.paragraph().copy(fontSize = 13.sp, color = Palette.Ink.fade(0.5f)),
                )
            }
        } else {
            Text(
                text = "FOR HOW LONG",
                style = Typo.label(FontWeight.Bold).copy(fontSize = 11.sp, letterSpacing = 1.sp, color = Palette.Ink.fade(0.5f)),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyDuration.entries.forEach { option ->
                    DurationChip(
                        label = option.label,
                        selected = option == selected,
                        enabled = option != StudyDuration.UntilGapEnds || canUseGap,
                        onTap = { onChoose(option) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DurationChip(label: String, selected: Boolean, enabled: Boolean, onTap: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val fill = if (selected) Palette.Teal else Color.Transparent
    val tone = when {
        selected -> Color.White
        enabled -> Palette.Ink
        else -> Palette.Ink.fade(0.3f)
    }
    Text(
        text = label,
        style = Typo.paragraph(FontWeight.Bold).copy(fontSize = 12.sp, color = tone),
        modifier = Modifier
            .background(fill, shape)
            .border(1.dp, if (selected) Palette.Teal else Palette.Ink.fade(0.15f), shape)
            .inkTap(shape, enabled = enabled, onTap = onTap)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        style = Typo.label(FontWeight.Bold).copy(fontSize = 12.sp, letterSpacing = 1.sp, color = Palette.Teal),
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun EmptyLine(text: String) {
    Text(
        text = text,
        style = Typo.paragraph().copy(fontSize = 13.sp, color = Palette.Ink.fade(0.5f)),
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun GapRow(
    gap: FreeWindow,
    plan: StudyPlan,
    periods: List<StudyPeriod>,
    now: LocalDateTime,
    busy: Boolean,
    onHide: () -> Unit,
    onShow: () -> Unit,
) {
    val hiddenUntil = plan.hiddenUntil[gap.id]?.takeIf { it.isAfter(now) }
    // The gap can be shown again from here only if the period that hides it was made for that gap
    val own = periods.any { it.gapId == gap.id }
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .padding(bottom = 10.dp)
            .fillMaxWidth()
            .background(Palette.White, shape)
            .border(1.dp, if (hiddenUntil != null) Palette.Teal.fade(0.4f) else Palette.Ink.fade(0.08f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "${gap.startsAt.format(DAY)} · ${gap.startsAt.format(CLOCK)} – ${gap.endsAt.format(CLOCK)}",
                style = Typo.heading(FontWeight.ExtraBold).copy(fontSize = 14.sp, color = Palette.Ink),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = minutesText(gap.durationMinutes),
                style = Typo.paragraph().copy(fontSize = 12.sp, color = Palette.Ink.fade(0.5f)),
            )
            if (hiddenUntil != null) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Glyphs.visibilityOffRounded, contentDescription = null, tint = Palette.Teal, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (own) "Hidden until ${hiddenUntil.format(CLOCK)}" else "Hidden by your active study mode",
                        style = Typo.paragraph(FontWeight.Bold).copy(fontSize = 12.sp, color = Palette.Teal),
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        when {
            own -> PillButton(
                label = "Show",
                onClick = if (busy) null else onShow,
                outline = true,
                color = Palette.Ink,
                textColor = Palette.Ink,
                compact = true,
                modifier = Modifier.width(92.dp),
            )
            hiddenUntil == null -> PillButton(
                label = "Hide",
                onClick = if (busy) null else onHide,
                color = Palette.Teal,
                compact = true,
                modifier = Modifier.width(92.dp),
            )
        }
    }
}

@Composable
private fun PeriodRow(period: StudyPeriod, now: LocalDateTime, busy: Boolean, onRemove: () -> Unit, onEnded: () -> Unit) {
    val active = period.isActiveAt(now)
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .padding(bottom = 10.dp)
            .fillMaxWidth()
            .background(Palette.White, shape)
            .border(1.dp, Palette.Ink.fade(0.08f), shape)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(if (active) "NOW" else "SCHEDULED", if (active) Palette.Teal else Palette.Sky)
            if (!period.synced) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Pending sync",
                    style = Typo.paragraph(FontWeight.Bold).copy(fontSize = 12.sp, color = Palette.Coral),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val range = "${period.startsAt.format(CLOCK)} – ${period.endsAt.format(CLOCK)}"
        Text(
            text = if (period.startsAt.toLocalDate() == now.toLocalDate()) range else "${period.startsAt.format(DAY)} · $range",
            style = Typo.heading(FontWeight.ExtraBold).copy(fontSize = 15.sp, color = Palette.Ink),
        )
        if (active) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Ends in ",
                    style = Typo.paragraph().copy(fontSize = 13.sp, color = Palette.Ink.fade(0.6f)),
                )
                StudyCountdown(
                    until = period.endsAt,
                    style = Typo.paragraph(FontWeight.Bold).copy(fontSize = 13.sp, color = Palette.Teal),
                    onEnded = onEnded,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        PillButton(
            label = "Remove",
            onClick = if (busy) null else onRemove,
            outline = true,
            color = Palette.Coral,
            textColor = Palette.Coral,
            compact = true,
        )
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text = text,
        style = Typo.label(FontWeight.Bold).copy(fontSize = 11.sp, letterSpacing = 1.sp, color = color),
        modifier = Modifier
            .background(color.fade(0.12f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** 90 → "1 h 30 min", 60 → "1 h", 45 → "45 min". */
private fun minutesText(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "$h h $m min"
        h > 0 -> "$h h"
        else -> "$m min"
    }
}
