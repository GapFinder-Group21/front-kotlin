package co.gapfinder.mobile.screens.hangouts

import android.location.Location
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.DoubleState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.gapfinder.mobile.data.GeoProbe
import co.gapfinder.mobile.data.LiveLocation
import co.gapfinder.mobile.data.SpotRepository
import co.gapfinder.mobile.data.WalkPaceReport
import co.gapfinder.mobile.data.WalkPaceStore
import co.gapfinder.mobile.data.local.LocalStore
import co.gapfinder.mobile.domain.Bearing
import co.gapfinder.mobile.domain.CampusSpot
import co.gapfinder.mobile.domain.GeoPoint
import co.gapfinder.mobile.domain.LearnedPace
import co.gapfinder.mobile.domain.WalkFix
import co.gapfinder.mobile.domain.WalkSampler
import co.gapfinder.mobile.foundation.Connectivity
import co.gapfinder.mobile.foundation.HeadingSensor
import co.gapfinder.mobile.foundation.HeadingSource
import co.gapfinder.mobile.foundation.SessionVault
import co.gapfinder.mobile.ui.kit.Glyphs
import co.gapfinder.mobile.ui.kit.InkHeader
import co.gapfinder.mobile.ui.kit.PillButton
import co.gapfinder.mobile.ui.theme.Palette
import co.gapfinder.mobile.ui.theme.Typo
import co.gapfinder.mobile.ui.theme.fade
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.roundToInt

private const val TAG = "TableCompassPage"

/** Qué tanto pesa cada lectura nueva de la brújula (0.2 = la flecha se mueve suave, sin temblar). */
private const val SMOOTHING = 0.2

/** Micro-optimización (Sprint 4): la flecha solo se vuelve a dibujar si se mueve 1° o más. */
private const val MIN_STEP_DEGREES = 1.0

/** Dónde queda el edificio al que va el estudiante. */
private sealed interface Target {
    /** Buscando las coordenadas del edificio. */
    data object Looking : Target

    data class Known(val spot: CampusSpot) : Target

    /** Ni la mesa ni el catálogo guardado traen las coordenadas del edificio. */
    data object Unknown : Target
}

/**
 * "Guide me to the table" (Sprint 2, Nicolás Godoy): una flecha que apunta al edificio de la Open Table,
 * con la distancia, el tiempo caminando y si se alcanza a llegar antes de que la mesa termine.
 * Sensores: vector de rotación ([HeadingSensor]) y GPS ([LiveLocation]). Es context-aware porque usa dónde
 * está el estudiante, hacia dónde mira el teléfono y cuánto le queda a la mesa.
 */
