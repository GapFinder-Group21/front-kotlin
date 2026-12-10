package co.gapfinder.mobile.domain

import kotlin.math.max

/** Una lectura del GPS: dónde estaba el teléfono, cuándo, con qué precisión y a qué velocidad iba (si el GPS la dio). */
data class WalkFix(
    val point: GeoPoint,
    /** Reloj del teléfono en milisegundos (monótono, no depende de la hora que muestre el teléfono). */
    val timeMs: Long,
    /** Error probable de la posición, en metros. */
    val accuracyM: Float,
    /** Velocidad que mide el GPS (efecto Doppler) en m/s, o null si no la entregó. */
    val speedMps: Double?,
)

/** Un recorrido a pie ya medido: los metros y los segundos en que el estudiante de verdad iba caminando. */
data class WalkSession(val meters: Double, val seconds: Double) {
    /** Ritmo del recorrido en m/s. */
    val paceMps: Double get() = meters / seconds
}

/** Ritmo que la app aprendió de un estudiante y de cuántos recorridos lo aprendió (0 recorridos = el valor fijo). */
data class LearnedPace(val mps: Double, val walks: Int) {
    companion object {
        val Initial = LearnedPace(WalkPace.DEFAULT_MPS, 0)
    }
}

/**
 * Smart feature del Sprint 2 (Nicolás Godoy): la brújula aprende cuánto camina cada estudiante. Mientras la pantalla
 * está abierta, [WalkSampler] mide el ritmo con el GPS y [WalkPace.learn] lo mezcla con lo aprendido antes, así el
 * "About N min walking" se acerca al tiempo real de cada persona y cambia con su comportamiento a lo largo del tiempo.
 * Es Kotlin puro, sin Android: se prueba con JUnit en la JVM (WalkPaceTest).
 */
object WalkPace {
    /** Ritmo que se usa mientras no se ha aprendido nada (el mismo de [Bearing.WALK_SPEED_MPS]). */
    const val DEFAULT_MPS = Bearing.WALK_SPEED_MPS

    /** Menos que esto es estar parado o dar vueltas en el mismo lugar: no cuenta como caminar. */
    const val MIN_MOVING_MPS = 0.5

    /** Más que esto es correr o ir en un vehículo: no cuenta como caminar. */
    const val MAX_MOVING_MPS = 2.5

    /** Un ritmo aprendido nunca se sale de este rango, aunque un recorrido salga raro. */
    const val MIN_LEARNED_MPS = 0.6
    const val MAX_LEARNED_MPS = 2.0

    /** Lecturas con más error que esto (en metros) se ignoran: el GPS no sabe bien dónde está. */
    const val MAX_ACCURACY_M = 25f

    /** Entre dos lecturas no puede pasar más de esto (en segundos), o no se sabe qué hizo el estudiante en medio. */
    const val MAX_GAP_SECONDS = 10.0

    /** Un recorrido solo se aprende si tiene al menos estos segundos y estos metros caminando. */
    const val MIN_WALK_SECONDS = 30.0
    const val MIN_WALK_METERS = 20.0

    /** Peso mínimo de un recorrido nuevo: los recientes pesan más que los viejos pero ninguno borra lo aprendido. */
    const val MIN_WEIGHT = 0.3

    /**
     * Mezcla el ritmo aprendido con el de un recorrido nuevo. El primer recorrido pesa 50 %, el segundo 33 %
     * y de ahí en adelante 30 % (promedio móvil exponencial), así la app aprende rápido al principio y después
     * se adapta con calma si el estudiante cambia de hábito.
     */
    fun learn(previous: LearnedPace, session: WalkSession): LearnedPace {
        val weight = max(MIN_WEIGHT, 1.0 / (previous.walks + 2))
        val next = previous.mps * (1 - weight) + session.paceMps * weight
        return LearnedPace(next.coerceIn(MIN_LEARNED_MPS, MAX_LEARNED_MPS), previous.walks + 1)
    }
}

/**
 * Mide un recorrido a pie con las lecturas del GPS. Cada tramo entre dos lecturas buenas cuenta solo si iba a
 * velocidad de caminata; así los semáforos, las filas y los saltos del GPS no ensucian el ritmo.
 */
class WalkSampler {
    private var last: WalkFix? = null
    private var meters = 0.0
    private var seconds = 0.0

    fun add(fix: WalkFix) {
        val before = last
        last = fix
        if (before == null) return
        if (fix.accuracyM > WalkPace.MAX_ACCURACY_M || before.accuracyM > WalkPace.MAX_ACCURACY_M) return

        val dt = (fix.timeMs - before.timeMs) / 1000.0
        if (dt <= 0.0 || dt > WalkPace.MAX_GAP_SECONDS) return

        // Si el GPS no da velocidad se saca de la distancia entre las dos lecturas
        val speed = fix.speedMps ?: (Bearing.distanceMeters(before.point, fix.point) / dt)
        if (speed < WalkPace.MIN_MOVING_MPS || speed > WalkPace.MAX_MOVING_MPS) return

        meters += speed * dt
        seconds += dt
    }

    /** El recorrido medido, o null si fue muy corto para aprender de él. */
    fun session(): WalkSession? =
        if (seconds >= WalkPace.MIN_WALK_SECONDS && meters >= WalkPace.MIN_WALK_METERS) WalkSession(meters, seconds) else null
}
