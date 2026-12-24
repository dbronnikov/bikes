package com.bayride.app.world3d

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interleaved static/terrain/landmark vertex buffer: 10 floats per vertex
 * `[posX, posY, posZ, normX, normY, normZ, colorR, colorG, colorB, matType]`.
 * `matType`: 0 = terrain, 1 = fixtures/guardrails/arch, 2 = landmark metal/concrete, 3 = foliage/bark, 4 = glowing accent.
 */
class StaticMeshData(
    val vertices: FloatArray,
    val indices: IntArray
) {
    val vertexCount: Int get() = vertices.size / STRIDE_FLOATS
    val indexCount: Int get() = indices.size

    companion object {
        const val STRIDE_FLOATS = 10
        const val STRIDE_BYTES = STRIDE_FLOATS * 4
    }
}

/**
 * Crowned 3D road ribbon vertex buffer: 9 floats per vertex
 * `[posX, posY, posZ, normX, normY, normZ, uMetersAcross, vMetersAlong, gradePercent]`.
 */
class RoadMeshData(
    val vertices: FloatArray,
    val indices: IntArray
) {
    val vertexCount: Int get() = vertices.size / STRIDE_FLOATS
    val indexCount: Int get() = indices.size

    companion object {
        const val STRIDE_FLOATS = 9
        const val STRIDE_BYTES = STRIDE_FLOATS * 4
    }
}

/**
 * Water surface vertex buffer: 6 floats per vertex `[posX, posY, posZ, normX, normY, normZ]`.
 */
class WaterMeshData(
    val vertices: FloatArray,
    val indices: IntArray
) {
    val vertexCount: Int get() = vertices.size / STRIDE_FLOATS
    val indexCount: Int get() = indices.size

    companion object {
        const val STRIDE_FLOATS = 6
        const val STRIDE_BYTES = STRIDE_FLOATS * 4
    }
}

/**
 * Hardware-instanced scenery batch (`8 floats/instance`: `posX, posY, posZ, scale, yawRad, tintR, tintG, tintB`).
 */
class InstancedSceneryBatch(
    val name: String,
    val archetype: StaticMeshData,
    val instances: FloatArray
) {
    val instanceCount: Int get() = instances.size / INSTANCE_STRIDE_FLOATS

    companion object {
        const val INSTANCE_STRIDE_FLOATS = 8
        const val INSTANCE_STRIDE_BYTES = INSTANCE_STRIDE_FLOATS * 4
    }
}

/**
 * Articulated 3D cyclist parts shared by both the live rider (3rd-person) and virtual pacer ghost.
 */
class CyclistPartMeshes(
    val bikeFrame: StaticMeshData,
    val wheel: StaticMeshData,
    val torsoAndHead: StaticMeshData,
    val upperLeg: StaticMeshData,
    val lowerLeg: StaticMeshData
)

/**
 * Complete offline-built GPU geometry package for a route's 3D world.
 */
class World3DSceneGeometry(
    val pack: WorldPack,
    val spline: World3DSpline,
    val terrainMesh: StaticMeshData,
    val roadMesh: RoadMeshData,
    val fixturesAndLandmarksMesh: StaticMeshData,
    val waterMesh: WaterMeshData,
    val sceneryBatches: List<InstancedSceneryBatch>,
    val cyclistMeshes: CyclistPartMeshes,
    val roadHalfWidthMeters: Float
)

/**
 * Pure JVM procedural & real-DEM 3D geometry builder for BayRide's OpenGL ES 3.0 World Engine.
 * Guarantees:
 * - Watertight terrain-to-road shoulder stitching (zero floating gaps, zero terrain poke-through).
 * - Strict road + hairpin clearance for all instanced trees, bushes, and hillside buildings.
 * - Authentic Bay Area landmarks (Golden Gate Bridge, Sutro Tower, SF Skyline, Lick Observatory, Dam).
 */
object World3DGeometryBuilder {
    const val SHOULDER_WIDTH_METERS = 0.75f
    const val ROAD_CROWN_METERS = 0.055f
    const val MIN_SCENERY_CLEARANCE_OUTSIDE_ROAD = 3.2f

    fun buildScene(pack: WorldPack): World3DSceneGeometry {
        val spline = World3DSpline.fromWorldPack(pack)
        val roadHalfW = (pack.roadWidthMeters.toFloat() * 0.5f).coerceIn(2.0f, 5.5f)

        val (heightfield, terrainMesh) = buildWorldHeightfieldTerrain(pack, spline, roadHalfW)
        val roadMesh = buildCrownedRoadRibbon(spline, roadHalfW)
        val fixturesMesh = buildFixturesAndLandmarks(pack, spline, roadHalfW)
        val waterMesh = buildWaterPlane(pack, spline)
        val sceneryBatches = buildInstancedScenery(pack, spline, roadHalfW, heightfield)
        val cyclistMeshes = buildCyclistMeshes()

        return World3DSceneGeometry(
            pack = pack,
            spline = spline,
            terrainMesh = terrainMesh,
            roadMesh = roadMesh,
            fixturesAndLandmarksMesh = fixturesMesh,
            waterMesh = waterMesh,
            sceneryBatches = sceneryBatches,
            cyclistMeshes = cyclistMeshes,
            roadHalfWidthMeters = roadHalfW
        )
    }

    // ─── 1. Fold-Free 2D World-Space DEM Heightfield + Watertight Road Apron ───

    internal class WorldHeightfield(
        val minX: Float,
        val minZ: Float,
        val dx: Float,
        val dz: Float,
        val nx: Int,
        val nz: Int,
        val heights: FloatArray
    ) {
        /**
         * Exact barycentric triangle height matching `hfIndices` diagonal split `(i00-i10-i01)` / `(i01-i10-i11)`
         * where `i01 = (iz, ix+1)` (+X) and `i10 = (iz+1, ix)` (+Z).
         */
        fun sampleY(wx: Float, wz: Float): Float {
            val fx = ((wx - minX) / dx).coerceIn(0f, (nx - 1.001f))
            val fz = ((wz - minZ) / dz).coerceIn(0f, (nz - 1.001f))
            val ix = fx.toInt().coerceIn(0, nx - 2)
            val iz = fz.toInt().coerceIn(0, nz - 2)
            val tx = fx - ix
            val tz = fz - iz
            val h00 = heights[iz * nx + ix]
            val hX = heights[iz * nx + (ix + 1)]
            val hZ = heights[(iz + 1) * nx + ix]
            val hXZ = heights[(iz + 1) * nx + (ix + 1)]
            return if (tx + tz <= 1f) {
                h00 + (hX - h00) * tx + (hZ - h00) * tz
            } else {
                hXZ + (hZ - hXZ) * (1f - tx) + (hX - hXZ) * (1f - tz)
            }
        }

        fun sampleFootprintMinY(wx: Float, wz: Float, radius: Float): Float {
            var m = sampleY(wx, wz)
            if (radius > 0.1f) {
                m = min(m, sampleY(wx + radius, wz))
                m = min(m, sampleY(wx - radius, wz))
                m = min(m, sampleY(wx, wz + radius))
                m = min(m, sampleY(wx, wz - radius))
            }
            return m
        }
    }

