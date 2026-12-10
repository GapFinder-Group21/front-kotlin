package co.gapfinder.mobile.domain

import java.util.Locale
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Punto en la Tierra, en grados decimales. */
data class GeoPoint(val latitude: Double, val longitude: Double)

/** Cómo llegar caminando a un edificio desde donde está el estudiante. */
data class WalkPlan(
    /** Distancia en línea recta, en metros. */
    val meters: Double,
    /** Rumbo hacia el edificio medido desde el norte verdadero, de 0 a 360 (90 = este). */
    val bearing: Double,
    /** Minutos caminando, redondeados hacia arriba (0 si ya llegó). */
    val walkMinutes: Int,
    /** true si el estudiante ya está dentro del radio del edificio. */
    val arrived: Boolean,
)

/**
 * Cálculos de la brújula "Guide me to the table" (Sprint 2, Nicolás Godoy). Es Kotlin puro, sin Android,
 * así que se prueba con JUnit en la JVM (BearingTest) y la pantalla solo dibuja lo que esto devuelve.
 */
object Bearing {
    /** Radio medio de la Tierra en metros. */
    const val EARTH_RADIUS_M = 6_371_000.0

    /** Velocidad al caminar por el campus en m/s (unos 4.3 km/h contando escaleras y cruces). */
    const val WALK_SPEED_MPS = 1.2

    /** Margen en metros que se suma al radio del edificio por el error normal del GPS. */
    const val ARRIVAL_SLACK_M = 10.0

    /** Distancia en metros entre dos puntos (fórmula de haversine). */
    fun distanceMeters(from: GeoPoint, to: GeoPoint): Double {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(to.longitude - from.longitude)
        val a = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Rumbo inicial de [from] hacia [to], desde el norte verdadero y en el sentido del reloj (0 a 360). */
    fun initialBearing(from: GeoPoint, to: GeoPoint): Double {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val dLon = Math.toRadians(to.longitude - from.longitude)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return normalize(Math.toDegrees(atan2(y, x)))
    }

    /** Lleva cualquier ángulo al rango [0, 360). */
    fun normalize(degrees: Double): Double = ((degrees % 360.0) + 360.0) % 360.0

    /**
     * Cuánto se gira la flecha en pantalla: el rumbo al edificio menos hacia dónde apunta el teléfono.
     * 0 = de frente, 90 = a la derecha, 180 = detrás.
     */
    fun arrowAngle(bearing: Double, heading: Double): Double = normalize(bearing - heading)

    /** Minutos caminando a [speedMps] (por defecto [WALK_SPEED_MPS]), redondeados hacia arriba. */
    fun walkMinutes(meters: Double, speedMps: Double = WALK_SPEED_MPS): Int =
        if (meters <= 0.0) 0 else ceil(meters / speedMps / 60.0).toInt()

    /**
     * Todo lo que la pantalla necesita para guiar al estudiante hacia un edificio de radio [radiusMeters].
     * [speedMps] es el ritmo al caminar: el aprendido del estudiante o, si no hay, [WALK_SPEED_MPS].
     */
    fun plan(from: GeoPoint, to: GeoPoint, radiusMeters: Double, speedMps: Double = WALK_SPEED_MPS): WalkPlan {
        val meters = distanceMeters(from, to)
        val arrived = meters <= radiusMeters + ARRIVAL_SLACK_M
        return WalkPlan(
            meters = meters,
            bearing = initialBearing(from, to),
            walkMinutes = if (arrived) 0 else walkMinutes(meters, speedMps),
            arrived = arrived,
        )
    }

    /** Diferencia más corta entre dos ángulos, de 0 a 180 (de 359° a 1° son 2°). */
    fun angleDelta(a: Double, b: Double): Double {
        val diff = normalize(a - b)
        return if (diff > 180.0) 360.0 - diff else diff
    }

    /** Si caminando llega antes de que la mesa termine. */
    fun reachesInTime(walkMinutes: Int, minutesLeft: Long): Boolean = walkMinutes <= minutesLeft

    /**
     * Filtro pasa bajos para ángulos: mezcla el ángulo anterior con el nuevo usando seno y coseno, así
     * pasar de 359° a 1° es un cambio de 2° y no una vuelta completa. [alpha] cerca de 1 = reacciona rápido.
     */
    fun smooth(previous: Double?, next: Double, alpha: Double): Double {
        if (previous == null) return normalize(next)
        val p = Math.toRadians(previous)
        val n = Math.toRadians(next)
        val x = (1 - alpha) * cos(p) + alpha * cos(n)
        val y = (1 - alpha) * sin(p) + alpha * sin(n)
        return normalize(Math.toDegrees(atan2(y, x)))
    }

    private val CARDINALS = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")

    /** Nombre del punto cardinal más cercano a un rumbo (para guiar sin brújula). */
    fun cardinal(degrees: Double): String = CARDINALS[((normalize(degrees) + 22.5) / 45.0).toInt() % 8]

    /** "35 m" o "1.2 km". */
    fun distanceText(meters: Double): String =
        if (meters < 1000) "${meters.roundToInt()} m"
        else String.format(Locale.US, "%.1f km", meters / 1000)
}