@Composable
fun TableCompassPage(title: String, spot: CampusSpot, endsAt: LocalDateTime) {
    val context = LocalContext.current
    val sensor = remember { HeadingSensor(context) }
    val scope = rememberCoroutineScope()

    var target by remember { mutableStateOf<Target>(Target.Looking) }
    var locationReady by remember { mutableStateOf(GeoProbe.isReady()) }
    var here by remember { mutableStateOf<Location?>(null) }
    // Smart feature (Sprint 2): el ritmo al caminar que la app aprendió de este estudiante (guardado en el teléfono)
    // y el medidor del recorrido de esta visita, que al salir se mezcla con lo aprendido
    val learned = remember { WalkPaceStore.read(context, SessionVault.memberIdNow()) }
    val sampler = remember { WalkSampler() }
    var locationFault by remember { mutableStateOf<String?>(null) }
    // Micro-optimización (Sprint 4, Nicolás Godoy). Antes el rumbo era un State que se leía al componer la pantalla:
    // cada lectura del sensor (unas 15 por segundo con SENSOR_DELAY_UI) recomponía TODA la pantalla. Ahora el rumbo
    // vive en un DoubleState que solo se lee en la fase de dibujo de la flecha (graphicsLayer), así un cambio solo
    // vuelve a dibujar esa capa; la pantalla se recompone únicamente cuando cambia un texto (GPS, calibración, reloj)
    val heading = remember { mutableDoubleStateOf(Double.NaN) }
    var compassReady by remember { mutableStateOf(false) }
    var calibrated by remember { mutableStateOf(true) }
    var now by remember { mutableStateOf(LocalDateTime.now()) }

    // 1. Coordenadas del edificio: las de la mesa o, si no vienen (copia guardada sin red), las del catálogo
    LaunchedEffect(spot.id) { target = resolveTarget(spot) }

    // 2. Si el estudiante prende o apaga el GPS con la pantalla abierta, se vuelve a revisar
    LaunchedEffect(Unit) {
        GeoProbe.gpsChanges().collect { locationReady = GeoProbe.isReady() }
    }

    // 3. Posición cada 2 s mientras la pantalla esté abierta (se detiene sola al salir)
    LaunchedEffect(locationReady) {
        if (!locationReady) return@LaunchedEffect
        LiveLocation.updates(context)
            .catch { e ->
                Log.d(TAG, "Location updates stopped: $e")
                locationFault = "We couldn't read your location. Check the location permission."
            }
            .collect { fix ->
                here = fix
                sampler.add(
                    WalkFix(
                        point = GeoPoint(fix.latitude, fix.longitude),
                        timeMs = fix.elapsedRealtimeNanos / 1_000_000L,
                        accuracyM = fix.accuracy,
                        speedMps = if (fix.hasSpeed()) fix.speed.toDouble() else null,
                    )
                )
                locationFault = null
            }
    }

    // 4. Brújula: cada lectura se suaviza para que la flecha no tiemble y solo se publica si la flecha se mueve 1° o
    // más (menos no se nota). compassReady y calibrated solo recomponen cuando cambian de valor
    LaunchedEffect(sensor) {
        var smoothed: Double? = null
        sensor.readings().collect { reading ->
            val next = Bearing.smooth(smoothed, reading.degrees, SMOOTHING)
            smoothed = next
            val shown = heading.doubleValue
            if (shown.isNaN() || Bearing.angleDelta(shown, next) >= MIN_STEP_DEGREES) heading.doubleValue = next
            compassReady = true
            calibrated = reading.reliable
        }
    }

    // 5. Reloj para saber cuánto le queda a la mesa
    LaunchedEffect(Unit) {
        while (isActive) {
            now = LocalDateTime.now()
            delay(15_000)
        }
    }

    // 6. Al salir de la pantalla se cierra el recorrido: se aprende el ritmo y se reporta (BQ 21)
    DisposableEffect(Unit) {
        onDispose { WalkPaceReport.finish(context, sampler.session(), learned.mps) }
    }

    val position = here
    val place = (target as? Target.Known)?.spot
    val plan = if (position != null && place != null) {
        Bearing.plan(GeoPoint(position.latitude, position.longitude), GeoPoint(place.latitude, place.longitude), place.radiusMeters, learned.mps)
    } else {
        null
    }
    // La brújula mide desde el norte magnético y el rumbo al edificio es desde el norte verdadero:
    // se suma la declinación del lugar (se calcula solo cuando cambia la posición)
    val declination = remember(position) {
        position?.let { HeadingSensor.declination(it.latitude, it.longitude, it.altitude) } ?: 0.0
    }
    val minutesLeft = Duration.between(now, endsAt).toMinutes()

    Column(Modifier.fillMaxSize().background(Palette.Fog)) {
        InkHeader(title = "Guide me to the table", subtitle = "$title · ${spot.name}")
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                minutesLeft < 0 -> MessageCard(
                    icon = Glyphs.accessTimeRounded,
                    title = "This table already ended",
                    body = "Open the map to find another table that is still open.",
                )

                !locationReady -> {
                    MessageCard(
                        icon = Glyphs.locationOffRounded,
                        title = "Turn on your location",
                        body = "The compass needs your location to point to ${spot.name}.",
                    )
                    Spacer(Modifier.height(20.dp))
                    PillButton(
                        label = "Turn on location",
                        onClick = {
                            scope.launch {
                                if (!GeoProbe.gpsSwitchedOn()) GeoProbe.openLocationSettings() else GeoProbe.askPermission()
                                locationReady = GeoProbe.isReady()
                            }
                        },
                        color = Palette.Teal,
                    )
                }

                target is Target.Unknown -> MessageCard(
                    icon = Glyphs.locationCityRounded,
                    title = "We don't know where ${spot.name} is yet",
                    body = "Open the map once with connection so the app saves the campus buildings.",
                )

                locationFault != null -> MessageCard(
                    icon = Glyphs.errorOutlineRounded,
                    title = "No location",
                    body = locationFault.orEmpty(),
                )

                plan == null -> {
                    Spacer(Modifier.height(40.dp))
                    CircularProgressIndicator(Modifier.size(36.dp))
                    Spacer(Modifier.height(16.dp))
                    Text("Finding where you are…", style = Typo.paragraph().copy(fontSize = 15.sp, color = Palette.Ink.fade(0.6f)))
                }

                plan.arrived -> MessageCard(
                    icon = Glyphs.checkCircleRounded,
                    title = "You're at ${spot.name}!",
                    body = "Look around for \"$title\". The table ends in ${minutesText(minutesLeft)}.",
                    tint = Palette.Teal,
                )

                else -> {
                    val onTime = Bearing.reachesInTime(plan.walkMinutes, minutesLeft)

                    CompassDial(
                        bearing = plan.bearing,
                        heading = heading,
                        declination = declination,
                        showArrow = compassReady,
                        arrowColor = if (onTime) Palette.Coral else Palette.Ink.fade(0.45f),
                    )
                    Spacer(Modifier.height(28.dp))
                    Text(
                        Bearing.distanceText(plan.meters),
                        style = Typo.heading(FontWeight.Black).copy(fontSize = 40.sp, color = Palette.Ink),
                    )
                    Text(
                        "About ${plan.walkMinutes} min walking to ${spot.name}",
                        style = Typo.paragraph(FontWeight.SemiBold).copy(fontSize = 15.sp, color = Palette.Ink.fade(0.65f)),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    TimeLeftChip(minutesLeft, onTime)
                    Spacer(Modifier.height(10.dp))
                    HintLine(paceHint(learned))

                    Spacer(Modifier.height(20.dp))
                    when {
                        sensor.source == HeadingSource.None -> HintLine(
                            "Your phone has no compass: walk ${Bearing.cardinal(plan.bearing)}, the distance updates as you move."
                        )
                        !calibrated -> HintLine("Move your phone in a figure 8 to calibrate the compass.")
                        else -> HintLine("Hold the phone flat in front of you and follow the arrow.")
                    }
                    position?.let {
                        Spacer(Modifier.height(6.dp))
                        HintLine("GPS accuracy ±${it.accuracy.roundToInt()} m")
                    }
                }
            }
        }
    }
}

