package co.gapfinder.mobile.ui.kit

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDateTime

/**
 * "mm:ss" (or "h:mm:ss") left until [until]. Only this Text recomposes every second, not the screen
 * around it. When it reaches zero it calls [onEnded] once so the caller reloads its state.
 */
@Composable
fun StudyCountdown(
    until: LocalDateTime,
    style: TextStyle,
    modifier: Modifier = Modifier,
    onEnded: () -> Unit = {},
) {
    var secondsLeft by remember(until) { mutableLongStateOf(secondsUntil(until)) }
    LaunchedEffect(until) {
        while (secondsLeft > 0) {
            delay(1_000L - System.currentTimeMillis() % 1_000L)
            secondsLeft = secondsUntil(until)
        }
        onEnded()
    }
    val h = secondsLeft / 3600
    val m = (secondsLeft % 3600 / 60).toString().padStart(2, '0')
    val s = (secondsLeft % 60).toString().padStart(2, '0')
    Text(text = if (h > 0) "$h:$m:$s" else "$m:$s", style = style, modifier = modifier)
}

private fun secondsUntil(until: LocalDateTime): Long =
    Duration.between(LocalDateTime.now(), until).seconds.coerceAtLeast(0)