    private fun buildWorldHeightfieldTerrain(
        pack: WorldPack,
        spline: World3DSpline,
        roadHalfW: Float
    ): Pair<WorldHeightfield, StaticMeshData> {
        val stations = spline.stations
        if (stations.size < 2) {
            val emptyHf = WorldHeightfield(0f, 0f, 1f, 1f, 2, 2, FloatArray(4))
            return emptyHf to StaticMeshData(FloatArray(0), IntArray(0))
        }

        // Compute route XZ bounds + generous DEM terrain surround
        var rMinX = Float.MAX_VALUE
        var rMaxX = -Float.MAX_VALUE
        var rMinZ = Float.MAX_VALUE
        var rMaxZ = -Float.MAX_VALUE
        for (st in stations) {
            val p = st.pose.position
            if (p.x < rMinX) rMinX = p.x
            if (p.x > rMaxX) rMaxX = p.x
            if (p.z < rMinZ) rMinZ = p.z
            if (p.z > rMaxZ) rMaxZ = p.z
        }
        val pad = 560f
        val minX = rMinX - pad
        val maxX = rMaxX + pad
        val minZ = rMinZ - pad
        val maxZ = rMaxZ + pad

        val nx = 128
        val nz = 128
        val dx = max(4f, (maxX - minX) / (nx - 1))
        val dz = max(4f, (maxZ - minZ) / (nz - 1))
        val count = nx * nz

        val sumH = FloatArray(count)
        val sumW = FloatArray(count)
        val cellLc = IntArray(count) { -1 }
        val cellLcBestDist = FloatArray(count) { Float.MAX_VALUE }
        val landcovers = WorldLandcover.entries

        fun splatPoint(wx: Float, wy: Float, wz: Float, lcOrd: Int, weight: Float) {
            val fx = (wx - minX) / dx
            val fz = (wz - minZ) / dz
            val ix = kotlin.math.floor(fx.toDouble()).toInt()
            val iz = kotlin.math.floor(fz.toDouble()).toInt()
            val tx = fx - ix
            val tz = fz - iz
            for (oz in 0..1) {
                val gz = iz + oz
                if (gz < 0 || gz >= nz) continue
                val wzf = if (oz == 0) (1f - tz) else tz
                for (ox in 0..1) {
                    val gx = ix + ox
                    if (gx < 0 || gx >= nx) continue
                    val wxf = if (ox == 0) (1f - tx) else tx
                    val bw = wxf * wzf * weight
                    if (bw <= 1e-4f) continue
                    val idx = gz * nx + gx
                    sumH[idx] += wy * bw
                    sumW[idx] += bw
                    val d2 = (gx - fx) * (gx - fx) + (gz - fz) * (gz - fz)
                    if (d2 < cellLcBestDist[idx]) {
                        cellLcBestDist[idx] = d2
                        cellLc[idx] = lcOrd
                    }
                }
            }
        }

        // 1. Splat all real DEM corridor sample points into the 2D heightfield
        for (s in pack.corridorSamples) {
            val fwd = World3DSpline.forwardFromHeading(s.headingDegrees)
            val right = World3DSpline.horizontalRight(fwd)
            val px = s.x.toFloat()
            val py = s.y.toFloat()
            val pz = s.z.toFloat()
            splatPoint(px, py - 0.30f, pz, s.leftLandcover.ordinal, 5.0f)
            for (k in s.leftOffsets.indices) {
                val off = s.leftOffsets[k].toFloat()
                val ey = s.leftElevations.getOrElse(k) { s.y }.toFloat()
                splatPoint(px + right.x * off, ey, pz + right.z * off, s.leftLandcover.ordinal, 1.4f)
            }
            for (k in s.rightOffsets.indices) {
                val off = s.rightOffsets[k].toFloat()
                val ey = s.rightElevations.getOrElse(k) { s.y }.toFloat()
                splatPoint(px + right.x * off, ey, pz + right.z * off, s.rightLandcover.ordinal, 1.4f)
            }
        }
        // Reinforce dense spline roadbed samples along curves
        for (i in stations.indices step 3) {
            val st = stations[i]
            val p = st.pose.position
            splatPoint(p.x, p.y - 0.30f, p.z, st.leftLandcover.ordinal, 4.0f)
        }

        // 2. Initialize known cells & diffuse smoothly across sparse gaps (fast 28-pass flood-fill)
        val heights = FloatArray(count)
        val known = BooleanArray(count)
        for (i in 0 until count) {
            if (sumW[i] > 0f) {
                heights[i] = sumH[i] / sumW[i]
                known[i] = true
            }
        }
        val nextH = heights.copyOf()
        val nextKnown = known.copyOf()
        val nextLc = cellLc.copyOf()
        for (pass in 0 until 28) {
            var anyUnknown = false
            for (gz in 0 until nz) {
                val row = gz * nx
                for (gx in 0 until nx) {
                    val idx = row + gx
                    if (known[idx]) continue
                    anyUnknown = true
                    var acc = 0f
                    var cnt = 0
                    var inheritedLc = -1
                    for (dzN in -1..1) {
                        val ngz = gz + dzN
                        if (ngz < 0 || ngz >= nz) continue
                        val nRow = ngz * nx
                        for (dxN in -1..1) {
                            if (dxN == 0 && dzN == 0) continue
                            val ngx = gx + dxN
                            if (ngx < 0 || ngx >= nx) continue
                            val nIdx = nRow + ngx
                            if (known[nIdx]) {
                                acc += heights[nIdx]
                                cnt++
                                if (inheritedLc < 0 && cellLc[nIdx] >= 0) inheritedLc = cellLc[nIdx]
                            }
                        }
                    }
                    if (cnt > 0) {
                        nextH[idx] = acc / cnt
                        nextKnown[idx] = true
                        if (inheritedLc >= 0) nextLc[idx] = inheritedLc
                    }
                }
            }
            System.arraycopy(nextH, 0, heights, 0, count)
            System.arraycopy(nextKnown, 0, known, 0, count)
            System.arraycopy(nextLc, 0, cellLc, 0, count)
            if (!anyUnknown) break
        }
        // Fallback default for any far corner cell still unfilled
        val fallbackY = stations.first().pose.position.y
        val defaultLcOrd = stations.first().leftLandcover.ordinal
        for (i in 0 until count) {
            if (!known[i]) heights[i] = fallbackY - 25f
            if (cellLc[i] < 0) cellLc[i] = defaultLcOrd
        }

        // 3. Gentle organic smoothing passes (keeps real mountain silhouettes while removing DEM grid steps)
        val smoothBuf = FloatArray(count)
        for (pass in 0 until 3) {
            for (gz in 0 until nz) {
                val row = gz * nx
                for (gx in 0 until nx) {
                    val idx = row + gx
                    if (gx == 0 || gx == nx - 1 || gz == 0 || gz == nz - 1) {
                        smoothBuf[idx] = heights[idx]
                    } else {
                        val avg = (heights[idx - 1] + heights[idx + 1] + heights[idx - nx] + heights[idx + nx]) * 0.25f
                        smoothBuf[idx] = heights[idx] * 0.65f + avg * 0.35f
                    }
                }
            }
            System.arraycopy(smoothBuf, 0, heights, 0, count)
        }

        // 4. O(1) Road-Corridor Carve: guarantees ZERO terrain triangles EVER poke above ANY road or switchback leg!
        val cellDiag = sqrt(dx * dx + dz * dz)
        val carveInnerR = max(roadHalfW + 3.5f, cellDiag * 0.88f)
        val carveOuterR = carveInnerR + max(18f, cellDiag * 0.90f)
        val hashCell = max(20f, carveOuterR * 0.55f)
        val roadGrid = HashMap<Long, MutableList<Vec3>>(stations.size / 2)
        fun roadKey(cx: Int, cz: Int): Long = (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)
        for (i in stations.indices step 2) {
            val rp = stations[i].pose.position
            val cx = kotlin.math.floor((rp.x / hashCell).toDouble()).toInt()
            val cz = kotlin.math.floor((rp.z / hashCell).toDouble()).toInt()
            roadGrid.getOrPut(roadKey(cx, cz)) { ArrayList(4) }.add(rp)
        }
        run {
            val rp = stations.last().pose.position
            val cx = kotlin.math.floor((rp.x / hashCell).toDouble()).toInt()
            val cz = kotlin.math.floor((rp.z / hashCell).toDouble()).toInt()
            roadGrid.getOrPut(roadKey(cx, cz)) { ArrayList(4) }.add(rp)
        }

        val searchCells = max(1, kotlin.math.ceil((carveOuterR / hashCell).toDouble()).toInt())
        val waterDrop = if (pack.hasOceanWater) pack.waterLevelMeters.toFloat() - 24f else Float.NaN
        var minRouteRoadY = Float.POSITIVE_INFINITY
        for (st in stations) {
            if (st.pose.position.y < minRouteRoadY) minRouteRoadY = st.pose.position.y
        }
        val waterEnvelopes = pack.waterBodies.map { wb ->
            val belowEntireRoute = wb.elevationMeters.toFloat() < minRouteRoadY - 3.0f
            val effRx = wb.radiusX.toFloat() * (if (belowEntireRoute) 2.55f else 1.05f)
            val effRz = wb.radiusZ.toFloat() * (if (belowEntireRoute) 1.35f else 1.05f)
            val waterSurfY = wb.elevationMeters.toFloat() + (if (belowEntireRoute) 1.4f else 0.4f)
            WaterEnvelope(wb.centerX.toFloat(), wb.centerZ.toFloat(), effRx, effRz, wb.elevationMeters.toFloat(), waterSurfY)
        }

        for (gz in 0 until nz) {
            val wz = minZ + gz * dz
            val cz = kotlin.math.floor((wz / hashCell).toDouble()).toInt()
            val row = gz * nx
            for (gx in 0 until nx) {
                val wx = minX + gx * dx
                val idx = row + gx

                // Taper outer grid perimeter gently toward ocean/valley horizon so edges never float
                val edgeDist = min(min(gx, nx - 1 - gx), min(gz, nz - 1 - gz))
                if (edgeDist < 5) {
                    val edgeT = edgeDist / 5f
                    val targetRim = if (pack.hasOceanWater) min(heights[idx] - 18f, waterDrop) else heights[idx] - 32f
                    heights[idx] = targetRim + (heights[idx] - targetRim) * edgeT
                }

                // Query ALL nearby road points across the ENTIRE route (handles hairpins & figure-8 switchbacks!)
                val cx = kotlin.math.floor((wx / hashCell).toDouble()).toInt()
                var bestDistSq = carveOuterR * carveOuterR
                var nearestRoadY = Float.NaN
                var minInnerRoadY = Float.POSITIVE_INFINITY
                val innerSq = carveInnerR * carveInnerR
                for (dzC in -searchCells..searchCells) {
                    for (dxC in -searchCells..searchCells) {
                        val bucket = roadGrid[roadKey(cx + dxC, cz + dzC)] ?: continue
                        for (k in bucket.indices) {
                            val rp = bucket[k]
                            val ddx = wx - rp.x
                            val ddz = wz - rp.z
                            val d2 = ddx * ddx + ddz * ddz
                            if (d2 <= innerSq && rp.y < minInnerRoadY) {
                                minInnerRoadY = rp.y
                            }
                            if (d2 < bestDistSq) {
                                bestDistSq = d2
                                nearestRoadY = rp.y
                            }
                        }
                    }
                }
                if (minInnerRoadY < Float.POSITIVE_INFINITY) {
                    val targetRoadbedY = minInnerRoadY - 0.34f
                    heights[idx] = heights[idx].coerceIn(minInnerRoadY - 3.6f, targetRoadbedY)
                } else {
                    if (!nearestRoadY.isNaN()) {
                        val d = sqrt(bestDistSq)
                        val targetRoadbedY = nearestRoadY - 0.34f
                        if (d < carveOuterR) {
                            val t = ((d - carveInnerR) / (carveOuterR - carveInnerR)).coerceIn(0f, 1f)
                            val smoothT = t * t * (3f - 2f * t)
                            val maxAllowed = targetRoadbedY + (heights[idx] - targetRoadbedY) * smoothT
                            if (heights[idx] > maxAllowed) {
                                heights[idx] = maxAllowed
                            }
                        }
                    }
                    // Carve flat reservoir lake basins cleanly below water surface so animated Fresnel water shines!
                    for (env in waterEnvelopes) {
                        val nxE = (wx - env.cx) / max(10f, env.rx)
                        val nzE = (wz - env.cz) / max(10f, env.rz)
                        val r2 = nxE * nxE + nzE * nzE
                        if (r2 <= 1.0f) {
                            val isWaterCell = cellLc[idx] == WorldLandcover.water.ordinal
                            val lowBasin = heights[idx] <= env.rawElev + 6.2f
                            if (isWaterCell || lowBasin) {
                                val roadSafe = nearestRoadY.isNaN() || env.waterSurfY < nearestRoadY - 2.2f
                                if (roadSafe) {
                                    val basinFloor = env.waterSurfY - 3.6f
                                    val shoreT = if (isWaterCell) 1f else ((env.rawElev + 6.2f - heights[idx]) / 3.2f).coerceIn(0f, 1f)
                                    val edgeFade = ((1.0f - r2) * 4f).coerceIn(0f, 1f)
                                    val blend = shoreT * edgeFade
                                    heights[idx] = heights[idx] + (basinFloor - heights[idx]) * blend
                                    if (blend > 0.25f) {
                                        cellLc[idx] = WorldLandcover.bayShore.ordinal
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val heightfield = WorldHeightfield(minX, minZ, dx, dz, nx, nz, heights)

        // 5. Build heightfield vertex & index buffers with exact central-difference normals + slope rock shading
        val hfVerts = FloatArray(count * StaticMeshData.STRIDE_FLOATS)
        for (gz in 0 until nz) {
            val wz = minZ + gz * dz
            val row = gz * nx
            for (gx in 0 until nx) {
                val wx = minX + gx * dx
                val idx = row + gx
                val hy = heights[idx]

                val hL = heights[row + max(0, gx - 1)]
                val hR = heights[row + min(nx - 1, gx + 1)]
                val hD = heights[max(0, gz - 1) * nx + gx]
                val hU = heights[min(nz - 1, gz + 1) * nx + gx]
                val spanX = if (gx == 0 || gx == nx - 1) dx else 2f * dx
                val spanZ = if (gz == 0 || gz == nz - 1) dz else 2f * dz
                val dhdx = (hR - hL) / spanX
                val dhdz = (hU - hD) / spanZ
                val n = Vec3(-dhdx, 1f, -dhdz).normalized()
                val slope = sqrt(dhdx * dhdx + dhdz * dhdz)

                val lc = landcovers[cellLc[idx].coerceIn(0, landcovers.lastIndex)]
                val rgb = landcoverTerrainColor(lc, pack.biome, hy, slope, wx, wz)

                val base = idx * StaticMeshData.STRIDE_FLOATS
                hfVerts[base] = wx
                hfVerts[base + 1] = hy
                hfVerts[base + 2] = wz
                hfVerts[base + 3] = n.x
                hfVerts[base + 4] = n.y
                hfVerts[base + 5] = n.z
                hfVerts[base + 6] = rgb[0]
                hfVerts[base + 7] = rgb[1]
                hfVerts[base + 8] = rgb[2]
                hfVerts[base + 9] = 0f // terrain
            }
        }

        val hfIndices = IntArray((nx - 1) * (nz - 1) * 6)
        var ptr = 0
        for (gz in 0 until nz - 1) {
            for (gx in 0 until nx - 1) {
                val i00 = gz * nx + gx
                val i10 = (gz + 1) * nx + gx
                val i01 = gz * nx + (gx + 1)
                val i11 = (gz + 1) * nx + (gx + 1)
                // CCW upward (+Y) winding: (i10 - i00) x (i01 - i00) = +Z x +X = +Y
                hfIndices[ptr++] = i00
                hfIndices[ptr++] = i10
                hfIndices[ptr++] = i01
                hfIndices[ptr++] = i01
                hfIndices[ptr++] = i10
                hfIndices[ptr++] = i11
            }
        }

        // 6. Narrow watertight roadside embankment apron (+-6.5m max -> NEVER folds on hairpins) sealing road edge to heightfield
        val apronRows = ArrayList<Int>(stations.size / 2 + 2)
        var rIdx = 0
        while (rIdx < stations.size) {
            apronRows.add(rIdx)
            rIdx += 2
        }
        if (apronRows.last() != stations.lastIndex) apronRows.add(stations.lastIndex)

        val shoulderDist = roadHalfW + SHOULDER_WIDTH_METERS
        val outerApron = shoulderDist + 3.2f
        val apronCols = 4 // [-outerApron, -shoulderDist, +shoulderDist, +outerApron]
        val apronVCount = apronRows.size * apronCols
        val apronVerts = FloatArray(apronVCount * StaticMeshData.STRIDE_FLOATS)
        val lats = floatArrayOf(-outerApron, -shoulderDist, shoulderDist, outerApron)
        val yDrops = floatArrayOf(-1.6f, -0.045f, -0.045f, -1.6f)

        for (r in apronRows.indices) {
            val st = stations[apronRows[r]]
            val p = st.pose.position
            val right = st.pose.right
            for (c in 0 until apronCols) {
                val lat = lats[c]
                val wx = p.x + right.x * lat
                val wz = p.z + right.z * lat
                val hfY = heightfield.sampleY(wx, wz)
                var wy = if (c == 0 || c == 3) min(p.y - 0.55f, hfY - 0.45f) else p.y + yDrops[c]
                // Ensure apron never pokes above any adjacent switchback/hairpin leg
                val acx = kotlin.math.floor((wx / hashCell).toDouble()).toInt()
                val acz = kotlin.math.floor((wz / hashCell).toDouble()).toInt()
                val checkR = roadHalfW + 1.2f
                val checkRSq = checkR * checkR
                for (dzC in -1..1) {
                    for (dxC in -1..1) {
                        val bucket = roadGrid[roadKey(acx + dxC, acz + dzC)] ?: continue
                        for (k in bucket.indices) {
                            val rp = bucket[k]
                            val ddx = wx - rp.x
                            val ddz = wz - rp.z
                            if (ddx * ddx + ddz * ddz < checkRSq && wy > rp.y - 0.06f) {
                                wy = rp.y - 0.06f
                            }
                        }
                    }
                }
                val lc = if (c < 2) st.leftLandcover else st.rightLandcover
                val rgb = landcoverTerrainColor(lc, pack.biome, wy, 0.12f, wx, wz)
                val base = (r * apronCols + c) * StaticMeshData.STRIDE_FLOATS
                apronVerts[base] = wx
                apronVerts[base + 1] = wy
                apronVerts[base + 2] = wz
                apronVerts[base + 3] = 0f
                apronVerts[base + 4] = 1f
                apronVerts[base + 5] = 0f
                apronVerts[base + 6] = rgb[0]
                apronVerts[base + 7] = rgb[1]
                apronVerts[base + 8] = rgb[2]
                apronVerts[base + 9] = 0f
            }
        }
        // Only connect left skirt (col 0..1) and right skirt (col 2..3), leaving center under roadbed open
        val apronIndices = IntArray((apronRows.size - 1) * 2 * 6)
        var aPtr = 0
        for (r in 0 until apronRows.size - 1) {
            for (pair in intArrayOf(0, 2)) {
                val i00 = count + r * apronCols + pair
                val i10 = count + (r + 1) * apronCols + pair
                val i01 = count + r * apronCols + pair + 1
                val i11 = count + (r + 1) * apronCols + pair + 1
                apronIndices[aPtr++] = i00; apronIndices[aPtr++] = i01; apronIndices[aPtr++] = i10
                apronIndices[aPtr++] = i01; apronIndices[aPtr++] = i11; apronIndices[aPtr++] = i10
            }
        }

        val combinedVerts = FloatArray(hfVerts.size + apronVerts.size)
        System.arraycopy(hfVerts, 0, combinedVerts, 0, hfVerts.size)
        System.arraycopy(apronVerts, 0, combinedVerts, hfVerts.size, apronVerts.size)

        val combinedIndices = IntArray(hfIndices.size + apronIndices.size)
        System.arraycopy(hfIndices, 0, combinedIndices, 0, hfIndices.size)
        System.arraycopy(apronIndices, 0, combinedIndices, hfIndices.size, apronIndices.size)

        return heightfield to StaticMeshData(combinedVerts, combinedIndices)
    }

    // ─── 2. Crowned 3D Road Ribbon ──────────────────────────────────────────────

    internal fun buildCrownedRoadRibbon(
        spline: World3DSpline,
        roadHalfW: Float
    ): RoadMeshData {
        val stations = spline.stations
        if (stations.size < 2) return RoadMeshData(FloatArray(0), IntArray(0))

        // 5 columns across the road for crisp crown + shoulder skirt blending seamlessly into terrain
        val shoulderOuter = roadHalfW + SHOULDER_WIDTH_METERS
        val latOffsets = floatArrayOf(-shoulderOuter, -roadHalfW, 0f, roadHalfW, shoulderOuter)
        val yOffsets = floatArrayOf(-0.045f, 0.015f, ROAD_CROWN_METERS, 0.015f, -0.045f)
        val cols = 5
        val rows = stations.size

        val verts = FloatArray(rows * cols * RoadMeshData.STRIDE_FLOATS)
        for (r in 0 until rows) {
            val pose = stations[r].pose
            val p = pose.position
            val right = pose.right
            val up = pose.up
            val vAlong = pose.distanceMeters.toFloat()
            val grade = pose.gradePercent.toFloat()

            for (c in 0 until cols) {
                val lat = latOffsets[c]
                val yOff = yOffsets[c]
                val base = (r * cols + c) * RoadMeshData.STRIDE_FLOATS
                verts[base] = p.x + right.x * lat + up.x * yOff
                verts[base + 1] = p.y + right.y * lat + up.y * yOff
                verts[base + 2] = p.z + right.z * lat + up.z * yOff
                verts[base + 3] = up.x
                verts[base + 4] = up.y
                verts[base + 5] = up.z
                verts[base + 6] = lat
                verts[base + 7] = vAlong
                verts[base + 8] = grade
            }
        }

        val indices = IntArray((rows - 1) * (cols - 1) * 6)
        var ptr = 0
        for (r in 0 until rows - 1) {
            for (c in 0 until cols - 1) {
                val i00 = r * cols + c
                val i10 = (r + 1) * cols + c
                val i01 = r * cols + (c + 1)
                val i11 = (r + 1) * cols + (c + 1)
                indices[ptr++] = i00
                indices[ptr++] = i01
                indices[ptr++] = i10
                indices[ptr++] = i01
                indices[ptr++] = i11
                indices[ptr++] = i10
            }
        }
        return RoadMeshData(verts, indices)
    }

    // ─── 3. Guardrails, Distance Posts, Start/Summit Arch & Iconic Landmarks ────

    private fun buildFixturesAndLandmarks(
        pack: WorldPack,
        spline: World3DSpline,
        roadHalfW: Float
    ): StaticMeshData {
        val builder = StaticMeshBuilder()
        val stations = spline.stations
        val railOffset = roadHalfW + SHOULDER_WIDTH_METERS + 0.15f

        // 3a. Guardrails & roadside delineator posts
        var lastPostDist = -100.0
        for (i in 0 until stations.size - 1) {
            val st0 = stations[i]
            val st1 = stations[i + 1]
            val p0 = st0.pose.position
            val p1 = st1.pose.position
            val r0 = st0.pose.right
            val r1 = st1.pose.right

            // Left guardrail
            if (st0.leftGuardrail && st1.leftGuardrail) {
                val a = p0 + r0 * (-railOffset) + Vec3(0f, 0.72f, 0f)
                val b = p1 + r1 * (-railOffset) + Vec3(0f, 0.72f, 0f)
                builder.addBeam(a, b, 0.08f, 0.28f, 0.72f, 0.75f, 0.79f, 1f)
                if (i % 2 == 0) {
                    val base = p0 + r0 * (-railOffset)
                    builder.addBox(base + Vec3(0f, 0.42f, 0f), 0.10f, 0.88f, 0.10f, 0f, 0.36f, 0.34f, 0.32f, 1f)
                }
            }
            // Right guardrail
            if (st0.rightGuardrail && st1.rightGuardrail) {
                val a = p0 + r0 * railOffset + Vec3(0f, 0.72f, 0f)
                val b = p1 + r1 * railOffset + Vec3(0f, 0.72f, 0f)
                builder.addBeam(a, b, 0.08f, 0.28f, 0.72f, 0.75f, 0.79f, 1f)
                if (i % 2 == 0) {
                    val base = p0 + r0 * railOffset
                    builder.addBox(base + Vec3(0f, 0.42f, 0f), 0.10f, 0.88f, 0.10f, 0f, 0.36f, 0.34f, 0.32f, 1f)
                }
            }

            // Roadside reflective delineator posts every 55m (adds crisp foreground speed sensation!)
            if (st0.pose.distanceMeters - lastPostDist >= 55.0) {
                lastPostDist = st0.pose.distanceMeters
                val postLat = roadHalfW + SHOULDER_WIDTH_METERS + 0.55f
                if (!st0.rightGuardrail) {
                    val baseR = p0 + r0 * postLat
                    builder.addBox(baseR + Vec3(0f, 0.50f, 0f), 0.10f, 1.0f, 0.06f, 0f, 0.92f, 0.94f, 0.96f, 1f)
                    builder.addBox(baseR + Vec3(0f, 0.86f, 0f), 0.12f, 0.14f, 0.08f, 0f, 1.0f, 0.62f, 0.12f, 4f)
                }
                if (!st0.leftGuardrail) {
                    val baseL = p0 + r0 * (-postLat)
                    builder.addBox(baseL + Vec3(0f, 0.50f, 0f), 0.10f, 1.0f, 0.06f, 0f, 0.92f, 0.94f, 0.96f, 1f)
                    builder.addBox(baseL + Vec3(0f, 0.86f, 0f), 0.12f, 0.14f, 0.08f, 0f, 0.0f, 0.85f, 1.0f, 4f)
                }
            }
        }

        // 3b. BayRide Start & Summit/Finish Gantry Arches
        if (spline.totalDistanceMeters > 80.0) {
            addGantryArch(builder, spline.sampleAt(22.0), roadHalfW, accentR = 0.0f, accentG = 0.86f, accentB = 1.0f)
            addGantryArch(builder, spline.sampleAt(spline.totalDistanceMeters - 15.0), roadHalfW, accentR = 0.22f, accentG = 0.92f, accentB = 0.52f)
        }

        // 3c. Iconic 3D Bay Area Landmarks
        for (lm in pack.landmarks) {
            addLandmark(builder, lm)
        }

        return builder.build()
    }

    private fun addGantryArch(
        builder: StaticMeshBuilder,
        pose: SplinePose,
        roadHalfW: Float,
        accentR: Float,
        accentG: Float,
        accentB: Float
    ) {
        val pillarOff = roadHalfW + SHOULDER_WIDTH_METERS + 0.65f
        val leftBase = pose.position + pose.right * (-pillarOff)
        val rightBase = pose.position + pose.right * pillarOff
        val yaw = (pose.headingDegrees * PI / 180.0).toFloat()

        // Carbon-slate twin pillars
        builder.addBox(leftBase + Vec3(0f, 2.8f, 0f), 0.42f, 5.6f, 0.42f, yaw, 0.10f, 0.14f, 0.20f, 1f)
        builder.addBox(rightBase + Vec3(0f, 2.8f, 0f), 0.42f, 5.6f, 0.42f, yaw, 0.10f, 0.14f, 0.20f, 1f)
        // Overhead truss banner
        val topCenter = pose.position + Vec3(0f, 5.55f, 0f)
        val span = pillarOff * 2f + 0.5f
        builder.addBeam(leftBase + Vec3(0f, 5.55f, 0f), rightBase + Vec3(0f, 5.55f, 0f), 0.42f, 0.72f, 0.10f, 0.14f, 0.20f, 1f)
        // Glowing cyan/emerald race strip
        builder.addBeam(leftBase + Vec3(0f, 5.20f, 0f), rightBase + Vec3(0f, 5.20f, 0f), 0.48f, 0.16f, accentR, accentG, accentB, 4f)
        builder.addBox(leftBase + Vec3(0f, 2.8f, 0f), 0.48f, 4.6f, 0.12f, yaw, accentR, accentG, accentB, 4f)
        builder.addBox(rightBase + Vec3(0f, 2.8f, 0f), 0.48f, 4.6f, 0.12f, yaw, accentR, accentG, accentB, 4f)
        @Suppress("UNUSED_VARIABLE")
        val unusedSpan = span + topCenter.y
    }

    private fun addLandmark(builder: StaticMeshBuilder, lm: WorldLandmark) {
        val rgb = parseHexColor(lm.primaryColorHex)
        val s = lm.scale.toFloat().coerceIn(0.25f, 4.0f)
        val yaw = (lm.yawDegrees * PI / 180.0).toFloat()
        val origin = Vec3(lm.x.toFloat(), lm.y.toFloat(), lm.z.toFloat())
        val cosY = cos(yaw)
        val sinY = sin(yaw)

        fun toWorld(lx: Float, ly: Float, lz: Float): Vec3 = Vec3(
            origin.x + (lx * cosY + lz * sinY) * s,
            origin.y + ly * s,
            origin.z + (-lx * sinY + lz * cosY) * s
        )

        when (lm.kind) {
            WorldLandmarkKind.suspensionBridge -> {
                // Iconic Golden Gate / Bay Bridge: twin Art Deco H-towers + catenary suspension cables + deck
                val mainSpan = 1280f
                val halfSpan = mainSpan * 0.5f
                val deckY = 67f
                val towerTopY = 227f
                val towerHalfW = 14f

                // Long bridge deck
                builder.addBeam(
                    toWorld(0f, deckY, -halfSpan * 1.45f),
                    toWorld(0f, deckY, halfSpan * 1.45f),
                    28f * s,
                    7f * s,
                    rgb[0] * 0.85f, rgb[1] * 0.85f, rgb[2] * 0.85f,
                    2f
                )

                // Twin stepped Art Deco H-towers at z = -halfSpan and z = +halfSpan
                for (tz in floatArrayOf(-halfSpan, halfSpan)) {
                    for (side in floatArrayOf(-towerHalfW, towerHalfW)) {
                        // Lower broad leg
                        builder.addBox(toWorld(side, 55f, tz), 10f * s, 110f * s, 14f * s, yaw, rgb[0], rgb[1], rgb[2], 2f)
                        // Mid stepped leg
                        builder.addBox(toWorld(side, 140f, tz), 8f * s, 72f * s, 11f * s, yaw, rgb[0], rgb[1], rgb[2], 2f)
                        // Upper pinnacle leg
                        builder.addBox(toWorld(side, 200f, tz), 6.5f * s, 56f * s, 9f * s, yaw, rgb[0], rgb[1], rgb[2], 2f)
                    }
                    // 4 iconic horizontal Art Deco cross-struts
                    for (cy in floatArrayOf(96f, 134f, 174f, 214f)) {
                        builder.addBeam(
                            toWorld(-towerHalfW, cy, tz),
                            toWorld(towerHalfW, cy, tz),
                            8f * s,
                            8.5f * s,
                            rgb[0] * 0.92f, rgb[1] * 0.92f, rgb[2] * 0.92f,
                            2f
                        )
                    }
                }

                // Parabolic catenary suspension cables + vertical suspenders on both sides
                val cableSegs = 20
                for (side in floatArrayOf(-towerHalfW, towerHalfW)) {
                    // Main span catenary
                    for (i in 0 until cableSegs) {
                        val t0 = i.toFloat() / cableSegs
                        val t1 = (i + 1).toFloat() / cableSegs
                        val z0 = -halfSpan + t0 * mainSpan
                        val z1 = -halfSpan + t1 * mainSpan
                        val u0 = (t0 - 0.5f) * 2f
                        val u1 = (t1 - 0.5f) * 2f
                        val y0 = deckY + 10f + (towerTopY - deckY - 10f) * (u0 * u0)
                        val y1 = deckY + 10f + (towerTopY - deckY - 10f) * (u1 * u1)
                        builder.addBeam(toWorld(side, y0, z0), toWorld(side, y1, z1), 2.8f * s, 2.8f * s, rgb[0], rgb[1], rgb[2], 2f)
                        if (i % 2 == 1) {
                            builder.addBeam(toWorld(side, deckY, z0), toWorld(side, y0, z0), 1.1f * s, 1.1f * s, rgb[0] * 0.8f, rgb[1] * 0.8f, rgb[2] * 0.8f, 2f)
                        }
                    }
                    // Side approach cables plunging from tower tops to anchorages
                    for (dir in floatArrayOf(-1f, 1f)) {
                        val zTower = dir * halfSpan
                        val zAnchor = dir * (halfSpan * 1.45f)
                        builder.addBeam(
                            toWorld(side, towerTopY, zTower),
                            toWorld(side, deckY + 6f, zAnchor),
                            2.8f * s,
                            2.8f * s,
                            rgb[0], rgb[1], rgb[2],
                            2f
                        )
                    }
                }
            }

            WorldLandmarkKind.radioTower -> {
                // Iconic 3-legged red-and-white Sutro Tower (298m tall)
                val baseR = 26f
                val waistY = 140f
                val topY = 235f
                val spireY = 298f
                val legAngles = floatArrayOf(0f, (2.0 * PI / 3.0).toFloat(), (4.0 * PI / 3.0).toFloat())
                val legBases = legAngles.map { a -> Vec3(cos(a) * baseR, 0f, sin(a) * baseR) }
                val legWaist = legAngles.map { a -> Vec3(cos(a) * 14f, waistY, sin(a) * 14f) }
                val legTop = legAngles.map { a -> Vec3(cos(a) * 19f, topY, sin(a) * 19f) }

                for (k in 0 until 3) {
                    val b = legBases[k]
                    val w = legWaist[k]
                    val t = legTop[k]
                    // Lower white/red leg
                    builder.addBeam(toWorld(b.x, b.y, b.z), toWorld(w.x, w.y, w.z), 4.5f * s, 4.5f * s, 0.94f, 0.94f, 0.94f, 2f)
                    // Upper red leg
                    builder.addBeam(toWorld(w.x, w.y, w.z), toWorld(t.x, t.y, t.z), 4.0f * s, 4.0f * s, rgb[0], rgb[1], rgb[2], 2f)
                    // Iconic 3 red-and-white pinnacle spires
                    builder.addBeam(toWorld(t.x, t.y, t.z), toWorld(t.x, spireY, t.z), 2.6f * s, 2.6f * s, 0.95f, 0.95f, 0.95f, 2f)
                    builder.addBox(toWorld(t.x, spireY + 3f, t.z), 4.5f * s, 4.5f * s, 4.5f * s, yaw, 1.0f, 0.18f, 0.12f, 4f)
                    // Triangular horizontal trusses
                    val next = (k + 1) % 3
                    builder.addBeam(toWorld(w.x, w.y, w.z), toWorld(legWaist[next].x, waistY, legWaist[next].z), 4f * s, 5f * s, rgb[0], rgb[1], rgb[2], 2f)
                    builder.addBeam(toWorld(t.x, t.y, t.z), toWorld(legTop[next].x, topY, legTop[next].z), 4.5f * s, 6f * s, 0.92f, 0.92f, 0.92f, 2f)
                }
            }

            WorldLandmarkKind.skylineCluster -> {
                // Downtown SF Skyline featuring Salesforce Tower, Transamerica Pyramid, & surrounding high-rises
                // Salesforce Tower (326m tapered glass obelisk)
                builder.addBox(toWorld(0f, 130f, 0f), 54f * s, 260f * s, 54f * s, yaw, 0.66f, 0.76f, 0.86f, 2f)
                builder.addBox(toWorld(0f, 290f, 0f), 40f * s, 72f * s, 40f * s, yaw, 0.78f, 0.86f, 0.94f, 2f)

                // Transamerica Pyramid (260m white spire)
                builder.addPyramid(toWorld(-180f, 0f, -120f), 56f * s, 260f * s, yaw, 0.94f, 0.93f, 0.90f, 2f)
                builder.addBox(toWorld(-180f, 90f, -120f), 74f * s, 120f * s, 18f * s, yaw, 0.88f, 0.87f, 0.84f, 2f)

                // Surrounding Financial District towers
                val towers = arrayOf(
                    floatArrayOf(-95f, 195f, -45f, 48f, 46f, 0.44f, 0.50f, 0.58f),
                    floatArrayOf(95f, 210f, 40f, 50f, 48f, 0.56f, 0.64f, 0.72f),
                    floatArrayOf(-260f, 165f, 35f, 44f, 44f, 0.50f, 0.55f, 0.62f),
                    floatArrayOf(185f, 175f, -85f, 46f, 46f, 0.42f, 0.48f, 0.56f),
                    floatArrayOf(-50f, 150f, 130f, 52f, 42f, 0.62f, 0.66f, 0.70f),
                    floatArrayOf(120f, 140f, 145f, 44f, 44f, 0.48f, 0.54f, 0.60f),
                    floatArrayOf(-165f, 135f, 110f, 48f, 42f, 0.58f, 0.60f, 0.64f),
                    floatArrayOf(260f, 155f, 50f, 44f, 44f, 0.52f, 0.58f, 0.66f)
                )
                for (t in towers) {
                    builder.addBox(
                        toWorld(t[0], t[1] * 0.5f, t[2]),
                        t[3] * s, t[1] * s, t[4] * s,
                        yaw, t[5], t[6], t[7], 2f
                    )
                }
            }

            WorldLandmarkKind.observatory -> {
                // Lick Observatory / Summit Beacon white hemispherical domes & wings
                builder.addBox(toWorld(0f, 10f, 0f), 64f * s, 20f * s, 24f * s, yaw, 0.94f, 0.93f, 0.90f, 2f)
                builder.addCylinder(toWorld(-18f, 20f, 0f), 14f * s, 14f * s, 14f * s, 12, 0.96f, 0.96f, 0.95f, 2f)
                builder.addHemisphere(toWorld(-18f, 34f, 0f), 14.5f * s, 12, 0.98f, 0.98f, 0.98f, 2f)
                builder.addCylinder(toWorld(20f, 20f, 0f), 10f * s, 10f * s, 11f * s, 10, 0.94f, 0.94f, 0.93f, 2f)
                builder.addHemisphere(toWorld(20f, 31f, 0f), 10.5f * s, 10, 0.96f, 0.96f, 0.96f, 2f)
            }

            WorldLandmarkKind.dam -> {
                // Curved concrete dam wall (Alpine Dam)
                builder.addBox(toWorld(0f, 20f, 0f), 110f * s, 44f * s, 18f * s, yaw, 0.72f, 0.73f, 0.71f, 2f)
                builder.addBox(toWorld(0f, 43f, 0f), 114f * s, 4f * s, 22f * s, yaw, 0.80f, 0.81f, 0.79f, 2f)
            }
        }
    }

    // ─── 4. Animated Specular Water Plane (Ocean / Bay / Reservoirs) ────────────

    private fun buildWaterPlane(pack: WorldPack, spline: World3DSpline): WaterMeshData {
        val verts = FloatArrayBuilder()
        val indices = IntArrayBuilder()

        fun addWaterQuad(cx: Float, cz: Float, y: Float, rx: Float, rz: Float) {
            val base = verts.size / WaterMeshData.STRIDE_FLOATS
            val grid = 12
            for (gz in 0..grid) {
                val vz = cz - rz + (2f * rz * gz / grid)
                for (gx in 0..grid) {
                    val vx = cx - rx + (2f * rx * gx / grid)
                    verts.add(vx); verts.add(y); verts.add(vz)
                    verts.add(0f); verts.add(1f); verts.add(0f)
                }
            }
            val rowStride = grid + 1
            for (gz in 0 until grid) {
                for (gx in 0 until grid) {
                    val i00 = base + gz * rowStride + gx
                    val i10 = base + (gz + 1) * rowStride + gx
                    val i01 = base + gz * rowStride + gx + 1
                    val i11 = base + (gz + 1) * rowStride + gx + 1
                    indices.add(i00); indices.add(i10); indices.add(i01)
                    indices.add(i01); indices.add(i10); indices.add(i11)
                }
            }
        }

        // Compute route center for giant horizon ocean/bay sheet
        var avgX = 0f
        var avgZ = 0f
        if (spline.stations.isNotEmpty()) {
            for (st in spline.stations) {
                avgX += st.pose.position.x
                avgZ += st.pose.position.z
            }
            avgX /= spline.stations.size
            avgZ /= spline.stations.size
        }

        var minRouteRoadY = Float.POSITIVE_INFINITY
        for (st in spline.stations) {
            if (st.pose.position.y < minRouteRoadY) minRouteRoadY = st.pose.position.y
        }

        if (pack.hasOceanWater) {
            addWaterQuad(avgX, avgZ, pack.waterLevelMeters.toFloat(), 18_000f, 18_000f)
        }
        for (wb in pack.waterBodies) {
            val belowEntireRoute = wb.elevationMeters.toFloat() < minRouteRoadY - 3.0f
            val effRx = wb.radiusX.toFloat() * (if (belowEntireRoute) 2.55f else 1.05f)
            val effRz = wb.radiusZ.toFloat() * (if (belowEntireRoute) 1.35f else 1.05f)
            val waterSurfY = wb.elevationMeters.toFloat() + (if (belowEntireRoute) 1.4f else 0.4f)
            addWaterQuad(
                wb.centerX.toFloat(),
                wb.centerZ.toFloat(),
                waterSurfY,
                effRx,
                effRz
            )
        }
        return WaterMeshData(verts.toFloatArray(), indices.toIntArray())
    }

    // ─── 5. Hardware-Instanced Biome Flora & Hillside Houses ────────────────────

    internal fun buildInstancedScenery(
        pack: WorldPack,
        spline: World3DSpline,
        roadHalfW: Float,
        heightfield: WorldHeightfield
    ): List<InstancedSceneryBatch> {
        val stations = spline.stations
        if (stations.size < 2) return emptyList()

        // Build an O(1) 2D spatial hash grid of road centerline points (every 5m) for instant clearance checks
        val minClearance = roadHalfW + MIN_SCENERY_CLEARANCE_OUTSIDE_ROAD
        val minClearanceSq = minClearance * minClearance
        val cellSize = max(14f, minClearance + 4f)
        val grid = HashMap<Long, MutableList<Vec3>>(stations.size / 2)

        fun cellKey(cx: Int, cz: Int): Long = (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)
        fun insertRoadPoint(rp: Vec3) {
            val cx = kotlin.math.floor((rp.x / cellSize).toDouble()).toInt()
            val cz = kotlin.math.floor((rp.z / cellSize).toDouble()).toInt()
            grid.getOrPut(cellKey(cx, cz)) { ArrayList(4) }.add(rp)
        }
        for (i in stations.indices step 2) {
            insertRoadPoint(stations[i].pose.position)
        }
        insertRoadPoint(stations.last().pose.position)

        fun isClearOfEntireRoad(px: Float, pz: Float): Boolean {
            val cx = kotlin.math.floor((px / cellSize).toDouble()).toInt()
            val cz = kotlin.math.floor((pz / cellSize).toDouble()).toInt()
            for (dxCell in -1..1) {
                for (dzCell in -1..1) {
                    val bucket = grid[cellKey(cx + dxCell, cz + dzCell)] ?: continue
                    for (k in bucket.indices) {
                        val rp = bucket[k]
                        val dx = px - rp.x
                        val dz = pz - rp.z
                        if (dx * dx + dz * dz < minClearanceSq) return false
                    }
                }
            }
            return true
        }

        val redwoodInst = FloatArrayBuilder()
        val oakInst = FloatArrayBuilder()
        val bushInst = FloatArrayBuilder()
        val houseInst = FloatArrayBuilder()

        var seed = pack.routeId.hashCode().toLong() * 2654435761L + 17L
        fun nextRand(): Float {
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            return ((seed ushr 40).toInt() and 0xFFFFFF).toFloat() / 16777216f
        }

        val waterLevel = pack.waterLevelMeters.toFloat() + 1.2f
        var minRouteRoadY = Float.POSITIVE_INFINITY
        for (st in stations) {
            if (st.pose.position.y < minRouteRoadY) minRouteRoadY = st.pose.position.y
        }
        val waterEnvelopes = pack.waterBodies.map { wb ->
            val belowEntireRoute = wb.elevationMeters.toFloat() < minRouteRoadY - 3.0f
            WaterEnvelope(
                cx = wb.centerX.toFloat(),
                cz = wb.centerZ.toFloat(),
                rx = wb.radiusX.toFloat() * (if (belowEntireRoute) 2.55f else 1.05f),
                rz = wb.radiusZ.toFloat() * (if (belowEntireRoute) 1.35f else 1.05f),
                rawElev = wb.elevationMeters.toFloat(),
                waterSurfY = wb.elevationMeters.toFloat() + (if (belowEntireRoute) 1.4f else 0.4f)
            )
        }
        val minBasinWaterLevel = waterEnvelopes
            .filter { it.rawElev < minRouteRoadY - 3.0f }
            .minOfOrNull { it.waterSurfY }
        fun isSubmergedInWaterBody(wx: Float, wz: Float, gy: Float): Boolean {
            if (minBasinWaterLevel != null && gy <= minBasinWaterLevel + 0.9f) {
                return true
            }
            for (env in waterEnvelopes) {
                val nxE = (wx - env.cx) / max(10f, env.rx)
                val nzE = (wz - env.cz) / max(10f, env.rz)
                if (nxE * nxE + nzE * nzE <= 1.0f && gy <= env.waterSurfY + 0.9f) {
                    return true
                }
            }
            return false
        }

        val step = 4 // aligned directly with terrain corridor rows (every 10m) so groundY matches mesh exactly!
        for (i in 0 until stations.size step step) {
            val st = stations[i]
            val p = st.pose.position
            val right = st.pose.right

            for (side in intArrayOf(-1, 1)) {
                val landcover = if (side < 0) st.leftLandcover else st.rightLandcover
                if (landcover == WorldLandcover.water) continue
                val hasGuardrailOnSide = if (side < 0) st.leftGuardrail else st.rightGuardrail

                val slots = when (landcover) {
                    WorldLandcover.redwoodForest -> 4
                    WorldLandcover.oakWoodland -> 3
                    WorldLandcover.urbanHillside -> 3
                    WorldLandcover.coastalScrub, WorldLandcover.goldenChaparral -> 2
                    WorldLandcover.bayShore -> 1
                    WorldLandcover.water -> 0
                }

                for (sIdx in 0 until slots) {
                    // Place strictly outside road + shoulder + safety margin; redwoods & urban houses get extra breathing room
                    val band = when (sIdx) {
                        0 -> if (landcover == WorldLandcover.redwoodForest) {
                            minClearance + 3.8f + nextRand() * 11f
                        } else {
                            minClearance + 1.8f + nextRand() * 11f
                        }
                        1 -> minClearance + 15f + nextRand() * 26f
                        else -> minClearance + 38f + nextRand() * 68f
                    }
                    val lat = side * band
                    val worldX = p.x + right.x * lat
                    val worldZ = p.z + right.z * lat
                    if (!isClearOfEntireRoad(worldX, worldZ)) continue

                    val exactGroundY = heightfield.sampleY(worldX, worldZ)
                    val footprintCheckY = heightfield.sampleFootprintMinY(worldX, worldZ, 1.5f)
                    if (pack.hasOceanWater && footprintCheckY < waterLevel) continue
                    if (isSubmergedInWaterBody(worldX, worldZ, footprintCheckY)) continue

                    val yaw = nextRand() * (2f * PI.toFloat())
                    when (landcover) {
                        WorldLandcover.redwoodForest -> {
                            val scale = 1.0f + nextRand() * 1.05f
                            val tint = 0.84f + nextRand() * 0.28f
                            val seatY = heightfield.sampleFootprintMinY(worldX, worldZ, 1.2f)
                            addInstance(redwoodInst, worldX, seatY - 0.65f, worldZ, scale, yaw, tint * 0.86f, tint * 1.04f, tint * 0.86f)
                        }

                        WorldLandcover.oakWoodland -> {
                            val scale = 0.82f + nextRand() * 0.82f
                            val tint = 0.85f + nextRand() * 0.26f
                            if (nextRand() < 0.72f) {
                                val seatY = heightfield.sampleFootprintMinY(worldX, worldZ, 1.0f)
                                addInstance(oakInst, worldX, seatY - 0.65f, worldZ, scale, yaw, tint, tint * 1.02f, tint * 0.84f)
                            } else {
                                val bScale = 0.85f + nextRand() * 0.85f
                                val seatY = heightfield.sampleFootprintMinY(worldX, worldZ, 1.6f * bScale)
                                addInstance(bushInst, worldX, seatY - 0.65f, worldZ, bScale, yaw, tint * 0.95f, tint, tint * 0.80f)
                            }
                        }

                        WorldLandcover.coastalScrub -> {
                            val rPick = nextRand()
                            val tint = 0.85f + nextRand() * 0.26f
                            if (rPick < 0.24f && band > minClearance + 14f) {
                                val seatY = heightfield.sampleFootprintMinY(worldX, worldZ, 1.0f)
                                addInstance(oakInst, worldX, seatY - 0.65f, worldZ, 0.75f + nextRand() * 0.65f, yaw, tint * 0.85f, tint, tint * 0.85f)
                            } else {
                                val bScale = 0.85f + nextRand() * 1.05f
                                val seatY = heightfield.sampleFootprintMinY(worldX, worldZ, 1.6f * bScale)
                                addInstance(bushInst, worldX, seatY - 0.65f, worldZ, bScale, yaw, tint * 0.92f, tint * 0.98f, tint * 0.78f)
                            }
                        }

                        WorldLandcover.goldenChaparral -> {
                            val tint = 0.88f + nextRand() * 0.22f
                            if (nextRand() < 0.34f) {
                                val seatY = heightfield.sampleFootprintMinY(worldX, worldZ, 1.0f)
                                addInstance(oakInst, worldX, seatY - 0.65f, worldZ, 0.75f + nextRand() * 0.65f, yaw, tint * 0.96f, tint * 0.92f, tint * 0.72f)
                            } else {
                                val bScale = 0.8f + nextRand() * 0.95f
                                val seatY = heightfield.sampleFootprintMinY(worldX, worldZ, 1.6f * bScale)
                                addInstance(bushInst, worldX, seatY - 0.65f, worldZ, bScale, yaw, tint * 1.05f, tint * 0.96f, tint * 0.70f)
                            }
                        }

                        WorldLandcover.urbanHillside -> {
                            // Pull SF hillside houses back off the curb & keep scenic downslope overlooks open for Sutro Tower & SF Skyline!
                            val isOverlookDrop = hasGuardrailOnSide || exactGroundY < p.y - 3.2f
                            if (sIdx == 1 && !isOverlookDrop && band >= minClearance + 14.5f && nextRand() < 0.42f) {
                                val houseYaw = (st.pose.headingDegrees * PI / 180.0).toFloat()
                                val palette = SF_HOUSE_COLORS[(nextRand() * SF_HOUSE_COLORS.size).toInt().coerceIn(0, SF_HOUSE_COLORS.lastIndex)]
                                val hScale = 0.64f + nextRand() * 0.24f
                                val seatY = heightfield.sampleFootprintMinY(worldX, worldZ, 3.0f * hScale)
                                addInstance(houseInst, worldX, seatY - 0.6f, worldZ, hScale, houseYaw, palette[0], palette[1], palette[2])
                            } else if (sIdx > 0 || !isOverlookDrop) {
                                val tint = 0.88f + nextRand() * 0.24f
                                val seatY = heightfield.sampleFootprintMinY(worldX, worldZ, 1.0f)
                                addInstance(oakInst, worldX, seatY - 0.65f, worldZ, 0.65f + nextRand() * 0.55f, yaw, tint * 0.88f, tint * 1.02f, tint * 0.86f)
                            }
                        }

                        WorldLandcover.bayShore -> {
                            val tint = 0.88f + nextRand() * 0.22f
                            val bScale = 0.75f + nextRand() * 0.80f
                            val seatY = heightfield.sampleFootprintMinY(worldX, worldZ, 1.4f * bScale)
                            addInstance(bushInst, worldX, seatY - 0.65f, worldZ, bScale, yaw, tint * 0.94f, tint * 0.96f, tint * 0.82f)
                        }

                        WorldLandcover.water -> Unit
                    }
                }
            }
        }

        val batches = mutableListOf<InstancedSceneryBatch>()
        if (redwoodInst.size > 0) {
            batches.add(InstancedSceneryBatch("redwood", buildRedwoodArchetype(), redwoodInst.toFloatArray()))
        }
        if (oakInst.size > 0) {
            batches.add(InstancedSceneryBatch("oakCypress", buildOakArchetype(), oakInst.toFloatArray()))
        }
        if (bushInst.size > 0) {
            batches.add(InstancedSceneryBatch("coastalBush", buildBushArchetype(), bushInst.toFloatArray()))
        }
        if (houseInst.size > 0) {
            batches.add(InstancedSceneryBatch("hillsideHouse", buildHouseArchetype(), houseInst.toFloatArray()))
        }
        return batches
    }

    private fun addInstance(
        buf: FloatArrayBuilder,
        x: Float,
        y: Float,
        z: Float,
        scale: Float,
        yaw: Float,
        r: Float,
        g: Float,
        b: Float
    ) {
        buf.add(x); buf.add(y); buf.add(z); buf.add(scale)
        buf.add(yaw); buf.add(r); buf.add(g); buf.add(b)
    }

    private fun buildRedwoodArchetype(): StaticMeshData {
        val b = StaticMeshBuilder()
        // Tall stately cinnamon-red redwood trunk extending -2.6m below origin (zero root gaps on steep canyon walls)
        b.addCylinder(Vec3(0f, -2.6f, 0f), 0.76f, 0.24f, 22.8f, 7, 0.24f, 0.12f, 0.08f, 3f)
        // High cathedral evergreen canopy starting at y=8.2m so tall trunks frame Old La Honda cleanly!
        b.addCone(Vec3(0f, 8.2f, 0f), 3.4f, 5.2f, 8, 0.05f, 0.16f, 0.07f, 3f)
        b.addCone(Vec3(0f, 11.4f, 0f), 2.9f, 5.0f, 8, 0.06f, 0.19f, 0.08f, 3f)
        b.addCone(Vec3(0f, 14.4f, 0f), 2.4f, 4.6f, 8, 0.07f, 0.22f, 0.09f, 3f)
        b.addCone(Vec3(0f, 17.2f, 0f), 1.8f, 4.2f, 8, 0.08f, 0.25f, 0.10f, 3f)
        b.addCone(Vec3(0f, 19.8f, 0f), 1.1f, 3.6f, 8, 0.10f, 0.28f, 0.12f, 3f)
        return b.build()
    }

    private fun buildOakArchetype(): StaticMeshData {
        val b = StaticMeshBuilder()
        // Sturdy dark-bark trunk rooted -2.6m below origin so steep Marin cliffs never expose trunk bottoms
        b.addCylinder(Vec3(0f, -2.6f, 0f), 0.48f, 0.25f, 6.4f, 6, 0.19f, 0.14f, 0.10f, 3f)
        // Sculpted windswept California live oak / cypress multi-cluster canopy
        b.addSphere(Vec3(0f, 5.1f, 0f), 2.9f, 2.2f, 2.8f, 7, 0.11f, 0.23f, 0.09f, 3f)
        b.addSphere(Vec3(1.5f, 4.5f, 0.6f), 2.1f, 1.7f, 2.0f, 6, 0.14f, 0.26f, 0.11f, 3f)
        b.addSphere(Vec3(-1.4f, 4.8f, -0.7f), 2.0f, 1.8f, 2.1f, 6, 0.09f, 0.19f, 0.08f, 3f)
        return b.build()
    }

    private fun buildBushArchetype(): StaticMeshData {
        val b = StaticMeshBuilder()
        // Deeply seated California coastal coyote-brush cluster hugging steep slopes down to y=-0.9m
        b.addSphere(Vec3(0f, 0.30f, 0f), 1.55f, 1.25f, 1.45f, 6, 0.16f, 0.24f, 0.11f, 3f)
        b.addSphere(Vec3(0.85f, 0.15f, 0.45f), 1.05f, 0.95f, 1.00f, 5, 0.21f, 0.27f, 0.12f, 3f)
        b.addSphere(Vec3(-0.75f, 0.10f, -0.35f), 0.95f, 0.90f, 0.90f, 5, 0.13f, 0.20f, 0.09f, 3f)
        return b.build()
    }

    private fun buildHouseArchetype(): StaticMeshData {
        val b = StaticMeshBuilder()
        // Hillside concrete retaining foundation extending -3.6m down so SF houses sit solidly on Twin Peaks slopes
        b.addBox(Vec3(0f, -1.8f, 0f), 5.2f, 3.6f, 6.2f, 0f, 0.26f, 0.27f, 0.29f, 2f)
        // Compact 2-story SF townhouse facade
        b.addBox(Vec3(0f, 3.2f, 0f), 5.2f, 6.4f, 6.2f, 0f, 0.78f, 0.75f, 0.70f, 2f)
        // Dark slate roof cornice
        b.addBox(Vec3(0f, 6.65f, 0f), 5.6f, 0.55f, 6.6f, 0f, 0.18f, 0.21f, 0.26f, 2f)
        // Warm illuminated window bands on all 4 architectural walls
        b.addBox(Vec3(0f, 4.6f, 0f), 5.34f, 1.05f, 3.4f, 0f, 0.96f, 0.86f, 0.62f, 4f)
        b.addBox(Vec3(0f, 2.3f, 0f), 5.34f, 1.00f, 3.4f, 0f, 0.92f, 0.80f, 0.54f, 4f)
        b.addBox(Vec3(0f, 4.6f, 0f), 3.0f, 1.05f, 6.34f, 0f, 0.96f, 0.86f, 0.62f, 4f)
        b.addBox(Vec3(0f, 2.3f, 0f), 3.0f, 1.00f, 6.34f, 0f, 0.92f, 0.80f, 0.54f, 4f)
        return b.build()
    }

    private data class WaterEnvelope(
        val cx: Float,
        val cz: Float,
        val rx: Float,
        val rz: Float,
        val rawElev: Float,
        val waterSurfY: Float
    )

    // ─── 6. Articulated 3D Cyclist & Bike Meshes ────────────────────────────────

    private fun buildCyclistMeshes(): CyclistPartMeshes {
        // Bike local space: +Z is forward, +Y is up, +X is right (rear hub at z=-0.52, front hub at z=+0.52, BB at z=-0.06, y=0.30)
        val frame = StaticMeshBuilder()
        // Bottom bracket -> seat tube -> saddle
        frame.addBeam(Vec3(0f, 0.30f, -0.06f), Vec3(0f, 0.88f, -0.22f), 0.045f, 0.045f, 0.10f, 0.14f, 0.19f, 2f)
        // Down tube -> head tube
        frame.addBeam(Vec3(0f, 0.30f, -0.06f), Vec3(0f, 0.84f, 0.36f), 0.052f, 0.052f, 0.10f, 0.14f, 0.19f, 2f)
        // Top tube
        frame.addBeam(Vec3(0f, 0.82f, -0.20f), Vec3(0f, 0.85f, 0.36f), 0.042f, 0.042f, 0.0f, 0.82f, 0.98f, 2f)
        // Chainstays & seatstays (twin)
        for (sx in floatArrayOf(-0.065f, 0.065f)) {
            frame.addBeam(Vec3(0f, 0.30f, -0.06f), Vec3(sx, 0.34f, -0.52f), 0.028f, 0.028f, 0.12f, 0.16f, 0.22f, 2f)
            frame.addBeam(Vec3(0f, 0.80f, -0.20f), Vec3(sx, 0.34f, -0.52f), 0.025f, 0.025f, 0.12f, 0.16f, 0.22f, 2f)
            // Front fork blades
            frame.addBeam(Vec3(0f, 0.84f, 0.36f), Vec3(sx, 0.34f, 0.52f), 0.032f, 0.032f, 0.12f, 0.16f, 0.22f, 2f)
        }
        // Saddle
        frame.addBox(Vec3(0f, 0.93f, -0.24f), 0.14f, 0.05f, 0.26f, 0f, 0.08f, 0.09f, 0.12f, 2f)
        // Stem & aero drop handlebars
        frame.addBeam(Vec3(0f, 0.85f, 0.36f), Vec3(0f, 0.92f, 0.46f), 0.035f, 0.035f, 0.14f, 0.18f, 0.22f, 2f)
        frame.addBeam(Vec3(-0.21f, 0.92f, 0.46f), Vec3(0.21f, 0.92f, 0.46f), 0.032f, 0.032f, 0.10f, 0.12f, 0.15f, 2f)
        // Glowing red rear taillight under saddle
        frame.addBox(Vec3(0f, 0.88f, -0.35f), 0.05f, 0.06f, 0.04f, 0f, 1.0f, 0.12f, 0.12f, 4f)

        // Wheel centered at origin (radius 0.34m) with tire rim + 4 crossed spokes so spinning is unmistakably visible!
        val wheel = StaticMeshBuilder()
        val wheelSegs = 18
        val radius = 0.34f
        for (i in 0 until wheelSegs) {
            val a0 = (i.toFloat() / wheelSegs) * 2f * PI.toFloat()
            val a1 = ((i + 1).toFloat() / wheelSegs) * 2f * PI.toFloat()
            val p0 = Vec3(0f, sin(a0) * radius, cos(a0) * radius)
            val p1 = Vec3(0f, sin(a1) * radius, cos(a1) * radius)
            wheel.addBeam(p0, p1, 0.036f, 0.044f, 0.08f, 0.09f, 0.11f, 2f)
        }
        // Bright alloy rim accent spokes so rotation reads crisply in motion!
        for (k in 0 until 4) {
            val a = k * (PI.toFloat() / 4f)
            val pa = Vec3(0f, sin(a) * radius * 0.92f, cos(a) * radius * 0.92f)
            val pb = Vec3(0f, -sin(a) * radius * 0.92f, -cos(a) * radius * 0.92f)
            wheel.addBeam(pa, pb, 0.012f, 0.012f, 0.72f, 0.78f, 0.86f, 2f)
        }

        // Cyclist torso, aero helmet, and arms reaching to hoods (pivoted near hips at y=0.96, z=-0.22)
        val torso = StaticMeshBuilder()
        // Pelvis/shorts
        torso.addBox(Vec3(0f, 0.02f, 0f), 0.28f, 0.18f, 0.24f, 0f, 0.10f, 0.12f, 0.16f, 2f)
        // Leaning aerodynamic jersey torso (angled forward toward handlebars)
        torso.addBeam(Vec3(0f, 0.08f, 0.02f), Vec3(0f, 0.42f, 0.42f), 0.30f, 0.20f, 0.06f, 0.64f, 0.92f, 2f)
        // Glowing race stripe down back
        torso.addBeam(Vec3(0f, 0.17f, -0.01f), Vec3(0f, 0.49f, 0.36f), 0.08f, 0.06f, 0.0f, 0.90f, 1.0f, 4f)
        // Aero helmeted head
        torso.addSphere(Vec3(0f, 0.56f, 0.54f), 0.11f, 0.11f, 0.16f, 7, 0.94f, 0.96f, 0.98f, 2f)
        // Left & right arms reaching to handlebars
        for (sx in floatArrayOf(-0.18f, 0.18f)) {
            torso.addBeam(Vec3(sx, 0.38f, 0.36f), Vec3(sx * 1.08f, 0.02f, 0.66f), 0.075f, 0.075f, 0.14f, 0.18f, 0.24f, 2f)
        }

        // Upper leg (thigh, origin at hip, length 0.42m pointing down -Y)
        val upperLeg = StaticMeshBuilder()
        upperLeg.addBeam(Vec3(0f, 0f, 0f), Vec3(0f, -0.42f, 0f), 0.11f, 0.11f, 0.11f, 0.13f, 0.18f, 2f)

        // Lower leg (calf + cycling shoe, origin at knee, length 0.42m pointing down -Y)
        val lowerLeg = StaticMeshBuilder()
        lowerLeg.addBeam(Vec3(0f, 0f, 0f), Vec3(0f, -0.40f, 0f), 0.08f, 0.08f, 0.80f, 0.64f, 0.52f, 2f)
        lowerLeg.addBox(Vec3(0f, -0.42f, 0.05f), 0.09f, 0.07f, 0.20f, 0f, 0.94f, 0.96f, 0.98f, 2f)

        return CyclistPartMeshes(
            bikeFrame = frame.build(),
            wheel = wheel.build(),
            torsoAndHead = torso.build(),
            upperLeg = upperLeg.build(),
            lowerLeg = lowerLeg.build()
        )
    }

    // ─── Helpers ────────────────────────────────────────────────────────────────

    private fun landcoverTerrainColor(
        landcover: WorldLandcover,
        biome: WorldBiome,
        elev: Float,
        slope: Float,
        wx: Float,
        wz: Float
    ): FloatArray {
        val base = when (landcover) {
            WorldLandcover.coastalScrub -> floatArrayOf(0.14f, 0.24f, 0.11f)
            WorldLandcover.redwoodForest -> floatArrayOf(0.06f, 0.15f, 0.07f)
            WorldLandcover.oakWoodland -> floatArrayOf(0.18f, 0.25f, 0.10f)
            WorldLandcover.goldenChaparral -> floatArrayOf(0.36f, 0.29f, 0.12f)
            WorldLandcover.urbanHillside -> floatArrayOf(0.20f, 0.24f, 0.16f)
            WorldLandcover.bayShore -> floatArrayOf(0.34f, 0.31f, 0.22f)
            WorldLandcover.water -> floatArrayOf(0.10f, 0.18f, 0.18f)
        }

        // Blend subtle rocky cliff grey-ochre on steep faces (slope > 0.42)
        val rockBlend = ((slope - 0.42f) / 0.55f).coerceIn(0f, 0.72f)
        val rockR = if (biome == WorldBiome.coastalHeadlands) 0.30f else 0.26f
        val rockG = if (biome == WorldBiome.coastalHeadlands) 0.25f else 0.24f
        val rockB = 0.21f

        // Organic hillside tonal variation
        val patch = (sin(wx * 0.018f) * cos(wz * 0.016f) * 0.045f)
        val elevWarmth = ((elev / 700f).coerceIn(0f, 1f)) * 0.04f

        val r = (base[0] * (1f - rockBlend) + rockR * rockBlend + patch + elevWarmth).coerceIn(0.03f, 0.85f)
        val g = (base[1] * (1f - rockBlend) + rockG * rockBlend + patch * 0.8f).coerceIn(0.03f, 0.85f)
        val b = (base[2] * (1f - rockBlend) + rockB * rockBlend + patch * 0.4f).coerceIn(0.03f, 0.85f)
        return floatArrayOf(r, g, b)
    }

    private fun parseHexColor(hex: String): FloatArray {
        val clean = hex.trim().removePrefix("#")
        val value = clean.toLongOrNull(16) ?: return floatArrayOf(0.75f, 0.21f, 0.17f)
        val r = ((value shr 16) and 0xFF) / 255f
        val g = ((value shr 8) and 0xFF) / 255f
        val b = (value and 0xFF) / 255f
        return floatArrayOf(r, g, b)
    }

    private val SF_HOUSE_COLORS = arrayOf(
        floatArrayOf(0.86f, 0.82f, 0.74f), // warm cream
        floatArrayOf(0.68f, 0.78f, 0.72f), // sage green
        floatArrayOf(0.84f, 0.72f, 0.66f), // terracotta blush
        floatArrayOf(0.72f, 0.78f, 0.84f), // coastal blue-grey
        floatArrayOf(0.88f, 0.84f, 0.68f)  // golden ochre
    )
}

// ─── Internal Primitive Mesh Builders (Zero External Dependencies) ──────────────

private class FloatArrayBuilder(initialCapacity: Int = 1024) {
    private var data = FloatArray(initialCapacity)
    var size: Int = 0
        private set

    fun add(v: Float) {
        if (size == data.size) {
            data = data.copyOf(data.size * 2)
        }
        data[size++] = v
    }

    fun toFloatArray(): FloatArray = data.copyOf(size)
}

private class IntArrayBuilder(initialCapacity: Int = 1024) {
    private var data = IntArray(initialCapacity)
    var size: Int = 0
        private set

    fun add(v: Int) {
        if (size == data.size) {
            data = data.copyOf(data.size * 2)
        }
        data[size++] = v
    }

    fun toIntArray(): IntArray = data.copyOf(size)
}

private class StaticMeshBuilder {
    private val verts = FloatArrayBuilder(4096)
    private val indices = IntArrayBuilder(4096)

    private fun pushVert(p: Vec3, n: Vec3, r: Float, g: Float, b: Float, mat: Float): Int {
        val idx = verts.size / StaticMeshData.STRIDE_FLOATS
        verts.add(p.x); verts.add(p.y); verts.add(p.z)
        verts.add(n.x); verts.add(n.y); verts.add(n.z)
        verts.add(r); verts.add(g); verts.add(b)
        verts.add(mat)
        return idx
    }

    fun addQuad(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, r: Float, g: Float, b: Float, mat: Float) {
        val n = (p1 - p0).cross(p2 - p0).normalized()
        val i0 = pushVert(p0, n, r, g, b, mat)
        val i1 = pushVert(p1, n, r, g, b, mat)
        val i2 = pushVert(p2, n, r, g, b, mat)
        val i3 = pushVert(p3, n, r, g, b, mat)
        indices.add(i0); indices.add(i1); indices.add(i2)
        indices.add(i0); indices.add(i2); indices.add(i3)
    }

    fun addTri(p0: Vec3, p1: Vec3, p2: Vec3, r: Float, g: Float, b: Float, mat: Float) {
        val n = (p1 - p0).cross(p2 - p0).normalized()
        val i0 = pushVert(p0, n, r, g, b, mat)
        val i1 = pushVert(p1, n, r, g, b, mat)
        val i2 = pushVert(p2, n, r, g, b, mat)
        indices.add(i0); indices.add(i1); indices.add(i2)
    }

    fun addBox(
        center: Vec3,
        sx: Float, sy: Float, sz: Float,
        yawRad: Float,
        r: Float, g: Float, b: Float, mat: Float
    ) {
        val hx = sx * 0.5f
        val hy = sy * 0.5f
        val hz = sz * 0.5f
        val c = cos(yawRad)
        val s = sin(yawRad)
        fun pt(lx: Float, ly: Float, lz: Float) = Vec3(
            center.x + lx * c + lz * s,
            center.y + ly,
            center.z - lx * s + lz * c
        )
        val v000 = pt(-hx, -hy, -hz)
        val v100 = pt(hx, -hy, -hz)
        val v110 = pt(hx, hy, -hz)
        val v010 = pt(-hx, hy, -hz)
        val v001 = pt(-hx, -hy, hz)
        val v101 = pt(hx, -hy, hz)
        val v111 = pt(hx, hy, hz)
        val v011 = pt(-hx, hy, hz)

        addQuad(v001, v101, v111, v011, r, g, b, mat) // +Z
        addQuad(v100, v000, v010, v110, r, g, b, mat) // -Z
        addQuad(v101, v100, v110, v111, r, g, b, mat) // +X
        addQuad(v000, v001, v011, v010, r, g, b, mat) // -X
        addQuad(v011, v111, v110, v010, r, g, b, mat) // +Y
        addQuad(v000, v100, v101, v001, r, g, b, mat) // -Y
    }

    fun addBeam(
        a: Vec3, b: Vec3,
        width: Float, height: Float,
        r: Float, g: Float, bl: Float, mat: Float
    ) {
        val dir = b - a
        val len = dir.length()
        if (len < 1e-4f) return
        val fwd = dir * (1f / len)
        val upHint = if (abs(fwd.y) < 0.94f) Vec3.UP else Vec3(1f, 0f, 0f)
        val side = fwd.cross(upHint).normalized() * (width * 0.5f)
        val up = side.cross(fwd).normalized() * (height * 0.5f)

        val a0 = a - side - up
        val a1 = a + side - up
        val a2 = a + side + up
        val a3 = a - side + up
        val b0 = b - side - up
        val b1 = b + side - up
        val b2 = b + side + up
        val b3 = b - side + up

        addQuad(a3, a2, b2, b3, r, g, bl, mat)
        addQuad(a0, b0, b1, a1, r, g, bl, mat)
        addQuad(a1, b1, b2, a2, r, g, bl, mat)
        addQuad(a0, a3, b3, b0, r, g, bl, mat)
        addQuad(a0, a1, a2, a3, r, g, bl, mat)
        addQuad(b1, b0, b3, b2, r, g, bl, mat)
    }

    fun addCylinder(
        base: Vec3, rBottom: Float, rTop: Float, height: Float, segs: Int,
        r: Float, g: Float, b: Float, mat: Float
    ) {
        for (i in 0 until segs) {
            val a0 = (i.toFloat() / segs) * 2f * PI.toFloat()
            val a1 = ((i + 1).toFloat() / segs) * 2f * PI.toFloat()
            val p0 = Vec3(base.x + cos(a0) * rBottom, base.y, base.z + sin(a0) * rBottom)
            val p1 = Vec3(base.x + cos(a1) * rBottom, base.y, base.z + sin(a1) * rBottom)
            val p2 = Vec3(base.x + cos(a1) * rTop, base.y + height, base.z + sin(a1) * rTop)
            val p3 = Vec3(base.x + cos(a0) * rTop, base.y + height, base.z + sin(a0) * rTop)
            // Outward radial normal
            addQuad(p1, p0, p3, p2, r, g, b, mat)
        }
    }

    fun addCone(
        base: Vec3, radius: Float, height: Float, segs: Int,
        r: Float, g: Float, b: Float, mat: Float
    ) {
        val apex = Vec3(base.x, base.y + height, base.z)
        for (i in 0 until segs) {
            val a0 = (i.toFloat() / segs) * 2f * PI.toFloat()
            val a1 = ((i + 1).toFloat() / segs) * 2f * PI.toFloat()
            val p0 = Vec3(base.x + cos(a0) * radius, base.y, base.z + sin(a0) * radius)
            val p1 = Vec3(base.x + cos(a1) * radius, base.y, base.z + sin(a1) * radius)
            addTri(p1, p0, apex, r, g, b, mat)
        }
    }

    fun addPyramid(
        base: Vec3, width: Float, height: Float, yawRad: Float,
        r: Float, g: Float, b: Float, mat: Float
    ) {
        val h = width * 0.5f
        val c = cos(yawRad)
        val s = sin(yawRad)
        fun pt(lx: Float, ly: Float, lz: Float) = Vec3(
            base.x + lx * c + lz * s,
            base.y + ly,
            base.z - lx * s + lz * c
        )
        val p0 = pt(-h, 0f, -h)
        val p1 = pt(h, 0f, -h)
        val p2 = pt(h, 0f, h)
        val p3 = pt(-h, 0f, h)
        val apex = pt(0f, height, 0f)
        // Outward sloped normals
        addTri(p1, p0, apex, r, g, b, mat)
        addTri(p2, p1, apex, r, g, b, mat)
        addTri(p3, p2, apex, r, g, b, mat)
        addTri(p0, p3, apex, r, g, b, mat)
    }

    fun addSphere(
        center: Vec3, rx: Float, ry: Float, rz: Float, segs: Int,
        r: Float, g: Float, b: Float, mat: Float
    ) {
        val rings = max(3, segs - 1)
        for (j in 0 until rings) {
            val phi0 = (-PI / 2.0 + PI * j / rings).toFloat()
            val phi1 = (-PI / 2.0 + PI * (j + 1) / rings).toFloat()
            for (i in 0 until segs) {
                val th0 = (2.0 * PI * i / segs).toFloat()
                val th1 = (2.0 * PI * (i + 1) / segs).toFloat()
                fun sp(phi: Float, th: Float) = Vec3(
                    center.x + cos(phi) * cos(th) * rx,
                    center.y + sin(phi) * ry,
                    center.z + cos(phi) * sin(th) * rz
                )
                val p0 = sp(phi0, th0)
                val p1 = sp(phi0, th1)
                val p2 = sp(phi1, th1)
                val p3 = sp(phi1, th0)
                // Outward radial normal
                addQuad(p1, p0, p3, p2, r, g, b, mat)
            }
        }
    }

    fun addHemisphere(
        base: Vec3, radius: Float, segs: Int,
        r: Float, g: Float, b: Float, mat: Float
    ) {
        val rings = 5
        for (j in 0 until rings) {
            val phi0 = (PI * 0.5 * j / rings).toFloat()
            val phi1 = (PI * 0.5 * (j + 1) / rings).toFloat()
            for (i in 0 until segs) {
                val th0 = (2.0 * PI * i / segs).toFloat()
                val th1 = (2.0 * PI * (i + 1) / segs).toFloat()
                fun sp(phi: Float, th: Float) = Vec3(
                    base.x + cos(phi) * cos(th) * radius,
                    base.y + sin(phi) * radius,
                    base.z + cos(phi) * sin(th) * radius
                )
                // Outward radial normal
                addQuad(sp(phi0, th1), sp(phi0, th0), sp(phi1, th0), sp(phi1, th1), r, g, b, mat)
            }
        }
    }

    fun build(): StaticMeshData = StaticMeshData(verts.toFloatArray(), indices.toIntArray())
}
