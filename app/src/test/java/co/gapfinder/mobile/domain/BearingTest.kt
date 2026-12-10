package co.gapfinder.mobile.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cálculos de la brújula: distancia, rumbo, ángulo de la flecha y tiempo caminando. */
class BearingTest {
    private val origin = GeoPoint(0.0, 0.0)

    @Test
    fun oneDegreeOfLatitudeIsAbout111Km() {
        assertEquals(111_195.0, Bearing.distanceMeters(origin, GeoPoint(1.0, 0.0)), 1.0)
    }

    @Test
    fun theBearingFollowsTheFourCardinalPoints() {
        assertEquals(0.0, Bearing.initialBearing(origin, GeoPoint(1.0, 0.0)), 0.001)
        assertEquals(90.0, Bearing.initialBearing(origin, GeoPoint(0.0, 1.0)), 0.001)
        assertEquals(180.0, Bearing.initialBearing(origin, GeoPoint(-1.0, 0.0)), 0.001)
        assertEquals(270.0, Bearing.initialBearing(origin, GeoPoint(0.0, -1.0)), 0.001)
    }

    @Test
    fun theArrowTurnsFromWhereThePhonePoints() {
        // Edificio al norte (10°) y teléfono mirando a 350°: la flecha gira 20° a la derecha
        assertEquals(20.0, Bearing.arrowAngle(bearing = 10.0, heading = 350.0), 0.001)
        assertEquals(340.0, Bearing.arrowAngle(bearing = 350.0, heading = 10.0), 0.001)
        assertEquals(0.0, Bearing.arrowAngle(bearing = 90.0, heading = 90.0), 0.001)
    }

    @Test
    fun smoothingCrossesNorthWithoutAFullTurn() {
        val mixed = Bearing.smooth(previous = 359.0, next = 1.0, alpha = 0.5)
        assertTrue("got $mixed", mixed < 0.5 || mixed > 359.5)
        assertEquals(42.0, Bearing.smooth(previous = null, next = 42.0, alpha = 0.2), 0.001)
    }

    @Test
    fun theShortestDifferenceBetweenTwoAnglesCrossesNorth() {
        assertEquals(2.0, Bearing.angleDelta(359.0, 1.0), 0.001)
        assertEquals(90.0, Bearing.angleDelta(0.0, 270.0), 0.001)
        assertEquals(0.5, Bearing.angleDelta(10.0, 10.5), 0.001)
    }

    @Test
    fun walkingTimeIsRoundedUp() {
        assertEquals(0, Bearing.walkMinutes(0.0))
        assertEquals(2, Bearing.walkMinutes(144.0)) // 120 s
        assertEquals(3, Bearing.walkMinutes(145.0))
        // Con otro ritmo (el aprendido del estudiante) cambia el tiempo: 144 m a 1.8 m/s son 80 s
        assertEquals(2, Bearing.walkMinutes(144.0, 1.8))
        assertEquals(3, Bearing.walkMinutes(144.0, 0.8)) // 180 s
    }

    @Test
    fun insideTheRadiusOfTheBuildingMeansArrived() {
        val building = GeoPoint(4.60453, -74.06579)
        val nextDoor = GeoPoint(4.60470, -74.06579) // unos 19 m al norte
        val far = GeoPoint(4.60900, -74.06579) // unos 500 m al norte

        val near = Bearing.plan(nextDoor, building, radiusMeters = 28.3)
        assertTrue(near.arrived)
        assertEquals(0, near.walkMinutes)

        val away = Bearing.plan(far, building, radiusMeters = 28.3)
        assertFalse(away.arrived)
        assertEquals(180.0, away.bearing, 0.5) // el edificio queda al sur
        assertEquals(7, away.walkMinutes)
    }

    @Test
    fun cardinalNamesWrapAroundNorth() {
        assertEquals("north", Bearing.cardinal(350.0))
        assertEquals("north", Bearing.cardinal(10.0))
        assertEquals("south-east", Bearing.cardinal(135.0))
        assertEquals("west", Bearing.cardinal(-90.0))
    }

    @Test
    fun distanceTextUsesMetersOrKilometers() {
        assertEquals("35 m", Bearing.distanceText(35.4))
        assertEquals("1.2 km", Bearing.distanceText(1234.0))
    }
}
