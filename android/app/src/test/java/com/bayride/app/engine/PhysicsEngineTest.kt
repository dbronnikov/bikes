package com.bayride.app.engine

import com.bayride.app.model.SurfaceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhysicsEngineTest {
    @Test
    fun flatSteadyStateSpeedAt250W() {
        val speedMPS = PhysicsEngine.steadyStateSpeed(
            powerWatts = 250.0,
            gradePercent = 0.0,
            elevationMeters = 0.0,
            crr = SurfaceType.pavedSmooth.crr,
            totalMassKg = 83.5,
            cda = 0.32
        )
        val speedKMH = speedMPS * 3.6
        assertTrue("Expected > 34 km/h, got $speedKMH", speedKMH > 34.0)
        assertTrue("Expected < 40 km/h, got $speedKMH", speedKMH < 40.0)
    }

    @Test
    fun climbingSteadyStateSpeedAt8Percent250W() {
        val speedMPS = PhysicsEngine.steadyStateSpeed(
            powerWatts = 250.0,
            gradePercent = 8.0,
            elevationMeters = 200.0,
            crr = SurfaceType.pavedSmooth.crr,
            totalMassKg = 83.5,
            cda = 0.32
        )
        val speedKMH = speedMPS * 3.6
        assertTrue("Expected > 11 km/h, got $speedKMH", speedKMH > 11.0)
        assertTrue("Expected < 16 km/h, got $speedKMH", speedKMH < 16.0)
    }

    @Test
    fun downhillCoastingAcceleratesFromRest() {
        var speed = 0.0
        repeat(100) { // 10 seconds
            speed = PhysicsEngine.integrateSpeed(
                currentSpeedMPS = speed,
                powerWatts = 0.0,
                gradePercent = -6.0,
                elevationMeters = 150.0,
                crr = SurfaceType.pavedSmooth.crr,
                totalMassKg = 83.5,
                cda = 0.32,
                dt = 0.1
            )
        }
        assertTrue("Expected speed > 4 m/s, got $speed", speed > 4.0)
    }

    @Test
    fun gravelIsSlowerThanSmoothAsphalt() {
        val paved = PhysicsEngine.steadyStateSpeed(
            powerWatts = 220.0,
            gradePercent = 0.0,
            crr = SurfaceType.pavedSmooth.crr,
            totalMassKg = 83.5,
            cda = 0.32
        )
        val gravel = PhysicsEngine.steadyStateSpeed(
            powerWatts = 220.0,
            gradePercent = 0.0,
            crr = SurfaceType.gravel.crr,
            totalMassKg = 83.5,
            cda = 0.32
        )
        assertTrue("Expected gravel ($gravel) < paved ($paved)", gravel < paved)
    }

    @Test
    fun altitudeIncreasesSpeedDueToLowerAirDensity() {
        val seaLevel = PhysicsEngine.steadyStateSpeed(
            powerWatts = 280.0,
            gradePercent = 0.0,
            elevationMeters = 0.0,
            crr = SurfaceType.pavedSmooth.crr,
            totalMassKg = 83.5,
            cda = 0.32
        )
        val diabloAltitude = PhysicsEngine.steadyStateSpeed(
            powerWatts = 280.0,
            gradePercent = 0.0,
            elevationMeters = 1173.0,
            crr = SurfaceType.pavedSmooth.crr,
            totalMassKg = 83.5,
            cda = 0.32
        )
        assertTrue("Expected altitude ($diabloAltitude) > sea level ($seaLevel)", diabloAltitude > seaLevel)
        assertTrue(PhysicsEngine.airDensity(1173.0) < PhysicsEngine.airDensity(0.0))
    }

    @Test
    fun zeroPowerUphillFromRestStaysStoppedAndMaxSpeedCapped() {
        val stopped = PhysicsEngine.integrateSpeed(
            currentSpeedMPS = 0.0,
            powerWatts = 0.0,
            gradePercent = 5.0,
            elevationMeters = 0.0,
            crr = SurfaceType.pavedSmooth.crr,
            totalMassKg = 83.5,
            cda = 0.32,
            dt = 1.0
        )
        assertEquals(0.0, stopped, 0.0001)
        assertEquals(0.0, PhysicsEngine.steadyStateSpeed(0.0, 5.0), 0.0001)

        val capped = PhysicsEngine.steadyStateSpeed(
            powerWatts = 3000.0,
            gradePercent = -15.0,
            elevationMeters = 0.0,
            crr = SurfaceType.pavedSmooth.crr,
            totalMassKg = 83.5,
            cda = 0.32
        )
        assertEquals(PhysicsEngine.maxSpeedMPS, capped, 0.0001)

        val unchanged = PhysicsEngine.integrateSpeed(
            currentSpeedMPS = 7.5,
            powerWatts = 200.0,
            gradePercent = 0.0,
            elevationMeters = 0.0,
            crr = SurfaceType.pavedSmooth.crr,
            totalMassKg = 83.5,
            cda = 0.32,
            dt = 0.0
        )
        assertEquals(7.5, unchanged, 0.0001)
    }

    @Test
    fun calorieIncrementFollowsPowerAndBaselineHr() {
        assertEquals(0.25, PhysicsEngine.calorieIncrement(250.0, 150, 1.0), 0.0001)
        assertEquals(0.02, PhysicsEngine.calorieIncrement(0.0, 120, 1.0), 0.0001)
        assertEquals(0.0, PhysicsEngine.calorieIncrement(0.0, 55, 1.0), 0.0001)
        assertEquals(0.0, PhysicsEngine.calorieIncrement(0.0, null, 1.0), 0.0001)
        assertEquals(0.0, PhysicsEngine.calorieIncrement(250.0, 150, -0.5), 0.0001)
    }
}
