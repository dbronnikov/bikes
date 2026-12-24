package com.bayride.app.engine

import com.bayride.app.model.SurfaceType
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Cycling physics engine implementing the Martin et al. (1998) road power equation
 * with altitude-adjusted air density, surface rolling resistance, and inertia.
 */
object PhysicsEngine {
    const val gravity: Double = 9.80665
    const val seaLevelAirDensity: Double = 1.225
    const val airDensityScaleHeightMeters: Double = 8500.0
    const val drivetrainEfficiency: Double = 0.975
    const val rotationalInertiaMassKg: Double = 0.15
    const val maxSpeedMPS: Double = 28.0 // ~62.6 mph safety cap

    fun airDensity(elevationMeters: Double): Double =
        seaLevelAirDensity * exp(-max(-200.0, elevationMeters) / airDensityScaleHeightMeters)

    fun resistiveForce(
        speedMPS: Double,
        gradePercent: Double,
        elevationMeters: Double,
        crr: Double,
        totalMassKg: Double,
        cda: Double,
        headwindMPS: Double = 0.0
    ): Double {
        val clampedGrade = gradePercent.coerceIn(-25.0, 30.0)
        val theta = atan(clampedGrade / 100.0)
        val fGravity = totalMassKg * gravity * sin(theta)
        val fRolling = if (speedMPS > 0.05) totalMassKg * gravity * crr * cos(theta) else 0.0
        val rho = airDensity(elevationMeters = elevationMeters)
        val vAir = speedMPS + headwindMPS
        val fAero = 0.5 * rho * cda * vAir * abs(vAir)
        return fGravity + fRolling + fAero
    }

    /**
     * Integrates rider velocity forward by [dt] seconds.
     * Handles standing starts, climbing, flat cruising, and coasting downhill cleanly.
     */
    fun integrateSpeed(
        currentSpeedMPS: Double,
        powerWatts: Double,
        gradePercent: Double,
        elevationMeters: Double,
        crr: Double,
        totalMassKg: Double,
        cda: Double,
        dt: Double,
        headwindMPS: Double = 0.0
    ): Double {
        if (dt <= 0.0) return currentSpeedMPS
        val clampedPower = max(0.0, powerWatts)
        val subSteps = max(1, ceil(dt / 0.025).toInt())
        val h = dt / subSteps.toDouble()
        val effectiveMass = max(35.0, totalMassKg) + rotationalInertiaMassKg
        val pWheel = clampedPower * drivetrainEfficiency

        var v = max(0.0, currentSpeedMPS)
        repeat(subSteps) {
            val fResist = resistiveForce(
                speedMPS = v,
                gradePercent = gradePercent,
                elevationMeters = elevationMeters,
                crr = crr,
                totalMassKg = totalMassKg,
                cda = cda,
                headwindMPS = headwindMPS
            )
            // Floor denominator speed during launch to avoid division-by-zero impulse
            val propulsiveForce = if (pWheel <= 0.01) {
                0.0
            } else {
                val effectiveV = max(v, 1.5)
                pWheel / effectiveV
            }
            val accel = (propulsiveForce - fResist) / effectiveMass
            v = min(maxSpeedMPS, max(0.0, v + accel * h))

            // If stationary and not enough forward force to overcome slope/rolling resistance, stay stopped
            if (v < 0.01 && pWheel <= 0.01 && gradePercent >= 0.0) {
                v = 0.0
            }
        }
        return v
    }

    /**
     * Solves the steady-state equilibrium speed for constant power and grade via bisection.
     */
    fun steadyStateSpeed(
        powerWatts: Double,
        gradePercent: Double,
        elevationMeters: Double = 0.0,
        crr: Double = SurfaceType.pavedSmooth.crr,
        totalMassKg: Double = 83.5,
        cda: Double = 0.32,
        headwindMPS: Double = 0.0
    ): Double {
        val pWheel = max(0.0, powerWatts) * drivetrainEfficiency
        if (pWheel <= 0.01 && gradePercent >= 0.0) {
            return 0.0
        }
        var lo = 0.01
        var hi = 40.0
        repeat(60) {
            val mid = (lo + hi) * 0.5
            val pReq = resistiveForce(
                speedMPS = mid,
                gradePercent = gradePercent,
                elevationMeters = elevationMeters,
                crr = crr,
                totalMassKg = totalMassKg,
                cda = cda,
                headwindMPS = headwindMPS
            ) * mid
            if (pReq < pWheel) {
                lo = mid
            } else {
                hi = mid
            }
        }
        return min(maxSpeedMPS, (lo + hi) * 0.5)
    }

    /**
     * Standard metabolic expenditure approximation for cycling (~23.9% gross efficiency):
     * 1 Watt * 1 second = 1 Joule mechanical ~= 0.001 kcal metabolic.
     */
    fun calorieIncrement(powerWatts: Double, heartRateBPM: Int?, dt: Double): Double {
        if (dt <= 0.0) return 0.0
        if (powerWatts > 5.0) {
            return (powerWatts * dt) / 1000.0
        }
        // Baseline resting/coasting expenditure when riding with active HR
        if (heartRateBPM != null && heartRateBPM > 60) {
            return (1.2 / 60.0) * dt
        }
        return 0.0
    }
}
