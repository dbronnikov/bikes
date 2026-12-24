package com.bayride.app.world3d

import com.bayride.app.engine.RouteEngine
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Lightweight immutable 3D vector for right-handed ENU world coordinates (+X East, +Y Up, -Z North).
 */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun unaryMinus() = Vec3(-x, -y, -z)

    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z

    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun lengthSquared(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSquared())

    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else Vec3(0f, 1f, 0f)
    }

    fun lerp(o: Vec3, t: Float): Vec3 = Vec3(
        x + (o.x - x) * t,
        y + (o.y - y) * t,
        z + (o.z - z) * t
    )

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UP = Vec3(0f, 1f, 0f)
    }
}

/**
 * Column-major 4x4 matrix utilities matching OpenGL ES `mat4` memory layout.
 */
object Mat4 {
    fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    fun perspective(vfovRad: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1f / tan(vfovRad * 0.5f)
        val nf = 1f / (near - far)
        return floatArrayOf(
            f / max(0.2f, aspect), 0f, 0f, 0f,
            0f, f, 0f, 0f,
            0f, 0f, (far + near) * nf, -1f,
            0f, 0f, (2f * far * near) * nf, 0f
        )
    }

    fun lookAt(eye: Vec3, target: Vec3, upHint: Vec3): FloatArray {
        val f = (target - eye).normalized()
        val s = f.cross(upHint).normalized()
        val u = s.cross(f)
        return floatArrayOf(
            s.x, u.x, -f.x, 0f,
            s.y, u.y, -f.y, 0f,
            s.z, u.z, -f.z, 0f,
            -s.dot(eye), -u.dot(eye), f.dot(eye), 1f
        )
    }

    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (col in 0 until 4) {
            val b0 = b[col * 4]
            val b1 = b[col * 4 + 1]
            val b2 = b[col * 4 + 2]
            val b3 = b[col * 4 + 3]
            out[col * 4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
            out[col * 4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
            out[col * 4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            out[col * 4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
        return out
    }

    /**
     * Builds a rigid basis transform matrix placing local (right, up, forward) at [origin].
     */
    fun fromBasis(origin: Vec3, right: Vec3, up: Vec3, forward: Vec3): FloatArray = floatArrayOf(
        right.x, right.y, right.z, 0f,
        up.x, up.y, up.z, 0f,
        forward.x, forward.y, forward.z, 0f,
        origin.x, origin.y, origin.z, 1f
    )

    fun translate(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        x, y, z, 1f
    )

    fun rotateX(rad: Float): FloatArray {
        val c = cos(rad)
        val s = sin(rad)
        return floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, c, s, 0f,
            0f, -s, c, 0f,
            0f, 0f, 0f, 1f
        )
    }

    fun rotateY(rad: Float): FloatArray {
        val c = cos(rad)
        val s = sin(rad)
        return floatArrayOf(
            c, 0f, -s, 0f,
            0f, 1f, 0f, 0f,
            s, 0f, c, 0f,
            0f, 0f, 0f, 1f
        )
    }

    fun rotateZ(rad: Float): FloatArray {
        val c = cos(rad)
        val s = sin(rad)
        return floatArrayOf(
            c, s, 0f, 0f,
            -s, c, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
    }

    fun scale(sx: Float, sy: Float, sz: Float): FloatArray = floatArrayOf(
        sx, 0f, 0f, 0f,
        0f, sy, 0f, 0f,
        0f, 0f, sz, 0f,
        0f, 0f, 0f, 1f
    )

    fun invert3x3TransposeOrIdentity(viewProj: FloatArray): FloatArray {
        // Not needed when sky ray-casting uses basis vectors directly
        return viewProj
    }
}

/**
 * Continuous pose along the 3D Catmull-Rom road spline.
 */
data class SplinePose(
    val distanceMeters: Double,
    val position: Vec3,
    val forward: Vec3,
    val right: Vec3,
    val up: Vec3,
    val headingDegrees: Double,
    val gradePercent: Double,
    val curvatureRadPerMeter: Float
)

data class SplineStation(
    val pose: SplinePose,
    val leftOffsets: DoubleArray,
    val leftElevations: DoubleArray,
    val rightOffsets: DoubleArray,
    val rightElevations: DoubleArray,
    val leftLandcover: WorldLandcover,
    val rightLandcover: WorldLandcover,
    val leftGuardrail: Boolean,
    val rightGuardrail: Boolean
)

data class WorldCameraFrame(
    val eye: Vec3,
    val target: Vec3,
    val up: Vec3,
    val forward: Vec3,
    val right: Vec3,
    val vfovRad: Float
)

/**
 * Smooth Catmull-Rom 3D road spline resampled every ~2.5m from a [WorldPack], supporting
 * O(log N) sub-meter evaluation and silky 60/120fps dead-reckoned progression.
 */
class World3DSpline private constructor(
    val stations: List<SplineStation>,
    val totalDistanceMeters: Double
) {
    fun sampleAt(distanceMeters: Double): SplinePose {
        if (stations.isEmpty()) {
            return SplinePose(
                distanceMeters = 0.0,
                position = Vec3.ZERO,
                forward = Vec3(0f, 0f, -1f),
                right = Vec3(1f, 0f, 0f),
                up = Vec3.UP,
                headingDegrees = 0.0,
                gradePercent = 0.0,
                curvatureRadPerMeter = 0f
            )
        }
        val clamped = distanceMeters.coerceIn(0.0, totalDistanceMeters)
        if (stations.size == 1 || clamped <= stations.first().pose.distanceMeters) {
            return stations.first().pose
        }
        if (clamped >= stations.last().pose.distanceMeters) {
            return stations.last().pose
        }

        var low = 0
        var high = stations.size - 1
        while (low + 1 < high) {
            val mid = (low + high) / 2
            if (stations[mid].pose.distanceMeters <= clamped) {
                low = mid
            } else {
                high = mid
            }
        }

        val a = stations[low].pose
        val b = stations[low + 1].pose
        val span = max(1e-4, b.distanceMeters - a.distanceMeters)
        val t = ((clamped - a.distanceMeters) / span).toFloat().coerceIn(0f, 1f)

        val pos = a.position.lerp(b.position, t)
        val fwd = a.forward.lerp(b.forward, t).normalized()
        val right = horizontalRight(fwd)
        val up = right.cross(fwd).normalized()
        val heading = RouteEngine.interpolateHeading(a.headingDegrees, b.headingDegrees, t.toDouble())
        val grade = a.gradePercent + (b.gradePercent - a.gradePercent) * t
        val curv = a.curvatureRadPerMeter + (b.curvatureRadPerMeter - a.curvatureRadPerMeter) * t

        return SplinePose(
            distanceMeters = clamped,
            position = pos,
            forward = fwd,
            right = right,
            up = up,
            headingDegrees = heading,
            gradePercent = grade,
            curvatureRadPerMeter = curv
        )
    }

    /**
     * Computes camera eye/target/up/vfov for `RoadPOV`, `RiderChase`, or `ScenicDrone`.
     */
    fun computeCameraFrame(
        distanceMeters: Double,
        speedMPS: Double,
        preset: WorldCameraPreset,
        elapsedSeconds: Double,
        userYawRad: Float,
        userPitchRad: Float,
        aspect: Float
    ): WorldCameraFrame {
        val riderPose = sampleAt(distanceMeters)
        // Look smoothly along road ahead so curves lead naturally into view
        val speedNorm = (speedMPS / 15.0).toFloat().coerceIn(0f, 1f)

        // Portrait phones use a slightly wider VFOV so the full road corridor and tall redwoods/towers
        // frame majestically without fisheye distortion (~58-65 deg vertical FOV).
        val baseVfovDeg = if (aspect < 1.0f) {
            58f + speedNorm * 6f
        } else {
            50f + speedNorm * 6f
        }
        val vfovRad = (baseVfovDeg * PI / 180.0).toFloat()

        // Subtle bicycle cornering bank (clamped +-4 deg)
        val bankRad = (riderPose.curvatureRadPerMeter * speedMPS.toFloat() * 0.45f)
            .coerceIn(-0.07f, 0.07f)

        val rawEye: Vec3
        val rawTarget: Vec3
        val nearEnd = distanceMeters >= totalDistanceMeters - 8.0
        when (preset) {
            WorldCameraPreset.RoadPOV -> {
                val laneOffset = riderPose.right * 1.10f
                rawEye = riderPose.position + laneOffset + Vec3(0f, 1.48f, 0f)
                rawTarget = if (nearEnd) {
                    rawEye + riderPose.forward * 26f - Vec3(0f, 0.16f, 0f)
                } else {
                    val lookPose = sampleAt(min(totalDistanceMeters, distanceMeters + 26.0))
                    lookPose.position + lookPose.right * 0.85f + Vec3(0f, 1.32f, 0f)
                }
            }

            WorldCameraPreset.RiderChase -> {
                val backPose = sampleAt(max(0.0, distanceMeters - 5.4))
                val laneOffset = riderPose.right * 1.10f
                // Offset camera slightly right so our hero 3D cyclist frames cleanly center-left,
                // 100% clear of the right-aligned Mini-Map PiP card in portrait mode!
                val backLane = backPose.right * 2.15f
                rawEye = backPose.position + backLane + Vec3(0f, 2.25f, 0f)
                rawTarget = if (nearEnd) {
                    riderPose.position + laneOffset + riderPose.forward * 18f + Vec3(0f, 1.05f, 0f)
                } else {
                    val lookPose = sampleAt(min(totalDistanceMeters, distanceMeters + 22.0))
                    lookPose.position + lookPose.right * 2.35f + Vec3(0f, 1.05f, 0f)
                }
            }

            WorldCameraPreset.ScenicDrone -> {
                val backPose = sampleAt(max(0.0, distanceMeters - 10.5))
                // Frame the animated 3D rider cyclist prominently ABOVE the bottom HUD and clear left of Mini-Map PiP
                val sway = 1.6f + sin(elapsedSeconds * 0.30).toFloat() * 1.3f
                rawEye = backPose.position + backPose.right * sway + Vec3(0f, 5.6f, 0f)
                rawTarget = if (nearEnd) {
                    riderPose.position + riderPose.right * 1.4f + riderPose.forward * 10f + Vec3(0f, 1.25f, 0f)
                } else {
                    val lookPose = sampleAt(min(totalDistanceMeters, distanceMeters + 10.5))
                    lookPose.position + lookPose.right * 1.4f + Vec3(0f, 1.25f, 0f)
                }
            }
        }

        // Apply optional user drag-to-look yaw/pitch around the camera forward vector
        var lookVec = (rawTarget - rawEye)
        val lookDist = max(1f, lookVec.length())
        var lookDir = lookVec.normalized()
        if (kotlin.math.abs(userYawRad) > 0.001f || kotlin.math.abs(userPitchRad) > 0.001f) {
            val cosY = cos(userYawRad)
            val sinY = sin(userYawRad)
            val rx = lookDir.x * cosY + lookDir.z * sinY
            val rz = -lookDir.x * sinY + lookDir.z * cosY
            val ry = (lookDir.y + userPitchRad * 0.85f).coerceIn(-0.75f, 0.75f)
            lookDir = Vec3(rx, ry, rz).normalized()
        }
        val finalTarget = rawEye + lookDir * lookDist

        // Roll up-vector subtly for cornering bank (only in RoadPOV & RiderChase)
        val bankWeight = if (preset == WorldCameraPreset.ScenicDrone) 0f else bankRad
        val rightBase = horizontalRight(lookDir)
        val upBase = rightBase.cross(lookDir).normalized()
        val rolledUp = (upBase * cos(bankWeight) + rightBase * sin(bankWeight)).normalized()
        val finalRight = lookDir.cross(rolledUp).normalized()

        return WorldCameraFrame(
            eye = rawEye,
            target = finalTarget,
            up = rolledUp,
            forward = lookDir,
            right = finalRight,
            vfovRad = vfovRad
        )
    }

    companion object {
        const val RESAMPLE_STEP_METERS = 2.5

        /**
         * Right-handed ENU local coordinates from (lat, lon, elev) relative to (originLat, originLon).
         */
        fun enuFromLatLon(
            lat: Double,
            lon: Double,
            elevationMeters: Double,
            originLat: Double,
            originLon: Double
        ): Vec3 {
            val cosLat = cos(originLat * PI / 180.0)
            val x = ((lon - originLon) * 111_320.0 * cosLat).toFloat()
            val y = elevationMeters.toFloat()
            val z = (-(lat - originLat) * 111_320.0).toFloat()
            return Vec3(x, y, z)
        }

        /**
         * Compass heading (0=N, 90=E) to ENU forward unit vector in XZ plane: (sin h, 0, -cos h).
         */
        fun forwardFromHeading(headingDegrees: Double): Vec3 {
            val h = headingDegrees * PI / 180.0
            return Vec3(sin(h).toFloat(), 0f, (-cos(h)).toFloat()).normalized()
        }

        /**
         * Horizontal perpendicular right vector for a 3D forward vector in ENU (+Y up).
         */
        fun horizontalRight(forward: Vec3): Vec3 {
            val r = Vec3(-forward.z, 0f, forward.x)
            val len = r.length()
            return if (len > 1e-5f) Vec3(r.x / len, 0f, r.z / len) else Vec3(1f, 0f, 0f)
        }

        fun deadReckonDistance(
            anchorDistanceMeters: Double,
            speedMPS: Double,
            elapsedSeconds: Double,
            totalRouteDistanceMeters: Double,
            isPaused: Boolean
        ): Double {
            val maxD = max(0.0, totalRouteDistanceMeters)
            if (isPaused || speedMPS <= 0.05 || elapsedSeconds <= 0.0) {
                return anchorDistanceMeters.coerceIn(0.0, maxD)
            }
            val maxLead = max(2.0, speedMPS * 0.35)
            val delta = (speedMPS * elapsedSeconds).coerceIn(0.0, maxLead)
            return (anchorDistanceMeters + delta).coerceIn(0.0, maxD)
        }

        /**
         * Builds a Catmull-Rom smoothed 3D road spline resampled every [stepMeters] (default 2.5m).
         */
        fun fromWorldPack(pack: WorldPack, stepMeters: Double = RESAMPLE_STEP_METERS): World3DSpline {
            val src = pack.corridorSamples
            if (src.isEmpty()) {
                return World3DSpline(emptyList(), 0.0)
            }
            if (src.size == 1) {
                val s = src[0]
                val fwd = forwardFromHeading(s.headingDegrees)
                val right = horizontalRight(fwd)
                val station = SplineStation(
                    pose = SplinePose(
                        distanceMeters = s.distanceMeters,
                        position = Vec3(s.x.toFloat(), s.y.toFloat(), s.z.toFloat()),
                        forward = fwd,
                        right = right,
                        up = Vec3.UP,
                        headingDegrees = s.headingDegrees,
                        gradePercent = s.gradePercent,
                        curvatureRadPerMeter = 0f
                    ),
                    leftOffsets = s.leftOffsets.toDoubleArray(),
                    leftElevations = s.leftElevations.toDoubleArray(),
                    rightOffsets = s.rightOffsets.toDoubleArray(),
                    rightElevations = s.rightElevations.toDoubleArray(),
                    leftLandcover = s.leftLandcover,
                    rightLandcover = s.rightLandcover,
                    leftGuardrail = s.leftGuardrail,
                    rightGuardrail = s.rightGuardrail
                )
                return World3DSpline(listOf(station), s.distanceMeters)
            }

            val totalDist = max(0.0, src.last().distanceMeters)
            val positions = ArrayList<Vec3>()
            val distances = ArrayList<Double>()
            val grades = ArrayList<Double>()
            val leftOffs = ArrayList<DoubleArray>()
            val leftElevs = ArrayList<DoubleArray>()
            val rightOffs = ArrayList<DoubleArray>()
            val rightElevs = ArrayList<DoubleArray>()
            val leftLC = ArrayList<WorldLandcover>()
            val rightLC = ArrayList<WorldLandcover>()
            val leftGR = ArrayList<Boolean>()
            val rightGR = ArrayList<Boolean>()

            val defaultLeftOffsets = doubleArrayOf(-10.0, -25.0, -60.0, -130.0, -260.0, -450.0)
            val defaultRightOffsets = doubleArrayOf(10.0, 25.0, 60.0, 130.0, 260.0, 450.0)

            var segIdx = 0
            var d = 0.0
            while (d <= totalDist + 0.01) {
                val clampedD = min(d, totalDist)
                while (segIdx < src.size - 2 && src[segIdx + 1].distanceMeters < clampedD) {
                    segIdx++
                }
                val s0 = src[max(0, segIdx - 1)]
                val s1 = src[segIdx]
                val s2 = src[min(src.lastIndex, segIdx + 1)]
                val s3 = src[min(src.lastIndex, segIdx + 2)]

                val segLen = max(1e-4, s2.distanceMeters - s1.distanceMeters)
                val t = ((clampedD - s1.distanceMeters) / segLen).coerceIn(0.0, 1.0)
                val tf = t.toFloat()

                val p = Vec3(
                    catmullRom(s0.x.toFloat(), s1.x.toFloat(), s2.x.toFloat(), s3.x.toFloat(), tf),
                    catmullRom(s0.y.toFloat(), s1.y.toFloat(), s2.y.toFloat(), s3.y.toFloat(), tf),
                    catmullRom(s0.z.toFloat(), s1.z.toFloat(), s2.z.toFloat(), s3.z.toFloat(), tf)
                )
                positions.add(p)
                distances.add(clampedD)
                grades.add(s1.gradePercent + (s2.gradePercent - s1.gradePercent) * t)

                val lOff = if (s1.leftOffsets.isNotEmpty()) s1.leftOffsets.toDoubleArray() else defaultLeftOffsets
                val rOff = if (s1.rightOffsets.isNotEmpty()) s1.rightOffsets.toDoubleArray() else defaultRightOffsets
                leftOffs.add(lOff)
                rightOffs.add(rOff)
                leftElevs.add(lerpElevationProfile(s1.leftElevations, s2.leftElevations, t, lOff.size, p.y.toDouble()))
                rightElevs.add(lerpElevationProfile(s1.rightElevations, s2.rightElevations, t, rOff.size, p.y.toDouble()))
                leftLC.add(if (t < 0.5) s1.leftLandcover else s2.leftLandcover)
                rightLC.add(if (t < 0.5) s1.rightLandcover else s2.rightLandcover)
                leftGR.add(s1.leftGuardrail || (t > 0.5 && s2.leftGuardrail))
                rightGR.add(s1.rightGuardrail || (t > 0.5 && s2.rightGuardrail))

                if (clampedD >= totalDist) break
                d += stepMeters
                if (d > totalDist && clampedD < totalDist - 0.25) {
                    d = totalDist
                }
            }

            // Compute exact 3D tangents, headings, normals, and signed curvature along the resampled spline
            val n = positions.size
            val headings = DoubleArray(n)
            val forwards = Array(n) { Vec3(0f, 0f, -1f) }
            for (i in 0 until n) {
                val prev = positions[max(0, i - 1)]
                val next = positions[min(n - 1, i + 1)]
                val diff = next - prev
                val fwd = if (diff.lengthSquared() > 1e-6f) diff.normalized() else Vec3(0f, 0f, -1f)
                forwards[i] = fwd
                // Compass heading: 0 = -Z (North), 90 = +X (East)
                headings[i] = RouteEngine.normalizeDegrees(atan2(fwd.x.toDouble(), (-fwd.z).toDouble()) * 180.0 / PI)
            }

            val stations = ArrayList<SplineStation>(n)
            for (i in 0 until n) {
                val iPrev = max(0, i - 2)
                val iNext = min(n - 1, i + 2)
                val spanD = max(1.0, distances[iNext] - distances[iPrev])
                val dHeadingRad = RouteEngine.angularDeltaDegrees(headings[iPrev], headings[iNext]) * PI / 180.0
                val curvature = (dHeadingRad / spanD).toFloat().coerceIn(-0.08f, 0.08f)

                val fwd = forwards[i]
                val right = horizontalRight(fwd)
                val up = right.cross(fwd).normalized()

                stations.add(
                    SplineStation(
                        pose = SplinePose(
                            distanceMeters = distances[i],
                            position = positions[i],
                            forward = fwd,
                            right = right,
                            up = up,
                            headingDegrees = headings[i],
                            gradePercent = grades[i],
                            curvatureRadPerMeter = curvature
                        ),
                        leftOffsets = leftOffs[i],
                        leftElevations = leftElevs[i],
                        rightOffsets = rightOffs[i],
                        rightElevations = rightElevs[i],
                        leftLandcover = leftLC[i],
                        rightLandcover = rightLC[i],
                        leftGuardrail = leftGR[i],
                        rightGuardrail = rightGR[i]
                    )
                )
            }

            return World3DSpline(stations = stations, totalDistanceMeters = totalDist)
        }

        private fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
            val t2 = t * t
            val t3 = t2 * t
            return 0.5f * (
                (2f * p1) +
                    (-p0 + p2) * t +
                    (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                    (-p0 + 3f * p1 - 3f * p2 + p3) * t3
                )
        }

        private fun lerpElevationProfile(
            a: List<Double>,
            b: List<Double>,
            t: Double,
            count: Int,
            fallbackY: Double
        ): DoubleArray {
            val out = DoubleArray(count)
            for (i in 0 until count) {
                val va = a.getOrNull(i) ?: fallbackY
                val vb = b.getOrNull(i) ?: va
                out[i] = va + (vb - va) * t
            }
            return out
        }
    }
}
