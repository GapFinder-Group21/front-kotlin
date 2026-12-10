package co.gapfinder.mobile.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Smart feature de la brújula: medir el ritmo al caminar con el GPS y aprenderlo de un recorrido a otro. */
class WalkPaceTest {
    private val here = GeoPoint(4.6015, -74.0660)

    private fun fix(second: Int, speed: Double?, accuracy: Float = 5f, point: GeoPoint = here) =
        WalkFix(point, timeMs = 1_000_000L + second * 1000L, accuracyM = accuracy, speedMps = speed)

    /** Una lectura cada 2 s durante [seconds] segundos, siempre a [speed] m/s. */
    private fun walk(sampler: WalkSampler, speed: Double, seconds: Int, startAt: Int = 0) {
        for (t in 0..seconds step 2) sampler.add(fix(startAt + t, speed))
    }

    @Test
    fun walkingAtAConstantSpeedGivesThatPace() {
        val sampler = WalkSampler()
        walk(sampler, speed = 1.5, seconds = 60)

        val session = sampler.session()!!
        assertEquals(60.0, session.seconds, 0.001)
        assertEquals(90.0, session.meters, 0.001)
        assertEquals(1.5, session.paceMps, 0.001)
    }

    @Test
    fun standingStillOrRunningDoesNotCountAsWalking() {
        val sampler = WalkSampler()
        walk(sampler, speed = 0.1, seconds = 120)
        walk(sampler, speed = 4.0, seconds = 120, startAt = 200)

        assertNull(sampler.session())
    }

    @Test
    fun stopsAtACrossingAreLeftOutOfThePace() {
        val sampler = WalkSampler()
        walk(sampler, speed = 1.4, seconds = 40)
        // 30 s parado esperando el semáforo
        walk(sampler, speed = 0.0, seconds = 30, startAt = 42)
        walk(sampler, speed = 1.4, seconds = 40, startAt = 74)

        val session = sampler.session()!!
        assertEquals(1.4, session.paceMps, 0.001)
    }

    @Test
    fun readingsWithABadAccuracyAreIgnored() {
        val sampler = WalkSampler()
        for (t in 0..60 step 2) sampler.add(fix(t, speed = 1.5, accuracy = 80f))

        assertNull(sampler.session())
    }

    @Test
    fun aLongSilenceBetweenReadingsIsNotCounted() {
        val sampler = WalkSampler()
        sampler.add(fix(0, 1.5))
        // El GPS no dio nada durante 5 minutos: no se sabe qué hizo el estudiante
        sampler.add(fix(300, 1.5))

        assertNull(sampler.session())
    }

    @Test
    fun withoutASpeedFromTheGpsTheSpeedComesFromTheDistanceBetweenReadings() {
        val sampler = WalkSampler()
        // 1 grado de latitud son 111 195 m: 0.0000135 grados son unos 1.5 m, y en 1 s da 1.5 m/s
        var point = here
        sampler.add(fix(0, null, point = point))
        for (t in 1..40) {
            point = GeoPoint(point.latitude + 0.0000135, point.longitude)
            sampler.add(fix(t, null, point = point))
        }

        val session = sampler.session()!!
        assertEquals(1.5, session.paceMps, 0.01)
    }

    @Test
    fun aVeryShortWalkIsNotEnoughToLearn() {
        val sampler = WalkSampler()
        walk(sampler, speed = 1.5, seconds = 20)

        assertNull(sampler.session())
    }

    @Test
    fun theFirstWalkWeighsHalfTheSecondAThirdAndThenTheWeightStaysAt30Percent() {
        val fast = WalkSession(meters = 180.0, seconds = 100.0) // 1.8 m/s

        val first = WalkPace.learn(LearnedPace.Initial, fast)
        assertEquals(1.5, first.mps, 0.0001) // 1.2 * 0.5 + 1.8 * 0.5
        assertEquals(1, first.walks)

        val second = WalkPace.learn(first, fast)
        assertEquals(1.5 * (2.0 / 3.0) + 1.8 / 3.0, second.mps, 0.0001)

        val third = WalkPace.learn(second, fast)
        assertEquals(second.mps * 0.7 + 1.8 * 0.3, third.mps, 0.0001)

        val fourth = WalkPace.learn(third, fast)
        assertEquals(third.mps * 0.7 + 1.8 * 0.3, fourth.mps, 0.0001)
        assertEquals(4, fourth.walks)
    }

    @Test
    fun theLearnedPaceMovesTowardsTheStudentAndFollowsAChangeOfHabit() {
        var learned = LearnedPace.Initial
        repeat(6) { learned = WalkPace.learn(learned, WalkSession(150.0, 100.0)) } // 1.5 m/s
        assertEquals(1.5, learned.mps, 0.05)

        // El estudiante ahora camina más despacio (con muletas, cargando cosas): el ritmo baja poco a poco
        val before = learned.mps
        repeat(3) { learned = WalkPace.learn(learned, WalkSession(90.0, 100.0)) } // 0.9 m/s
        assertTrue(learned.mps < before)
        assertTrue(learned.mps > 0.9)
    }

    @Test
    fun aLearnedPaceNeverLeavesTheAllowedRange() {
        val tooFast = WalkSession(meters = 400.0, seconds = 100.0)
        var learned = LearnedPace(WalkPace.MAX_LEARNED_MPS, 10)
        repeat(5) { learned = WalkPace.learn(learned, tooFast) }
        assertEquals(WalkPace.MAX_LEARNED_MPS, learned.mps, 0.0001)

        val tooSlow = WalkSession(meters = 30.0, seconds = 100.0)
        learned = LearnedPace(WalkPace.MIN_LEARNED_MPS, 10)
        repeat(5) { learned = WalkPace.learn(learned, tooSlow) }
        assertEquals(WalkPace.MIN_LEARNED_MPS, learned.mps, 0.0001)
    }

    @Test
    fun theCompassShowsFewerMinutesToAFastWalker() {
        val from = GeoPoint(4.6015, -74.0660)
        val to = GeoPoint(4.6015, -74.0630) // unos 332 m al este
        val fixed = Bearing.plan(from, to, radiusMeters = 30.0)
        val fast = Bearing.plan(from, to, radiusMeters = 30.0, speedMps = 1.8)

        assertNotNull(fixed)
        assertEquals(Bearing.walkMinutes(fixed.meters, 1.2), fixed.walkMinutes)
        assertTrue(fast.walkMinutes < fixed.walkMinutes)
        assertEquals(Bearing.walkMinutes(fast.meters, 1.8), fast.walkMinutes)
    }
}