/**
 * Coordenadas del edificio. La mesa que llega del backend ya las trae; la copia guardada en Room (sin red)
 * solo guarda el id y el nombre del edificio, así que se buscan en el catálogo de edificios guardado y, con
 * red, en el backend (SpotRepository usa su caché de 24 h).
 */
private suspend fun resolveTarget(spot: CampusSpot): Target {
    if (spot.hasCoordinates()) return Target.Known(spot)
    LocalStore.spots()?.items?.firstOrNull { it.id == spot.id && it.hasCoordinates() }?.let { return Target.Known(it) }
    if (Connectivity.isOnline()) {
        try {
            SpotRepository.all().firstOrNull { it.id == spot.id && it.hasCoordinates() }?.let { return Target.Known(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Couldn't load the buildings: $e")
        }
    }
    return Target.Unknown
}

private fun CampusSpot.hasCoordinates(): Boolean = latitude != 0.0 || longitude != 0.0

/** Qué ritmo usa la brújula para el tiempo caminando: el aprendido del estudiante o el fijo. */
private fun paceHint(learned: LearnedPace): String =
    if (learned.walks == 0) {
        "Learning your pace: until you walk with this screen open, the time uses ${"%.1f".format(Locale.US, learned.mps)} m/s."
    } else {
        "Your pace: ${"%.2f".format(Locale.US, learned.mps)} m/s, learned from ${learned.walks} ${if (learned.walks == 1) "walk" else "walks"}."
    }

/** "25 min" o "1 h 20 min". */
private fun minutesText(minutes: Long): String =
    if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"

// ============================================================ Piezas de la pantalla

@Composable
private fun CompassDial(bearing: Double, heading: DoubleState, declination: Double, showArrow: Boolean, arrowColor: Color) {
    Box(
        Modifier
            .padding(top = 12.dp)
            .size(240.dp)
            .shadow(12.dp, CircleShape, ambientColor = Palette.Ink.fade(0.06f), spotColor = Palette.Ink.fade(0.06f))
            .background(Palette.White, CircleShape)
            .border(2.dp, Palette.Teal.fade(0.35f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (showArrow) {
            Icon(
                Icons.Rounded.Navigation,
                contentDescription = "Direction to the table",
                tint = arrowColor,
                modifier = Modifier
                    .size(140.dp)
                    .graphicsLayer {
                        // El estado se lee aquí adentro (fase de dibujo): un cambio de rumbo no recompone nada.
                        // La brújula mide desde el norte magnético y el rumbo es desde el verdadero: se suma la declinación
                        rotationZ = Bearing.arrowAngle(bearing, Bearing.normalize(heading.doubleValue + declination)).toFloat()
                    },
            )
        } else {
            // Sin brújula: solo se guía con la distancia y el punto cardinal
            Icon(Glyphs.directionsWalkRounded, contentDescription = null, tint = Palette.Ink.fade(0.3f), modifier = Modifier.size(96.dp))
        }
    }
}

@Composable
private fun TimeLeftChip(minutesLeft: Long, onTime: Boolean) {
    val color = if (onTime) Palette.Teal else Palette.Coral
    Row(
        Modifier
            .background(color.fade(0.12f), RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Glyphs.accessTimeRounded, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            "The table ends in ${minutesText(minutesLeft)} · ${if (onTime) "you'll make it" else "you may not make it"}",
            style = Typo.label(FontWeight.Bold).copy(fontSize = 13.sp, color = color),
        )
    }
}

@Composable
private fun HintLine(text: String) {
    Text(
        text,
        style = Typo.paragraph().copy(fontSize = 13.sp, color = Palette.Ink.fade(0.5f)),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun MessageCard(icon: ImageVector, title: String, body: String, tint: Color = Palette.Ink.fade(0.55f)) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .padding(top = 24.dp)
            .fillMaxWidth()
            .background(Palette.White, shape)
            .border(1.5.dp, Palette.Teal.fade(0.3f), shape)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(14.dp))
        Text(
            title,
            style = Typo.heading(FontWeight.ExtraBold).copy(fontSize = 17.sp, color = Palette.Ink),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            body,
            style = Typo.paragraph().copy(fontSize = 14.sp, color = Palette.Ink.fade(0.6f)),
            textAlign = TextAlign.Center,
        )
    }
}
