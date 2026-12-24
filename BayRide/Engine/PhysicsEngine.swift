import Foundation

/// Cycling physics engine implementing the Martin et al. (1998) road power equation
/// with altitude-adjusted air density, surface rolling resistance, and inertia.
enum PhysicsEngine {
    static let gravity: Double = 9.80665
    static let seaLevelAirDensity: Double = 1.225
    static let airDensityScaleHeightMeters: Double = 8500.0
    static let drivetrainEfficiency: Double = 0.975
    static let rotationalInertiaMassKg: Double = 0.15
    static let maxSpeedMPS: Double = 28.0 // ~62.6 mph safety cap

    static func airDensity(elevationMeters: Double) -> Double {
        seaLevelAirDensity * exp(-max(-200.0, elevationMeters) / airDensityScaleHeightMeters)
    }

    static func resistiveForce(
        speedMPS: Double,
        gradePercent: Double,
        elevationMeters: Double,
        crr: Double,
        totalMassKg: Double,
        cda: Double,
        headwindMPS: Double = 0.0
    ) -> Double {
        let clampedGrade = max(-25.0, min(30.0, gradePercent))
        let theta = atan(clampedGrade / 100.0)
        let fGravity = totalMassKg * gravity * sin(theta)
        let fRolling = speedMPS > 0.05 ? totalMassKg * gravity * crr * cos(theta) : 0.0
        let rho = airDensity(elevationMeters: elevationMeters)
        let vAir = speedMPS + headwindMPS
        let fAero = 0.5 * rho * cda * vAir * abs(vAir)
        return fGravity + fRolling + fAero
    }

    /// Integrates rider velocity forward by `dt` seconds.
    /// Handles standing starts, climbing, flat cruising, and coasting downhill cleanly.
    static func integrateSpeed(
        currentSpeedMPS: Double,
        powerWatts: Double,
        gradePercent: Double,
        elevationMeters: Double,
        crr: Double,
        totalMassKg: Double,
        cda: Double,
        dt: Double,
        headwindMPS: Double = 0.0
    ) -> Double {
        guard dt > 0 else { return currentSpeedMPS }
        let clampedPower = max(0.0, powerWatts)
        let subSteps = max(1, Int(ceil(dt / 0.025)))
        let h = dt / Double(subSteps)
        let effectiveMass = max(35.0, totalMassKg) + rotationalInertiaMassKg
        let pWheel = clampedPower * drivetrainEfficiency

        var v = max(0.0, currentSpeedMPS)
        for _ in 0..<subSteps {
            let fResist = resistiveForce(
                speedMPS: v,
                gradePercent: gradePercent,
                elevationMeters: elevationMeters,
                crr: crr,
                totalMassKg: totalMassKg,
                cda: cda,
                headwindMPS: headwindMPS
            )
            // Floor denominator speed during launch to avoid division-by-zero impulse
            let propulsiveForce: Double
            if pWheel <= 0.01 {
                propulsiveForce = 0.0
            } else {
                let effectiveV = max(v, 1.5)
                propulsiveForce = pWheel / effectiveV
            }
            let accel = (propulsiveForce - fResist) / effectiveMass
            v = min(maxSpeedMPS, max(0.0, v + accel * h))

            // If stationary and not enough forward force to overcome slope/rolling resistance, stay stopped
            if v < 0.01 && pWheel <= 0.01 && gradePercent >= 0 {
                v = 0.0
            }
        }
        return v
    }

    /// Solves the steady-state equilibrium speed for constant power and grade via bisection.
    static func steadyStateSpeed(
        powerWatts: Double,
        gradePercent: Double,
        elevationMeters: Double = 0.0,
        crr: Double = SurfaceType.pavedSmooth.crr,
        totalMassKg: Double = 83.5,
        cda: Double = 0.32,
        headwindMPS: Double = 0.0
    ) -> Double {
        let pWheel = max(0.0, powerWatts) * drivetrainEfficiency
        if pWheel <= 0.01 && gradePercent >= 0 {
            return 0.0
        }
        var lo = 0.01
        var hi = 40.0
        for _ in 0..<60 {
            let mid = (lo + hi) * 0.5
            let pReq = resistiveForce(
                speedMPS: mid,
                gradePercent: gradePercent,
                elevationMeters: elevationMeters,
                crr: crr,
                totalMassKg: totalMassKg,
                cda: cda,
                headwindMPS: headwindMPS
            ) * mid
            if pReq < pWheel {
                lo = mid
            } else {
                hi = mid
            }
        }
        return min(maxSpeedMPS, (lo + hi) * 0.5)
    }

    /// Standard metabolic expenditure approximation for cycling (~23.9% gross efficiency):
    /// 1 Watt * 1 second = 1 Joule mechanical ≈ 0.001 kcal metabolic.
    static func calorieIncrement(powerWatts: Double, heartRateBPM: Int?, dt: Double) -> Double {
        guard dt > 0 else { return 0 }
        if powerWatts > 5.0 {
            return (powerWatts * dt) / 1000.0
        }
        // Baseline resting/coasting expenditure when riding with active HR
        if let hr = heartRateBPM, hr > 60 {
            return (1.2 / 60.0) * dt
        }
        return 0.0
    }
}
