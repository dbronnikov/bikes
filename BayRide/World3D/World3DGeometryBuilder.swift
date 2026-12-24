import Foundation
import simd

// MARK: - GPU Buffer Data Structures (strictly aligned with World3DShaders.swift)

/// 80-byte vertex layout (5 x SIMD4<Float>) strictly synchronized with `WorldVertexIn` in `World3DShaders.swift`.
struct WorldVertex: Sendable {
    var posAndPad: SIMD4<Float>
    var normAndPad: SIMD4<Float>
    var uvAndAux: SIMD4<Float>
    var color: SIMD4<Float>
    // materialParams: x = materialKind (0 terrain, 1 road, 2 solid/flora/landmark, 3 water, 4 pacer)
    //                 y = landcover / surfaceType
    //                 z = roughness / hasCenterline
    //                 w = gradePercent / metallic / extra
    var materialParams: SIMD4<Float>

    var position: SIMD3<Float> {
        get { SIMD3<Float>(posAndPad.x, posAndPad.y, posAndPad.z) }
        set { posAndPad = SIMD4<Float>(newValue.x, newValue.y, newValue.z, 1.0) }
    }

    var normal: SIMD3<Float> {
        get { SIMD3<Float>(normAndPad.x, normAndPad.y, normAndPad.z) }
        set { normAndPad = SIMD4<Float>(newValue.x, newValue.y, newValue.z, 0.0) }
    }

    init(
        position: SIMD3<Float>,
        normal: SIMD3<Float>,
        uv: SIMD2<Float> = .zero,
        color: SIMD4<Float> = SIMD4<Float>(1, 1, 1, 1),
        materialParams: SIMD4<Float> = SIMD4<Float>(2, 0, 0.7, 0)
    ) {
        self.posAndPad = SIMD4<Float>(position.x, position.y, position.z, 1.0)
        self.normAndPad = SIMD4<Float>(normal.x, normal.y, normal.z, 0.0)
        self.uvAndAux = SIMD4<Float>(uv.x, uv.y, 0, 0)
        self.color = color
        self.materialParams = materialParams
    }
}

/// 80-byte instance transform + tint matching `WorldInstanceIn` in `World3DShaders.swift`.
struct WorldInstanceData: Sendable {
    var modelMatrix: simd_float4x4
    var tintColor: SIMD4<Float>
}

struct WorldMeshData: Sendable {
    var vertices: [WorldVertex] = []
    var indices: [UInt32] = []

    var isEmpty: Bool { vertices.isEmpty || indices.isEmpty }

    mutating func appendBox(
        center: SIMD3<Float>,
        size: SIMD3<Float>,
        color: SIMD4<Float>,
        material: SIMD4<Float> = SIMD4<Float>(2, 0, 0.65, 0),
        yaw: Float = 0
    ) {
        let hx = size.x * 0.5
        let hy = size.y * 0.5
        let hz = size.z * 0.5
        let rot = WorldMath.rotationY(yaw)

        let faces: [(SIMD3<Float>, [SIMD3<Float>])] = [
            (SIMD3<Float>(0, 0, 1),  [SIMD3(-hx, -hy, hz), SIMD3(hx, -hy, hz), SIMD3(hx, hy, hz), SIMD3(-hx, hy, hz)]),
            (SIMD3<Float>(0, 0, -1), [SIMD3(hx, -hy, -hz), SIMD3(-hx, -hy, -hz), SIMD3(-hx, hy, -hz), SIMD3(hx, hy, -hz)]),
            (SIMD3<Float>(1, 0, 0),  [SIMD3(hx, -hy, hz), SIMD3(hx, -hy, -hz), SIMD3(hx, hy, -hz), SIMD3(hx, hy, hz)]),
            (SIMD3<Float>(-1, 0, 0), [SIMD3(-hx, -hy, -hz), SIMD3(-hx, -hy, hz), SIMD3(-hx, hy, hz), SIMD3(-hx, hy, -hz)]),
            (SIMD3<Float>(0, 1, 0),  [SIMD3(-hx, hy, hz), SIMD3(hx, hy, hz), SIMD3(hx, hy, -hz), SIMD3(-hx, hy, -hz)]),
            (SIMD3<Float>(0, -1, 0), [SIMD3(-hx, -hy, -hz), SIMD3(hx, -hy, -hz), SIMD3(hx, -hy, hz), SIMD3(-hx, -hy, hz)])
        ]

        for (n, corners) in faces {
            let base = UInt32(vertices.count)
            let rn = simd_normalize((rot * SIMD4<Float>(n.x, n.y, n.z, 0)).xyz)
            for c in corners {
                let rc = (rot * SIMD4<Float>(c.x, c.y, c.z, 1)).xyz + center
                vertices.append(WorldVertex(position: rc, normal: rn, color: color, materialParams: material))
            }
            indices.append(contentsOf: [base, base + 1, base + 2, base, base + 2, base + 3])
        }
    }

    mutating func appendCylinder(
        bottom: SIMD3<Float>,
        top: SIMD3<Float>,
        bottomRadius: Float,
        topRadius: Float,
        segments: Int = 8,
        color: SIMD4<Float>,
        material: SIMD4<Float> = SIMD4<Float>(2, 0, 0.75, 0)
    ) {
        let axis = top - bottom
        let len = simd_length(axis)
        guard len > 1e-4, segments >= 3 else { return }
        let dir = axis / len
        let ref: SIMD3<Float> = abs(dir.y) < 0.9 ? SIMD3(0, 1, 0) : SIMD3(1, 0, 0)
        let tangent = simd_normalize(simd_cross(dir, ref))
        let bitangent = simd_cross(dir, tangent)

        let base = UInt32(vertices.count)
        let slopeTilt = (bottomRadius - topRadius) / len

        for i in 0...segments {
            let angle = (Float(i) / Float(segments)) * 2.0 * .pi
            let radial = tangent * cos(angle) + bitangent * sin(angle)
            let n = simd_normalize(radial + dir * slopeTilt)
            vertices.append(WorldVertex(position: bottom + radial * bottomRadius, normal: n, color: color, materialParams: material))
            vertices.append(WorldVertex(position: top + radial * topRadius, normal: n, color: color, materialParams: material))
        }

        for i in 0..<segments {
            let i0 = base + UInt32(i * 2)
            let i1 = i0 + 1
            let i2 = i0 + 2
            let i3 = i0 + 3
            indices.append(contentsOf: [i0, i2, i3, i0, i3, i1])
        }
    }

    mutating func appendCone(
        baseCenter: SIMD3<Float>,
        radius: Float,
        height: Float,
        segments: Int = 7,
        color: SIMD4<Float>,
        material: SIMD4<Float> = SIMD4<Float>(2, 0, 0.85, 0)
    ) {
        appendCylinder(
            bottom: baseCenter,
            top: baseCenter + SIMD3<Float>(0, height, 0),
            bottomRadius: radius,
            topRadius: max(0.02, radius * 0.06),
            segments: segments,
            color: color,
            material: material
        )
    }

    mutating func appendEllipsoid(
        center: SIMD3<Float>,
        radii: SIMD3<Float>,
        stacks: Int = 5,
        slices: Int = 8,
        color: SIMD4<Float>,
        material: SIMD4<Float> = SIMD4<Float>(2, 0, 0.82, 0)
    ) {
        let base = UInt32(vertices.count)
        for st in 0...stacks {
            let phi = (Float(st) / Float(stacks)) * .pi - .pi * 0.5
            let cosP = cos(phi)
            let sinP = sin(phi)
            for sl in 0...slices {
                let theta = (Float(sl) / Float(slices)) * 2.0 * .pi
                let nx = cosP * cos(theta)
                let ny = sinP
                let nz = cosP * sin(theta)
                let pos = center + SIMD3<Float>(nx * radii.x, ny * radii.y, nz * radii.z)
                let n = simd_normalize(SIMD3<Float>(nx / max(0.01, radii.x), ny / max(0.01, radii.y), nz / max(0.01, radii.z)))
                vertices.append(WorldVertex(position: pos, normal: n, color: color, materialParams: material))
            }
        }
        let ring = UInt32(slices + 1)
        for st in 0..<stacks {
            for sl in 0..<slices {
                let a = base + UInt32(st) * ring + UInt32(sl)
                let b = a + 1
                let c = a + ring
                let d = c + 1
                indices.append(contentsOf: [a, b, d, a, d, c])
            }
        }
    }
}

private extension SIMD4<Float> {
    var xyz: SIMD3<Float> { SIMD3<Float>(x, y, z) }
}

// MARK: - Instanced Prop Archetypes

enum WorldPropKind: Int, CaseIterable, Sendable {
    case redwoodTree = 0
    case oakOrCypressTree = 1
    case coastalShrub = 2
    case hillsideHouse = 3
    case milePost = 4
}

struct WorldPropBatch: Sendable {
    let kind: WorldPropKind
    let mesh: WorldMeshData
    let instances: [WorldInstanceData]
    let placementPositions: [SIMD3<Float>]
    let placementRadii: [Float]
}

struct WorldCyclistMeshes: Sendable {
    let bikeFrame: WorldMeshData
    let wheel: WorldMeshData
    let riderTorsoHeadArms: WorldMeshData
    let limbSegment: WorldMeshData
}

struct TerrainMeshHeightSampler: Sendable {
    let fineCell: Float
    let fineHeights: [Int64: Float]
    let coarseCell: Float
    let gxMin: Int32
    let gzMin: Int32
    let cols: Int
    let rows: Int
    let coarseHeights: [Float]

    /// Evaluates the EXACT rendered triangle height at `(x, z)` matching the mesh's `[v00, v10, v11, v00, v11, v01]` split.
    func exactTriangleHeight(x: Float, z: Float, fallback: Float) -> Float {
        let fx = x / fineCell
        let fz = z / fineCell
        let gx = Int32(floor(fx))
        let gz = Int32(floor(fz))
        let tx = fx - Float(gx)
        let tz = fz - Float(gz)

        let k00 = (Int64(gx) << 32) | Int64(UInt32(bitPattern: gz))
        let k10 = (Int64(gx + 1) << 32) | Int64(UInt32(bitPattern: gz))
        let k01 = (Int64(gx) << 32) | Int64(UInt32(bitPattern: gz + 1))
        let k11 = (Int64(gx + 1) << 32) | Int64(UInt32(bitPattern: gz + 1))

        if let y00 = fineHeights[k00], let y10 = fineHeights[k10],
           let y01 = fineHeights[k01], let y11 = fineHeights[k11] {
            if tx >= tz {
                // Triangle (v00, v10, v11)
                return y00 + tx * (y10 - y00) + tz * (y11 - y10)
            } else {
                // Triangle (v00, v11, v01)
                return y00 + tz * (y01 - y00) + tx * (y11 - y01)
            }
        }

        // Fall back to exact coarse terrain mesh triangle
        if cols >= 2 && rows >= 2 && coarseHeights.count == cols * rows {
            let cfx = x / coarseCell - Float(gxMin)
            let cfz = z / coarseCell - Float(gzMin)
            let c = Int(floor(cfx))
            let r = Int(floor(cfz))
            if c >= 0 && c < cols - 1 && r >= 0 && r < rows - 1 {
                let ctx = cfx - Float(c)
                let ctz = cfz - Float(r)
                let y00 = coarseHeights[r * cols + c]
                let y10 = coarseHeights[r * cols + c + 1]
                let y01 = coarseHeights[(r + 1) * cols + c]
                let y11 = coarseHeights[(r + 1) * cols + c + 1]
                if ctx >= ctz {
                    return y00 + ctx * (y10 - y00) + ctz * (y11 - y10)
                } else {
                    return y00 + ctz * (y01 - y00) + ctx * (y11 - y01)
                }
            }
        }
        return fallback
    }
}

struct WorldSceneGeometry: Sendable {
    let routeId: String
    let surfaceType: SurfaceType
    let roadHalfWidth: Float
    let terrainMesh: WorldMeshData
    let terrainSampler: TerrainMeshHeightSampler
    let roadMesh: WorldMeshData
    let staticSceneryMesh: WorldMeshData // Guardrails, Start/Finish arches, Landmarks
    let waterMesh: WorldMeshData
    let propBatches: [WorldPropBatch]
    let cyclistMeshes: WorldCyclistMeshes
}

// MARK: - Deterministic Seeded PRNG

struct SplitMix64: Sendable {
    private var state: UInt64

    init(seed: UInt64) {
        self.state = seed == 0 ? 0x9E3779B97F4A7C15 : seed
    }

    mutating func nextUInt64() -> UInt64 {
        state &+= 0x9E3779B97F4A7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58476D1CE4E5B9
        z = (z ^ (z >> 27)) &* 0x94D049BB133111EB
        return z ^ (z >> 31)
    }

    mutating func nextFloat() -> Float {
        Float(nextUInt64() >> 40) / Float(1 << 24)
    }

    mutating func range(_ lo: Float, _ hi: Float) -> Float {
        lo + (hi - lo) * nextFloat()
    }
}

// MARK: - Road Spatial Clearance Grid (Guarantees Zero Trees/Terrain Clipping Road!)

struct RoadSpatialGrid: Sendable {
    struct Entry: Sendable {
        let sampleIndex: Int
        let x: Float
        let y: Float
        let z: Float
        let rightX: Float
        let rightZ: Float
        let distanceMeters: Double
    }

    struct NearestResult: Sendable {
        let entry: Entry
        let horizontalDist: Float
        let signedLateral: Float
    }

    private let cellSize: Float = 40.0
    private var buckets: [Int64: [Entry]] = [:]
    private let coarseEntries: [Entry]

    init(samples: [WorldSplinePoint]) {
        var coarse: [Entry] = []
        let coarseStride = max(8, samples.count / 110)
        coarse.reserveCapacity(120)
        // Store every 2nd spline point (5m spacing) in 40m buckets for ultra-fast O(1) lookups
        for (i, s) in samples.enumerated() where (i % 2 == 0 || i == samples.count - 1) {
            let entry = Entry(
                sampleIndex: i,
                x: s.position.x,
                y: s.position.y,
                z: s.position.z,
                rightX: s.right.x,
                rightZ: s.right.z,
                distanceMeters: s.distanceMeters
            )
            let key = Self.cellKey(x: s.position.x, z: s.position.z, cellSize: cellSize)
            buckets[key, default: []].append(entry)
            if i % coarseStride == 0 || i == samples.count - 1 {
                coarse.append(entry)
            }
        }
        self.coarseEntries = coarse
    }

    func minHorizontalDistance(toX x: Float, z: Float) -> Float {
        nearestRoadSample(toX: x, z: z, maxLocalRadiusCells: 1)?.horizontalDist ?? Float.greatestFiniteMagnitude
    }

    /// Finds the closest spline point (using 3x3 40m buckets first = ±60m, then compact coarse fallback for ridges).
    func nearestRoadSample(toX x: Float, z: Float, maxLocalRadiusCells: Int32 = 1, fallbackToCoarse: Bool = false) -> NearestResult? {
        let cx = Int32(floor(x / cellSize))
        let cz = Int32(floor(z / cellSize))
        var bestSq = Float.greatestFiniteMagnitude
        var bestEntry: Entry?

        for dx: Int32 in -maxLocalRadiusCells...maxLocalRadiusCells {
            for dz: Int32 in -maxLocalRadiusCells...maxLocalRadiusCells {
                let key = Self.pack(cx + dx, cz + dz)
                guard let list = buckets[key] else { continue }
                for e in list {
                    let ddx = x - e.x
                    let ddz = z - e.z
                    let sq = ddx * ddx + ddz * ddz
                    if sq < bestSq {
                        bestSq = sq
                        bestEntry = e
                    }
                }
            }
        }

        if bestEntry == nil && fallbackToCoarse {
            for e in coarseEntries {
                let ddx = x - e.x
                let ddz = z - e.z
                let sq = ddx * ddx + ddz * ddz
                if sq < bestSq {
                    bestSq = sq
                    bestEntry = e
                }
            }
        }

        guard let entry = bestEntry else { return nil }
        let dx = x - entry.x
        let dz = z - entry.z
        let signedLat = dx * entry.rightX + dz * entry.rightZ
        return NearestResult(entry: entry, horizontalDist: sqrt(bestSq), signedLateral: signedLat)
    }

    private static func cellKey(x: Float, z: Float, cellSize: Float) -> Int64 {
        pack(Int32(floor(x / cellSize)), Int32(floor(z / cellSize)))
    }

    private static func pack(_ x: Int32, _ z: Int32) -> Int64 {
        (Int64(x) << 32) | Int64(UInt32(bitPattern: z))
    }
}

// MARK: - World3D Geometry Builder

enum World3DGeometryBuilder {
    static func buildScene(spline: World3DSpline, surfaceType: SurfaceType) -> WorldSceneGeometry {
        let pack = spline.pack
        let roadHalfWidth = Float(max(2.4, pack.roadWidthMeters * 0.5))
        let spatialGrid = RoadSpatialGrid(samples: spline.samples)

        let roadMesh = buildRoadRibbon(spline: spline, roadHalfWidth: roadHalfWidth, surfaceType: surfaceType)
        let (terrainMesh, terrainSampler) = buildStitchedTerrain(spline: spline, roadHalfWidth: roadHalfWidth, spatialGrid: spatialGrid)

        var sceneryMesh = WorldMeshData()
        appendGuardrails(into: &sceneryMesh, spline: spline, roadHalfWidth: roadHalfWidth)
        appendStartFinishArches(into: &sceneryMesh, spline: spline, roadHalfWidth: roadHalfWidth)
        for landmark in pack.landmarks {
            appendLandmark(landmark, into: &sceneryMesh)
        }

        let waterMesh = buildWaterMesh(pack: pack, spline: spline)
        let propBatches = buildInstancedProps(
            spline: spline,
            roadHalfWidth: roadHalfWidth,
            spatialGrid: spatialGrid,
            terrainSampler: terrainSampler
        )
        let cyclistMeshes = buildCyclistMeshes()

        return WorldSceneGeometry(
            routeId: pack.routeId,
            surfaceType: surfaceType,
            roadHalfWidth: roadHalfWidth,
            terrainMesh: terrainMesh,
            terrainSampler: terrainSampler,
            roadMesh: roadMesh,
            staticSceneryMesh: sceneryMesh,
            waterMesh: waterMesh,
            propBatches: propBatches,
            cyclistMeshes: cyclistMeshes
        )
    }

    // MARK: 1. Crowned 3D Road Ribbon

    private static func buildRoadRibbon(
        spline: World3DSpline,
        roadHalfWidth: Float,
        surfaceType: SurfaceType
    ) -> WorldMeshData {
        var mesh = WorldMeshData()
        let samples = spline.samples
        guard samples.count >= 2 else { return mesh }

        let surfaceCode: Float
        switch surfaceType {
        case .pavedSmooth: surfaceCode = 0
        case .pavedRough: surfaceCode = 1
        case .gravel: surfaceCode = 2
        case .dirt: surfaceCode = 3
        }
        let hasCenter: Float = spline.pack.hasCenterline ? 1.0 : 0.0

        // 7-vertex crowned cross-section with ground-tucking embankment skirts plunging cleanly into carved terrain:
        // leftSkirt, leftShoulder, leftEdge, centerCrown, rightEdge, rightShoulder, rightSkirt
        let shoulderExtra: Float = 1.35
        let skirtExtra: Float = 4.60
        let lateralOffsets: [Float] = [
            -(roadHalfWidth + skirtExtra),
            -(roadHalfWidth + shoulderExtra),
            -roadHalfWidth,
            0.0,
            roadHalfWidth,
            roadHalfWidth + shoulderExtra,
            roadHalfWidth + skirtExtra
        ]
        let verticalOffsets: [Float] = [-1.10, -0.14, 0.0, 0.06, 0.0, -0.14, -1.10]
        let ringCount = lateralOffsets.count

        mesh.vertices.reserveCapacity(samples.count * ringCount)
        mesh.indices.reserveCapacity((samples.count - 1) * (ringCount - 1) * 6)

        for s in samples {
            let mat = SIMD4<Float>(1.0, surfaceCode, hasCenter, s.gradePercent)
            for k in 0..<ringCount {
                let lat = lateralOffsets[k]
                let vPos = s.position + s.right * lat + SIMD3<Float>(0, verticalOffsets[k], 0)
                let tilt: Float
                switch k {
                case 0: tilt = -0.35
                case 1: tilt = -0.15
                case ringCount - 2: tilt = 0.15
                case ringCount - 1: tilt = 0.35
                default: tilt = 0.0
                }
                let norm = simd_normalize(s.up + s.right * tilt)
                let uv = SIMD2<Float>(lat / roadHalfWidth, Float(s.distanceMeters))
                mesh.vertices.append(WorldVertex(
                    position: vPos,
                    normal: norm,
                    uv: uv,
                    color: SIMD4<Float>(1, 1, 1, 1),
                    materialParams: mat
                ))
            }
        }

        let rc = UInt32(ringCount)
        for i in 0..<(samples.count - 1) {
            let r0 = UInt32(i) * rc
            let r1 = UInt32(i + 1) * rc
            for k in 0..<(ringCount - 1) {
                let a = r0 + UInt32(k)
                let b = a + 1
                let c = r1 + UInt32(k)
                let d = c + 1
                mesh.indices.append(contentsOf: [a, b, d, a, d, c])
            }
        }
        return mesh
    }

    // MARK: 2. Non-Folding Road-Carved World-Space DEM Terrain Mesh (Zero Hairpin Clipping!)

    /// Evaluates the exact carved world-space terrain elevation & landcover at any world `(x, z)`.
    /// Guarantees terrain NEVER rises above or slices across the road anywhere—even on 180° hairpins.
    static func sampleCarvedTerrain(
        x: Float,
        z: Float,
        spline: World3DSpline,
        roadHalfWidth: Float,
        spatialGrid: RoadSpatialGrid
    ) -> (y: Float, landcover: Float, distToRoad: Float) {
        guard let nearest = spatialGrid.nearestRoadSample(toX: x, z: z, maxLocalRadiusCells: 1, fallbackToCoarse: true) else {
            return (0, 1, 999)
        }
        let dRoad = nearest.horizontalDist
        let roadY = nearest.entry.y
        let corr = spline.corridor(atDistance: nearest.entry.distanceMeters)
        let lc = (nearest.signedLateral < 0 ? corr.leftLandcover : corr.rightLandcover).shaderCode

        let effectiveLat: Float = (nearest.signedLateral < 0 ? -1.0 : 1.0) * dRoad
        let rawDEM = spline.stitchedTerrainElevation(
            atDistance: nearest.entry.distanceMeters,
            lateralOffset: effectiveLat,
            roadHalfWidth: roadHalfWidth
        )

        // Carve wider than one fine grid cell so NO triangle spanning a steep cut-bank can ever poke through the road
        let carveInner = roadHalfWidth + 8.5
        let carveOuter = roadHalfWidth + 22.0
        let y: Float
        if dRoad <= carveInner {
            y = roadY - 0.72
        } else if dRoad < carveOuter {
            let t = WorldMath.clamp((dRoad - carveInner) / (carveOuter - carveInner), min: 0.0, max: 1.0)
            let smooth = t * t * (3.0 - 2.0 * t)
            let shoulderY = roadY - 0.35
            y = shoulderY + smooth * (rawDEM - shoulderY)
        } else {
            y = rawDEM
        }
        return (y, lc, dRoad)
    }

    private static func buildStitchedTerrain(
        spline: World3DSpline,
        roadHalfWidth: Float,
        spatialGrid: RoadSpatialGrid
    ) -> (WorldMeshData, TerrainMeshHeightSampler) {
        var mesh = WorldMeshData()
        let emptySampler = TerrainMeshHeightSampler(
            fineCell: 12.0, fineHeights: [:], coarseCell: 85.0,
            gxMin: 0, gzMin: 0, cols: 0, rows: 0, coarseHeights: []
        )
        guard spline.samples.count >= 2 else { return (mesh, emptySampler) }

        // Layer A: Fast two-pass 12m world-space grid covering ±144m around the route (zero self-folding, <40ms build!)
        let fineCell: Float = 12.0
        let fineRadiusCells: Int32 = 12
        var activeCells = Set<Int64>()
        activeCells.reserveCapacity(min(22_000, spline.samples.count * 12))

        for i in stride(from: 0, to: spline.samples.count, by: 6) {
            let p = spline.samples[i].position
            let cx = Int32(floor(p.x / fineCell))
            let cz = Int32(floor(p.z / fineCell))
            for dz in -fineRadiusCells...fineRadiusCells {
                for dx in -fineRadiusCells...fineRadiusCells {
                    if (dx * dx + dz * dz) <= (fineRadiusCells * fineRadiusCells) {
                        activeCells.insert((Int64(cx + dx) << 32) | Int64(UInt32(bitPattern: cz + dz)))
                    }
                }
            }
        }

        // Pass 1: Collect unique vertex coordinates and evaluate carved DEM height ONCE per vertex
        struct GridSample {
            let idx: UInt32
            let y: Float
            let landcover: Float
            let dist: Float
        }

        var vertSamples: [Int64: GridSample] = [:]
        vertSamples.reserveCapacity(activeCells.count + 256)
        var orderedKeys: [(key: Int64, gx: Int32, gz: Int32)] = []
        orderedKeys.reserveCapacity(activeCells.count + 256)

        func registerVertex(gx: Int32, gz: Int32) -> UInt32 {
            let key = (Int64(gx) << 32) | Int64(UInt32(bitPattern: gz))
            if let existing = vertSamples[key] { return existing.idx }
            let wx = Float(gx) * fineCell
            let wz = Float(gz) * fineCell
            let s = sampleCarvedTerrain(x: wx, z: wz, spline: spline, roadHalfWidth: roadHalfWidth, spatialGrid: spatialGrid)
            let idx = UInt32(orderedKeys.count)
            vertSamples[key] = GridSample(idx: idx, y: s.y, landcover: s.landcover, dist: s.distToRoad)
            orderedKeys.append((key, gx, gz))
            return idx
        }

        mesh.indices.reserveCapacity(activeCells.count * 6)
        for cellKey in activeCells {
            let gx = Int32(cellKey >> 32)
            let gz = Int32(truncatingIfNeeded: cellKey)
            let v00 = registerVertex(gx: gx, gz: gz)
            let v10 = registerVertex(gx: gx + 1, gz: gz)
            let v01 = registerVertex(gx: gx, gz: gz + 1)
            let v11 = registerVertex(gx: gx + 1, gz: gz + 1)
            mesh.indices.append(contentsOf: [v00, v10, v11, v00, v11, v01])
        }

        // Pass 2: Compute smooth vertex normals in O(1) directly from cached neighbor heights (zero redundant queries!)
        mesh.vertices.reserveCapacity(orderedKeys.count + 4096)
        for item in orderedKeys {
            guard let center = vertSamples[item.key] else { continue }
            let gx = item.gx
            let gz = item.gz
            let hL = vertSamples[(Int64(gx - 1) << 32) | Int64(UInt32(bitPattern: gz))]?.y ?? center.y
            let hR = vertSamples[(Int64(gx + 1) << 32) | Int64(UInt32(bitPattern: gz))]?.y ?? center.y
            let hD = vertSamples[(Int64(gx) << 32) | Int64(UInt32(bitPattern: gz - 1))]?.y ?? center.y
            let hU = vertSamples[(Int64(gx) << 32) | Int64(UInt32(bitPattern: gz + 1))]?.y ?? center.y
            let normal = simd_normalize(SIMD3<Float>(hL - hR, 2.0 * fineCell, hD - hU))
            let wx = Float(gx) * fineCell
            let wz = Float(gz) * fineCell
            mesh.vertices.append(WorldVertex(
                position: SIMD3<Float>(wx, center.y, wz),
                normal: normal,
                uv: SIMD2<Float>(wx * 0.04, wz * 0.04),
                color: SIMD4<Float>(1, 1, 1, 1),
                materialParams: SIMD4<Float>(0.0, center.landcover, 0.90, center.dist)
            ))
        }

        // Layer B: Broad 85m scenic mountain & horizon grid covering [bbox ± 1600m]
        var minX = Float.greatestFiniteMagnitude, maxX = -Float.greatestFiniteMagnitude
        var minZ = Float.greatestFiniteMagnitude, maxZ = -Float.greatestFiniteMagnitude
        for s in spline.samples {
            minX = min(minX, s.position.x)
            maxX = max(maxX, s.position.x)
            minZ = min(minZ, s.position.z)
            maxZ = max(maxZ, s.position.z)
        }
        let coarseCell: Float = 85.0
        let pad: Float = 1600.0
        let gxMin = Int32(floor((minX - pad) / coarseCell))
        let gxMax = Int32(ceil((maxX + pad) / coarseCell))
        let gzMin = Int32(floor((minZ - pad) / coarseCell))
        let gzMax = Int32(ceil((maxZ + pad) / coarseCell))
        let cols = Int(gxMax - gxMin + 1)
        let rows = Int(gzMax - gzMin + 1)

        var savedCoarseHeights: [Float] = []
        var savedCols = 0
        var savedRows = 0

        if cols >= 2 && rows >= 2 && cols * rows <= 12_000 {
            var cHeights = [Float](repeating: 0, count: cols * rows)
            var cLandcover = [Float](repeating: 1, count: cols * rows)
            var cDist = [Float](repeating: 999, count: cols * rows)

            for r in 0..<rows {
                let wz = Float(gzMin + Int32(r)) * coarseCell
                for c in 0..<cols {
                    let wx = Float(gxMin + Int32(c)) * coarseCell
                    let sample = sampleCarvedTerrain(x: wx, z: wz, spline: spline, roadHalfWidth: roadHalfWidth, spatialGrid: spatialGrid)
                    let underT = 1.0 - WorldMath.clamp((sample.distToRoad - 105.0) / 55.0, min: 0.0, max: 1.0)
                    let idx = r * cols + c
                    cHeights[idx] = sample.y - underT * 12.0
                    cLandcover[idx] = sample.landcover
                    cDist[idx] = sample.distToRoad
                }
            }
            savedCoarseHeights = cHeights
            savedCols = cols
            savedRows = rows

            let baseV = UInt32(mesh.vertices.count)
            for r in 0..<rows {
                let wz = Float(gzMin + Int32(r)) * coarseCell
                let rPrev = max(0, r - 1)
                let rNext = min(rows - 1, r + 1)
                for c in 0..<cols {
                    let wx = Float(gxMin + Int32(c)) * coarseCell
                    let cPrev = max(0, c - 1)
                    let cNext = min(cols - 1, c + 1)
                    let idx = r * cols + c
                    let hL = cHeights[r * cols + cPrev]
                    let hR = cHeights[r * cols + cNext]
                    let hD = cHeights[rPrev * cols + c]
                    let hU = cHeights[rNext * cols + c]
                    let n = simd_normalize(SIMD3<Float>(hL - hR, 2.0 * coarseCell, hD - hU))
                    mesh.vertices.append(WorldVertex(
                        position: SIMD3<Float>(wx, cHeights[idx], wz),
                        normal: n,
                        uv: SIMD2<Float>(wx * 0.04, wz * 0.04),
                        color: SIMD4<Float>(1, 1, 1, 1),
                        materialParams: SIMD4<Float>(0.0, cLandcover[idx], 0.92, cDist[idx])
                    ))
                }
            }

            for r in 0..<(rows - 1) {
                for c in 0..<(cols - 1) {
                    let i00 = r * cols + c
                    let i10 = i00 + 1
                    let i01 = i00 + cols
                    let i11 = i01 + 1
                    if cDist[i00] < 95 && cDist[i10] < 95 && cDist[i01] < 95 && cDist[i11] < 95 {
                        continue
                    }
                    let a = baseV + UInt32(i00)
                    let b = baseV + UInt32(i10)
                    let d = baseV + UInt32(i01)
                    let e = baseV + UInt32(i11)
                    mesh.indices.append(contentsOf: [a, b, e, a, e, d])
                }
            }
        }

        var fineHeights: [Int64: Float] = [:]
        fineHeights.reserveCapacity(vertSamples.count)
        for (k, v) in vertSamples {
            fineHeights[k] = v.y
        }
        let sampler = TerrainMeshHeightSampler(
            fineCell: fineCell,
            fineHeights: fineHeights,
            coarseCell: coarseCell,
            gxMin: gxMin,
            gzMin: gzMin,
            cols: savedCols,
            rows: savedRows,
            coarseHeights: savedCoarseHeights
        )
        return (mesh, sampler)
    }

    // MARK: 3. Roadside Guardrails & Start/Finish Summit Gantries

    private static func appendGuardrails(
        into mesh: inout WorldMeshData,
        spline: World3DSpline,
        roadHalfWidth: Float
    ) {
        let railOffset = roadHalfWidth + 0.85
        let railColor = SIMD4<Float>(0.76, 0.78, 0.82, 1.0)
        let postColor = SIMD4<Float>(0.42, 0.45, 0.48, 1.0)
        let railMat = SIMD4<Float>(2.0, 0, 0.32, 0.65)
        let postMat = SIMD4<Float>(2.0, 0, 0.55, 0.30)

        for side in [-1.0 as Float, 1.0 as Float] {
            var prevPoint: SIMD3<Float>?
            var lastPostDist: Double = -10.0

            for i in stride(from: 0, to: spline.samples.count, by: 2) {
                let s = spline.samples[i]
                let corr = spline.corridor(atDistance: s.distanceMeters)
                let hasRail = side < 0 ? corr.leftGuardrail : corr.rightGuardrail
                if !hasRail {
                    prevPoint = nil
                    continue
                }

                let basePos = s.position + s.right * (side * railOffset) + SIMD3<Float>(0, -0.05, 0)
                let railCenter = basePos + SIMD3<Float>(0, 0.68, 0)

                if let prev = prevPoint {
                    // Continuous metallic W-beam rail strip between consecutive guardrail stations
                    let segDir = railCenter - prev
                    let segLen = simd_length(segDir)
                    if segLen > 0.2 && segLen < 20.0 {
                        let normalOut = simd_normalize(s.right * side)
                        let halfH: Float = 0.16
                        let p00 = prev - SIMD3<Float>(0, halfH, 0)
                        let p01 = prev + SIMD3<Float>(0, halfH, 0)
                        let p10 = railCenter - SIMD3<Float>(0, halfH, 0)
                        let p11 = railCenter + SIMD3<Float>(0, halfH, 0)

                        // Double-sided metallic beam so both inside and outside views look solid
                        for flip in [Float(1.0), Float(-1.0)] {
                            let n = normalOut * flip
                            let bIdx = UInt32(mesh.vertices.count)
                            mesh.vertices.append(WorldVertex(position: p00, normal: n, color: railColor, materialParams: railMat))
                            mesh.vertices.append(WorldVertex(position: p10, normal: n, color: railColor, materialParams: railMat))
                            mesh.vertices.append(WorldVertex(position: p11, normal: n, color: railColor, materialParams: railMat))
                            mesh.vertices.append(WorldVertex(position: p01, normal: n, color: railColor, materialParams: railMat))
                            mesh.indices.append(contentsOf: [bIdx, bIdx + 1, bIdx + 2, bIdx, bIdx + 2, bIdx + 3])
                        }
                    }
                }
                prevPoint = railCenter

                if s.distanceMeters - lastPostDist >= 4.8 {
                    lastPostDist = s.distanceMeters
                    mesh.appendBox(
                        center: basePos + SIMD3<Float>(0, 0.42, 0),
                        size: SIMD3<Float>(0.14, 0.90, 0.14),
                        color: postColor,
                        material: postMat,
                        yaw: 0
                    )
                }
            }
        }
    }

    private static func appendStartFinishArches(
        into mesh: inout WorldMeshData,
        spline: World3DSpline,
        roadHalfWidth: Float
    ) {
        let archDistances: [(Double, SIMD4<Float>)] = [
            (min(18.0, spline.totalDistanceMeters * 0.04), SIMD4<Float>(0.02, 0.82, 0.98, 1.0)),
            (max(20.0, spline.totalDistanceMeters - 16.0), SIMD4<Float>(0.20, 0.92, 0.52, 1.0))
        ]
        let pillarColor = SIMD4<Float>(0.12, 0.16, 0.22, 1.0)
        let span = roadHalfWidth * 2.0 + 2.4
        let height: Float = 5.4

        for (dist, bannerColor) in archDistances {
            let pose = spline.pose(atDistance: dist)
            let yaw = -(pose.headingDegrees * .pi / 180.0)
            let leftBase = pose.position - pose.right * (roadHalfWidth + 1.1)
            let rightBase = pose.position + pose.right * (roadHalfWidth + 1.1)

            mesh.appendBox(center: leftBase + SIMD3(0, height * 0.5, 0), size: SIMD3(0.45, height, 0.45), color: pillarColor, yaw: yaw)
            mesh.appendBox(center: rightBase + SIMD3(0, height * 0.5, 0), size: SIMD3(0.45, height, 0.45), color: pillarColor, yaw: yaw)
            // Overhead gantry beam + accent banner
            let topCenter = pose.position + SIMD3<Float>(0, height - 0.35, 0)
            mesh.appendBox(center: topCenter, size: SIMD3(span, 0.95, 0.55), color: pillarColor, yaw: yaw)
            mesh.appendBox(center: topCenter + SIMD3(0, 0, 0), size: SIMD3(span - 0.3, 0.58, 0.62), color: bannerColor, material: SIMD4(2, 0, 0.35, 0.2), yaw: yaw)
        }
    }

    // MARK: 4. Iconic 3D Bay Area Landmarks

    private static func appendLandmark(_ lm: WorldLandmark, into mesh: inout WorldMeshData) {
        let origin = SIMD3<Float>(Float(lm.x), Float(lm.y), Float(lm.z))
        let yaw = Float(lm.yawDegrees * .pi / 180.0)
        let s = Float(max(0.25, lm.scale))
        let primary = WorldMath.colorFromHex(lm.primaryColorHex)
        let primaryCol = SIMD4<Float>(primary.x, primary.y, primary.z, 1.0)
        let rot = WorldMath.rotationY(yaw)

        func toWorld(_ local: SIMD3<Float>) -> SIMD3<Float> {
            (rot * SIMD4<Float>(local.x * s, local.y * s, local.z * s, 1)).xyz + origin
        }

        switch lm.kind {
        case .suspensionBridge:
            // Golden Gate Bridge / Bay Bridge: Art Deco twin H-towers + catenary suspension cables + roadway deck
            let deckY: Float = 68.0
            let towerH: Float = 227.0
            let halfMainSpan: Float = 640.0
            let totalHalfLen: Float = 1120.0
            let towerWidth: Float = 28.0
            let mat = SIMD4<Float>(2, 0, 0.45, 0.35)

            // Main roadway deck
            let deckCenter = toWorld(SIMD3(0, deckY, 0))
            mesh.appendBox(center: deckCenter, size: SIMD3(28 * s, 9 * s, totalHalfLen * 2 * s), color: SIMD4(0.24, 0.25, 0.28, 1), material: mat, yaw: yaw)
            // Side girder truss rails in International Orange / primary color
            for sideX in [-13.5 as Float, 13.5 as Float] {
                mesh.appendBox(center: toWorld(SIMD3(sideX, deckY + 4.0, 0)), size: SIMD3(2.8 * s, 7.5 * s, totalHalfLen * 2 * s), color: primaryCol, material: mat, yaw: yaw)
            }

            // Twin Art Deco H-towers at z = ±halfMainSpan
            for tz in [-halfMainSpan, halfMainSpan] {
                // Concrete pier base
                mesh.appendBox(center: toWorld(SIMD3(0, 8, tz)), size: SIMD3(44 * s, 20 * s, 26 * s), color: SIMD4(0.68, 0.67, 0.64, 1), yaw: yaw)
                // Left & right tower legs
                for tx in [-towerWidth * 0.5, towerWidth * 0.5] {
                    mesh.appendBox(center: toWorld(SIMD3(tx, towerH * 0.5, tz)), size: SIMD3(9.5 * s, towerH * s, 12.0 * s), color: primaryCol, material: mat, yaw: yaw)
                }
                // 4 horizontal Art Deco portal struts above deck + 1 below
                for strutY in [42.0 as Float, 108.0, 148.0, 186.0, 218.0] {
                    mesh.appendBox(center: toWorld(SIMD3(0, strutY, tz)), size: SIMD3(towerWidth * s, 8.5 * s, 9.5 * s), color: primaryCol, material: mat, yaw: yaw)
                }
            }

            // Sweeping parabolic catenary main cables + vertical suspender cables on both sides
            let cableSegs = 28
            for sideX in [-towerWidth * 0.5, towerWidth * 0.5] {
                for i in 0..<cableSegs {
                    let t0 = Float(i) / Float(cableSegs)
                    let t1 = Float(i + 1) / Float(cableSegs)
                    let z0 = -halfMainSpan + t0 * (2 * halfMainSpan)
                    let z1 = -halfMainSpan + t1 * (2 * halfMainSpan)
                    let u0 = (t0 - 0.5) * 2.0
                    let u1 = (t1 - 0.5) * 2.0
                    let y0 = deckY + 12.0 + (towerH - deckY - 14.0) * (u0 * u0)
                    let y1 = deckY + 12.0 + (towerH - deckY - 14.0) * (u1 * u1)
                    mesh.appendCylinder(
                        bottom: toWorld(SIMD3(sideX, y0, z0)),
                        top: toWorld(SIMD3(sideX, y1, z1)),
                        bottomRadius: 1.6 * s,
                        topRadius: 1.6 * s,
                        segments: 5,
                        color: primaryCol,
                        material: mat
                    )
                    // Vertical suspender ropes every 2nd segment
                    if i % 2 == 1 {
                        mesh.appendCylinder(
                            bottom: toWorld(SIMD3(sideX, deckY + 3, z0)),
                            top: toWorld(SIMD3(sideX, y0, z0)),
                            bottomRadius: 0.45 * s,
                            topRadius: 0.45 * s,
                            segments: 4,
                            color: SIMD4(0.82, 0.80, 0.78, 1),
                            material: mat
                        )
                    }
                }
                // Side backstay cables from tower tops to anchorages
                for sign in [-1.0 as Float, 1.0 as Float] {
                    let topPt = toWorld(SIMD3(sideX, towerH - 2, sign * halfMainSpan))
                    let anchorPt = toWorld(SIMD3(sideX, deckY + 6, sign * totalHalfLen))
                    mesh.appendCylinder(bottom: topPt, top: anchorPt, bottomRadius: 1.5 * s, topRadius: 1.5 * s, segments: 5, color: primaryCol, material: mat)
                }
            }

        case .radioTower:
            // Sutro Tower iconic 3-prong red & white silhouette (~298m)
            let h: Float = 298.0
            let redCol = primaryCol
            let whiteCol = SIMD4<Float>(0.94, 0.94, 0.95, 1.0)
            let angles: [Float] = [0, 2.094395, 4.18879]
            let legBaseR: Float = 32.0
            let waistR: Float = 16.0
            let topR: Float = 25.0

            for a in angles {
                let p0 = toWorld(SIMD3(cos(a) * legBaseR, 0, sin(a) * legBaseR))
                let p1 = toWorld(SIMD3(cos(a) * waistR, h * 0.56, sin(a) * waistR))
                let p2 = toWorld(SIMD3(cos(a) * topR, h * 0.84, sin(a) * topR))
                let p3 = toWorld(SIMD3(cos(a) * topR, h, sin(a) * topR))
                mesh.appendCylinder(bottom: p0, top: p1, bottomRadius: 3.4 * s, topRadius: 2.8 * s, segments: 6, color: whiteCol)
                mesh.appendCylinder(bottom: p1, top: p2, bottomRadius: 2.8 * s, topRadius: 2.4 * s, segments: 6, color: redCol)
                mesh.appendCylinder(bottom: p2, top: p3, bottomRadius: 1.8 * s, topRadius: 0.7 * s, segments: 6, color: whiteCol)
            }
            // Mid & upper triangular truss collars
            for (frac, r, col) in [(Float(0.32), Float(24.0), whiteCol), (Float(0.56), waistR, redCol), (Float(0.76), Float(22.0), redCol)] {
                for i in 0..<3 {
                    let a0 = angles[i]
                    let a1 = angles[(i + 1) % 3]
                    let q0 = toWorld(SIMD3(cos(a0) * r, h * frac, sin(a0) * r))
                    let q1 = toWorld(SIMD3(cos(a1) * r, h * frac, sin(a1) * r))
                    mesh.appendCylinder(bottom: q0, top: q1, bottomRadius: 2.2 * s, topRadius: 2.2 * s, segments: 5, color: col)
                }
            }

        case .skylineCluster:
            // Downtown SF Skyline featuring Salesforce Tower, Transamerica Pyramid, and Financial District towers
            let glassBlue = SIMD4<Float>(0.58, 0.70, 0.82, 1.0)
            let warmStone = SIMD4<Float>(0.78, 0.76, 0.72, 1.0)
            let darkGranite = SIMD4<Float>(0.34, 0.36, 0.42, 1.0)
            let brightWhite = SIMD4<Float>(0.90, 0.91, 0.93, 1.0)
            let mat = SIMD4<Float>(2, 0, 0.28, 0.45)

            // Salesforce Tower (326m tall tapered glass obelisk)
            mesh.appendCylinder(
                bottom: toWorld(SIMD3(120, 0, 180)),
                top: toWorld(SIMD3(120, 326, 180)),
                bottomRadius: 34 * s,
                topRadius: 22 * s,
                segments: 10,
                color: glassBlue,
                material: mat
            )
            // Transamerica Pyramid (260m white spire)
            mesh.appendCone(
                baseCenter: toWorld(SIMD3(-220, 0, -140)),
                radius: 36 * s,
                height: 260 * s,
                segments: 4,
                color: brightWhite,
                material: mat
            )
            // Supporting downtown towers
            let towers: [(Float, Float, Float, Float, Float, SIMD4<Float>)] = [
                (-120, -40, 52, 237, 48, darkGranite), // 555 California
                (-30, 80, 44, 198, 44, warmStone),
                (50, -90, 48, 212, 42, glassBlue),
                (210, 60, 46, 185, 42, warmStone),
                (-280, 120, 50, 155, 46, glassBlue),
                (-80, 220, 48, 172, 44, darkGranite),
                (180, -170, 56, 148, 50, warmStone),
                (300, 190, 50, 165, 48, glassBlue),
                (-350, -240, 58, 130, 52, warmStone),
                (30, 280, 54, 142, 46, glassBlue),
                (-190, 290, 48, 125, 44, darkGranite),
                (270, -60, 46, 158, 42, warmStone)
            ]
            for (tx, tz, w, h, d, col) in towers {
                mesh.appendBox(
                    center: toWorld(SIMD3(tx, h * 0.5, tz)),
                    size: SIMD3(w * s, h * s, d * s),
                    color: col,
                    material: mat,
                    yaw: yaw
                )
            }

        case .observatory:
            // Lick Observatory / Mt. Diablo Summit Observatory white domes
            let white = SIMD4<Float>(0.93, 0.93, 0.94, 1.0)
            let trim = SIMD4<Float>(0.36, 0.40, 0.46, 1.0)
            mesh.appendBox(center: toWorld(SIMD3(0, 6, 0)), size: SIMD3(34 * s, 12 * s, 18 * s), color: white, yaw: yaw)
            mesh.appendCylinder(bottom: toWorld(SIMD3(-10, 10, 0)), top: toWorld(SIMD3(-10, 19, 0)), bottomRadius: 9 * s, topRadius: 9 * s, segments: 12, color: white)
            mesh.appendEllipsoid(center: toWorld(SIMD3(-10, 19, 0)), radii: SIMD3(9.2 * s, 8.5 * s, 9.2 * s), stacks: 6, slices: 12, color: white)
            mesh.appendCylinder(bottom: toWorld(SIMD3(12, 10, 0)), top: toWorld(SIMD3(12, 16, 0)), bottomRadius: 6 * s, topRadius: 6 * s, segments: 10, color: white)
            mesh.appendEllipsoid(center: toWorld(SIMD3(12, 16, 0)), radii: SIMD3(6.2 * s, 5.8 * s, 6.2 * s), stacks: 5, slices: 10, color: trim)

        case .dam:
            let concrete = SIMD4<Float>(0.74, 0.73, 0.70, 1.0)
            mesh.appendBox(center: toWorld(SIMD3(0, 18, 0)), size: SIMD3(96 * s, 38 * s, 16 * s), color: concrete, yaw: yaw)
            mesh.appendBox(center: toWorld(SIMD3(0, 2, 10)), size: SIMD3(74 * s, 10 * s, 14 * s), color: SIMD4(0.58, 0.60, 0.62, 1), yaw: yaw)
        }
    }

    // MARK: 5. Animated Ocean / Bay / Reservoir Water Planes

    private static func buildWaterMesh(pack: WorldPack, spline: World3DSpline) -> WorldMeshData {
        var mesh = WorldMeshData()
        let waterMat = SIMD4<Float>(3.0, 0.0, 0.08, 0.0)
        let waterColor = SIMD4<Float>(0.08, 0.28, 0.42, 1.0)

        var minX: Float = 0, maxX: Float = 0, minZ: Float = 0, maxZ: Float = 0
        for s in spline.samples {
            minX = min(minX, s.position.x)
            maxX = max(maxX, s.position.x)
            minZ = min(minZ, s.position.z)
            maxZ = max(maxZ, s.position.z)
        }
        let cx = (minX + maxX) * 0.5
        let cz = (minZ + maxZ) * 0.5

        if pack.hasOceanWater {
            appendWaterSheet(
                into: &mesh,
                centerX: cx,
                centerZ: cz,
                y: Float(pack.waterLevelMeters),
                radiusX: max(12_000, (maxX - minX) * 0.8 + 10_000),
                radiusZ: max(12_000, (maxZ - minZ) * 0.8 + 10_000),
                gridSteps: 20,
                color: waterColor,
                material: waterMat
            )
        }

        for body in pack.waterBodies {
            appendWaterSheet(
                into: &mesh,
                centerX: Float(body.centerX),
                centerZ: Float(body.centerZ),
                y: Float(body.elevationMeters),
                radiusX: Float(body.radiusX),
                radiusZ: Float(body.radiusZ),
                gridSteps: 14,
                color: SIMD4<Float>(0.06, 0.24, 0.36, 1.0),
                material: waterMat
            )
        }

        return mesh
    }

    private static func appendWaterSheet(
        into mesh: inout WorldMeshData,
        centerX: Float,
        centerZ: Float,
        y: Float,
        radiusX: Float,
        radiusZ: Float,
        gridSteps: Int,
        color: SIMD4<Float>,
        material: SIMD4<Float>
    ) {
        let base = UInt32(mesh.vertices.count)
        let n = SIMD3<Float>(0, 1, 0)
        for rz in 0...gridSteps {
            let fz = Float(rz) / Float(gridSteps) * 2.0 - 1.0
            let z = centerZ + fz * radiusZ
            for rx in 0...gridSteps {
                let fx = Float(rx) / Float(gridSteps) * 2.0 - 1.0
                let x = centerX + fx * radiusX
                mesh.vertices.append(WorldVertex(
                    position: SIMD3<Float>(x, y, z),
                    normal: n,
                    uv: SIMD2<Float>(x * 0.02, z * 0.02),
                    color: color,
                    materialParams: material
                ))
            }
        }
        let strideCols = UInt32(gridSteps + 1)
        for rz in 0..<gridSteps {
            for rx in 0..<gridSteps {
                let a = base + UInt32(rz) * strideCols + UInt32(rx)
                let b = a + 1
                let c = a + strideCols
                let d = c + 1
                mesh.indices.append(contentsOf: [a, b, d, a, d, c])
            }
        }
    }

    // MARK: 6. Instanced Biome Flora, Hillside Houses, and Roadside Mileposts

    private static func buildInstancedProps(
        spline: World3DSpline,
        roadHalfWidth: Float,
        spatialGrid: RoadSpatialGrid,
        terrainSampler: TerrainMeshHeightSampler
    ) -> [WorldPropBatch] {
        var rng = SplitMix64(seed: UInt64(abs(spline.pack.routeId.hashValue)) ^ 0xB471D35EED)
        var instancesByKind: [WorldPropKind: [WorldInstanceData]] = [:]
        var posByKind: [WorldPropKind: [SIMD3<Float>]] = [:]
        var radByKind: [WorldPropKind: [Float]] = [:]
        for k in WorldPropKind.allCases {
            instancesByKind[k] = []
            posByKind[k] = []
            radByKind[k] = []
        }

        let waterCutoff: Float = spline.pack.hasOceanWater ? Float(spline.pack.waterLevelMeters) + 1.5 : -10_000
        let maxInstancesPerKind = 3_600

        // 1. Roadside speed-perception mile/delineator posts every 40m
        var nextPostDist = 25.0
        while nextPostDist < spline.totalDistanceMeters - 20.0 {
            let p = spline.pose(atDistance: nextPostDist)
            let lat = roadHalfWidth + 1.05
            let pos = p.position + p.right * lat + SIMD3<Float>(0, -0.05, 0)
            let model = WorldMath.translation(pos) * WorldMath.rotationY(-(p.headingDegrees * .pi / 180.0))
            instancesByKind[.milePost]?.append(WorldInstanceData(modelMatrix: model, tintColor: SIMD4(1, 1, 1, 1)))
            posByKind[.milePost]?.append(pos)
            radByKind[.milePost]?.append(0.15)
            nextPostDist += 40.0
        }

        // 2. Lush biome-driven forests, coastal scrub, & terraced SF hillside houses strictly outside road clearance
        let stepMeters = max(7.0, min(12.0, spline.totalDistanceMeters / 650.0))
        var d = 10.0
        while d < spline.totalDistanceMeters - 10.0 {
            let corr = spline.corridor(atDistance: d)

            for side in [-1.0 as Float, 1.0 as Float] {
                let lc = side < 0 ? corr.leftLandcover : corr.rightLandcover
                if lc == .water { continue }

                let attempts: Int
                switch lc {
                case .redwoodForest: attempts = 9
                case .oakWoodland: attempts = 7
                case .urbanHillside: attempts = 6
                case .coastalScrub, .bayShore: attempts = 6
                case .goldenChaparral: attempts = 5
                case .water: attempts = 0
                }

                for attemptIdx in 0..<attempts {
                    let kind: WorldPropKind
                    let scale: Float
                    let baseRadius: Float
                    let tint: SIMD4<Float>

                    switch lc {
                    case .redwoodForest:
                        if rng.nextFloat() < 0.74 {
                            kind = .redwoodTree
                            scale = rng.range(1.25, 2.35)
                            baseRadius = 2.6 * scale
                            let g = rng.range(0.84, 1.16)
                            tint = SIMD4(0.90 * g, g, 0.88 * g, 1)
                        } else {
                            kind = .coastalShrub
                            scale = rng.range(1.0, 2.0)
                            baseRadius = 1.2 * scale
                            tint = SIMD4(0.76, 0.98, 0.74, 1)
                        }
                    case .oakWoodland:
                        if rng.nextFloat() < 0.68 {
                            kind = .oakOrCypressTree
                            scale = rng.range(1.0, 1.85)
                            baseRadius = 3.0 * scale
                            let g = rng.range(0.84, 1.15)
                            tint = SIMD4(1.0 * g, g, 0.82 * g, 1)
                        } else {
                            kind = .coastalShrub
                            scale = rng.range(0.9, 1.8)
                            baseRadius = 1.1 * scale
                            tint = SIMD4(0.92, 0.94, 0.74, 1)
                        }
                    case .urbanHillside:
                        if rng.nextFloat() < 0.62 {
                            kind = .hillsideHouse
                            scale = rng.range(0.90, 1.40)
                            baseRadius = 4.6 * scale
                            let palette: [SIMD4<Float>] = [
                                SIMD4(0.94, 0.89, 0.80, 1), // Warm cream
                                SIMD4(0.72, 0.84, 0.74, 1), // Sage green
                                SIMD4(0.88, 0.66, 0.56, 1), // Terracotta
                                SIMD4(0.68, 0.78, 0.88, 1), // Fog slate blue
                                SIMD4(0.92, 0.80, 0.60, 1)  // Sunlit ochre
                            ]
                            tint = palette[Int(rng.nextUInt64() % UInt64(palette.count))]
                        } else {
                            kind = .oakOrCypressTree
                            scale = rng.range(0.9, 1.45)
                            baseRadius = 2.5 * scale
                            tint = SIMD4(0.86, 0.98, 0.82, 1)
                        }
                    case .coastalScrub, .bayShore:
                        if rng.nextFloat() < 0.30 {
                            kind = .oakOrCypressTree
                            scale = rng.range(0.90, 1.55)
                            baseRadius = 2.8 * scale
                            tint = SIMD4(0.78, 0.94, 0.78, 1)
                        } else {
                            kind = .coastalShrub
                            scale = rng.range(1.0, 2.2)
                            baseRadius = 1.25 * scale
                            let v = rng.range(0.84, 1.14)
                            tint = SIMD4(0.92 * v, 0.96 * v, 0.74 * v, 1)
                        }
                    case .goldenChaparral:
                        if rng.nextFloat() < 0.38 {
                            kind = .oakOrCypressTree
                            scale = rng.range(0.90, 1.55)
                            baseRadius = 2.8 * scale
                            tint = SIMD4(1.02, 0.98, 0.74, 1)
                        } else {
                            kind = .coastalShrub
                            scale = rng.range(0.9, 1.9)
                            baseRadius = 1.15 * scale
                            tint = SIMD4(1.04, 0.95, 0.68, 1)
                        }
                    case .water:
                        continue
                    }

                    guard (instancesByKind[kind]?.count ?? 0) < maxInstancesPerKind else { continue }

                    let minLat = roadHalfWidth + 5.0 + baseRadius
                    // Half the attempts populate a lush near-corridor band (minLat..52m), half dress outer ridges (52m..175m)
                    let isNearBand = (attemptIdx % 2 == 0)
                    let maxLat: Float = isNearBand ? max(minLat + 24.0, 52.0) : (kind == .hillsideHouse ? 135.0 : 175.0)
                    let u = rng.nextFloat()
                    let latMag = minLat + pow(u, isNearBand ? 1.15 : 1.45) * (maxLat - minLat)
                    let lat = side * latMag
                    let alongJitter = rng.range(-Float(stepMeters) * 0.48, Float(stepMeters) * 0.48)
                    let sampleDist = WorldMath.clamp(d + Double(alongJitter), min: 6.0, max: spline.totalDistanceMeters - 6.0)
                    let sp = spline.pose(atDistance: sampleDist)
                    let xz = sp.position + sp.right * lat

                    // STRICT ROAD-CLEARANCE INVARIANT across ALL segments (including tight hairpins!)
                    let distToRoad = spatialGrid.minHorizontalDistance(toX: xz.x, z: xz.z)
                    guard distToRoad >= roadHalfWidth + 4.5 + baseRadius else { continue }

                    let fallbackY = sampleCarvedTerrain(
                        x: xz.x,
                        z: xz.z,
                        spline: spline,
                        roadHalfWidth: roadHalfWidth,
                        spatialGrid: spatialGrid
                    ).y
                    // Query exact barycentric triangle height of the rendered terrain mesh so props NEVER float!
                    let groundY = terrainSampler.exactTriangleHeight(x: xz.x, z: xz.z, fallback: fallbackY)
                    guard groundY > waterCutoff else { continue }

                    // Skip submerged reservoir footprints
                    if isInsideWaterBody(x: xz.x, z: xz.z, y: groundY, bodies: spline.pack.waterBodies) {
                        continue
                    }

                    // Sink prop roots/foundations firmly into the exact rendered terrain triangle plane
                    let sinkMeters: Float = (kind == .coastalShrub) ? 0.55 : (kind == .hillsideHouse ? 0.90 : 0.85)
                    let worldPos = SIMD3<Float>(xz.x, groundY - sinkMeters, xz.z)
                    // Rotate SF hillside houses ±90° so primary bay-window facades face directly toward the road
                    let yaw = (kind == .hillsideHouse)
                        ? -(sp.headingDegrees * .pi / 180.0) + (side > 0 ? -.pi * 0.5 : .pi * 0.5)
                        : rng.range(0, 2.0 * .pi)

                    let scaleVec: SIMD3<Float>
                    if kind == .redwoodTree {
                        scaleVec = SIMD3<Float>(scale * rng.range(0.85, 1.15), scale * rng.range(0.95, 1.22), scale * rng.range(0.85, 1.15))
                    } else {
                        scaleVec = SIMD3<Float>(scale, scale * rng.range(0.9, 1.15), scale)
                    }
                    let model = WorldMath.translation(worldPos) * WorldMath.rotationY(yaw) * WorldMath.scale(scaleVec)
                    instancesByKind[kind]?.append(WorldInstanceData(modelMatrix: model, tintColor: tint))
                    posByKind[kind]?.append(worldPos)
                    radByKind[kind]?.append(baseRadius)
                }
            }
            d += stepMeters
        }

        return WorldPropKind.allCases.compactMap { kind in
            let list = instancesByKind[kind] ?? []
            guard !list.isEmpty else { return nil }
            return WorldPropBatch(
                kind: kind,
                mesh: unitPropMesh(for: kind),
                instances: list,
                placementPositions: posByKind[kind] ?? [],
                placementRadii: radByKind[kind] ?? []
            )
        }
    }

    private static func isInsideWaterBody(x: Float, z: Float, y: Float, bodies: [WorldWaterBody]) -> Bool {
        for b in bodies {
            let dx = (Double(x) - b.centerX) / max(1.0, b.radiusX)
            let dz = (Double(z) - b.centerZ) / max(1.0, b.radiusZ)
            if (dx * dx + dz * dz) <= 1.05 && Double(y) <= b.elevationMeters + 2.0 {
                return true
            }
        }
        return false
    }

    private static func unitPropMesh(for kind: WorldPropKind) -> WorldMeshData {
        var mesh = WorldMeshData()
        switch kind {
        case .redwoodTree:
            // Towering coastal redwood (~18m unit height -> 20-42m scaled) with fluted bark & 5 tiered conifer boughs
            let bark = SIMD4<Float>(0.36, 0.20, 0.14, 1.0)
            let foliageDark = SIMD4<Float>(0.10, 0.27, 0.13, 1.0)
            let foliageMid = SIMD4<Float>(0.14, 0.34, 0.16, 1.0)
            let foliageTop = SIMD4<Float>(0.19, 0.40, 0.19, 1.0)
            mesh.appendCylinder(bottom: SIMD3(0, 0, 0), top: SIMD3(0, 14.5, 0), bottomRadius: 0.72, topRadius: 0.16, segments: 7, color: bark)
            mesh.appendCone(baseCenter: SIMD3(0, 5.2, 0), radius: 3.1, height: 5.5, segments: 7, color: foliageDark)
            mesh.appendCone(baseCenter: SIMD3(0, 8.2, 0), radius: 2.7, height: 5.0, segments: 7, color: foliageMid)
            mesh.appendCone(baseCenter: SIMD3(0, 11.0, 0), radius: 2.2, height: 4.5, segments: 7, color: foliageMid)
            mesh.appendCone(baseCenter: SIMD3(0, 13.5, 0), radius: 1.6, height: 3.8, segments: 7, color: foliageTop)
            mesh.appendCone(baseCenter: SIMD3(0, 15.6, 0), radius: 1.0, height: 2.8, segments: 6, color: foliageTop)

        case .oakOrCypressTree:
            // Sculpted California Live Oak / Monterey Cypress broad multi-lobe canopy (~9m unit height)
            let bark = SIMD4<Float>(0.30, 0.23, 0.17, 1.0)
            let leaf1 = SIMD4<Float>(0.17, 0.31, 0.15, 1.0)
            let leaf2 = SIMD4<Float>(0.22, 0.37, 0.18, 1.0)
            mesh.appendCylinder(bottom: SIMD3(0, 0, 0), top: SIMD3(0.2, 3.8, 0), bottomRadius: 0.46, topRadius: 0.26, segments: 6, color: bark)
            mesh.appendEllipsoid(center: SIMD3(0.0, 5.8, 0.0), radii: SIMD3(3.1, 2.3, 3.0), stacks: 5, slices: 8, color: leaf1)
            mesh.appendEllipsoid(center: SIMD3(1.6, 5.2, 0.8), radii: SIMD3(2.1, 1.6, 2.0), stacks: 4, slices: 7, color: leaf2)
            mesh.appendEllipsoid(center: SIMD3(-1.5, 5.4, -0.7), radii: SIMD3(2.2, 1.7, 2.1), stacks: 4, slices: 7, color: leaf1)

        case .coastalShrub:
            let sage = SIMD4<Float>(0.26, 0.36, 0.21, 1.0)
            let brush = SIMD4<Float>(0.34, 0.41, 0.24, 1.0)
            mesh.appendEllipsoid(center: SIMD3(0, 0.65, 0), radii: SIMD3(1.15, 0.78, 1.05), stacks: 4, slices: 7, color: sage)
            mesh.appendEllipsoid(center: SIMD3(0.55, 0.50, 0.35), radii: SIMD3(0.75, 0.58, 0.70), stacks: 4, slices: 6, color: brush)

        case .hillsideHouse:
            // Terraced San Francisco hillside house with deep hillside foundation, roof cornice & bay windows on ALL 4 walls
            let wall = SIMD4<Float>(0.92, 0.90, 0.88, 1.0)
            let foundation = SIMD4<Float>(0.54, 0.52, 0.50, 1.0)
            let roof = SIMD4<Float>(0.26, 0.24, 0.26, 1.0)
            let trimCol = SIMD4<Float>(0.96, 0.95, 0.92, 1.0)
            let windowCol = SIMD4<Float>(0.18, 0.28, 0.40, 1.0)
            let warmWindow = SIMD4<Float>(0.92, 0.78, 0.48, 1.0)
            let winMat = SIMD4<Float>(2, 0, 0.15, 0.6)
            let warmWinMat = SIMD4<Float>(2, 0, 0.15, 0.88)

            // Deep sloped-lot foundation plinth down to y=-2.4 so hillsides never reveal a floating corner
            mesh.appendBox(center: SIMD3(0, -1.1, 0), size: SIMD3(7.3, 2.6, 8.9), color: foundation)
            mesh.appendBox(center: SIMD3(0, 4.1, 0), size: SIMD3(7.2, 8.2, 8.8), color: wall)
            // Classic SF cornice & flat roof parapet
            mesh.appendBox(center: SIMD3(0, 8.35, 0), size: SIMD3(7.7, 0.65, 9.3), color: roof)
            mesh.appendBox(center: SIMD3(0, 7.92, 0), size: SIMD3(7.5, 0.24, 9.1), color: trimCol)

            // Windows on ±Z facades (primary road-facing & rear walls)
            for sideZ in [-4.46 as Float, 4.46 as Float] {
                mesh.appendBox(center: SIMD3(-1.7, 5.8, sideZ), size: SIMD3(1.85, 1.9, 0.22), color: windowCol, material: winMat)
                mesh.appendBox(center: SIMD3(1.7, 5.8, sideZ), size: SIMD3(1.85, 1.9, 0.22), color: warmWindow, material: warmWinMat)
                mesh.appendBox(center: SIMD3(0.0, 2.9, sideZ), size: SIMD3(2.4, 1.8, 0.22), color: windowCol, material: winMat)
                // Garage / entrance doorway trim
                mesh.appendBox(center: SIMD3(-1.8, 0.85, sideZ), size: SIMD3(2.1, 1.7, 0.20), color: trimCol)
            }
            // Windows on ±X side walls so angled views along hairpins ALWAYS show rich San Francisco architecture
            for sideX in [-3.66 as Float, 3.66 as Float] {
                mesh.appendBox(center: SIMD3(sideX, 5.8, -2.0), size: SIMD3(0.22, 1.8, 1.9), color: windowCol, material: winMat)
                mesh.appendBox(center: SIMD3(sideX, 5.8, 2.0), size: SIMD3(0.22, 1.8, 1.9), color: warmWindow, material: warmWinMat)
                mesh.appendBox(center: SIMD3(sideX, 2.9, -2.0), size: SIMD3(0.22, 1.7, 1.9), color: windowCol, material: winMat)
                mesh.appendBox(center: SIMD3(sideX, 2.9, 2.0), size: SIMD3(0.22, 1.7, 1.9), color: windowCol, material: winMat)
            }

        case .milePost:
            // White roadside reflector delineator with vivid orange/amber reflective band
            mesh.appendBox(center: SIMD3(0, 0.52, 0), size: SIMD3(0.11, 1.05, 0.07), color: SIMD4(0.92, 0.93, 0.95, 1))
            mesh.appendBox(center: SIMD3(0, 0.86, 0), size: SIMD3(0.125, 0.16, 0.085), color: SIMD4(1.0, 0.45, 0.08, 1), material: SIMD4(2, 0, 0.2, 0.3))
        }
        return mesh
    }

    // MARK: 7. Articulated 3D Road Cyclist & Bike Meshes (facing -Z forward, +Y up, +X right)

    private static func buildCyclistMeshes() -> WorldCyclistMeshes {
        // Bike frame (rear axle at z=+0.50, y=0.34; front axle at z=-0.52, y=0.34; BB at z=0.06, y=0.28)
        var frame = WorldMeshData()
        let carbon = SIMD4<Float>(0.11, 0.13, 0.17, 1.0)
        let cyanAccent = SIMD4<Float>(0.02, 0.84, 1.0, 1.0)
        let taillight = SIMD4<Float>(1.0, 0.14, 0.12, 1.0)
        let frameMat = SIMD4<Float>(2, 0, 0.28, 0.55)

        let rearAxle = SIMD3<Float>(0, 0.34, 0.50)
        let frontAxle = SIMD3<Float>(0, 0.34, -0.52)
        let bb = SIMD3<Float>(0, 0.28, 0.06)
        let seatCluster = SIMD3<Float>(0, 0.78, 0.22)
        let saddlePos = SIMD3<Float>(0, 0.94, 0.27)
        let headTop = SIMD3<Float>(0, 0.80, -0.34)
        let headBot = SIMD3<Float>(0, 0.64, -0.38)
        let barCenter = SIMD3<Float>(0, 0.86, -0.44)

        // Diamond frame tubes + dual stays + aero fork
        frame.appendCylinder(bottom: bb, top: seatCluster, bottomRadius: 0.024, topRadius: 0.022, segments: 6, color: carbon, material: frameMat)
        frame.appendCylinder(bottom: bb, top: headBot, bottomRadius: 0.028, topRadius: 0.026, segments: 6, color: cyanAccent, material: frameMat)
        frame.appendCylinder(bottom: seatCluster, top: headTop, bottomRadius: 0.022, topRadius: 0.024, segments: 6, color: carbon, material: frameMat)
        frame.appendCylinder(bottom: headBot, top: headTop, bottomRadius: 0.026, topRadius: 0.026, segments: 6, color: cyanAccent, material: frameMat)
        for sx in [-0.055 as Float, 0.055 as Float] {
            frame.appendCylinder(bottom: rearAxle + SIMD3(sx, 0, 0), top: bb + SIMD3(sx * 0.4, 0, 0), bottomRadius: 0.014, topRadius: 0.016, segments: 5, color: carbon, material: frameMat)
            frame.appendCylinder(bottom: rearAxle + SIMD3(sx, 0, 0), top: seatCluster + SIMD3(sx * 0.35, 0, 0), bottomRadius: 0.012, topRadius: 0.014, segments: 5, color: carbon, material: frameMat)
            frame.appendCylinder(bottom: frontAxle + SIMD3(sx * 0.85, 0, 0), top: headBot + SIMD3(sx * 0.35, 0, 0), bottomRadius: 0.015, topRadius: 0.020, segments: 5, color: cyanAccent, material: frameMat)
        }
        // Seatpost, saddle, glowing red taillight
        frame.appendCylinder(bottom: seatCluster, top: saddlePos, bottomRadius: 0.016, topRadius: 0.016, segments: 6, color: carbon)
        frame.appendBox(center: saddlePos + SIMD3(0, 0.02, 0.01), size: SIMD3(0.14, 0.04, 0.26), color: carbon)
        frame.appendBox(center: seatCluster + SIMD3(0, 0.05, 0.04), size: SIMD3(0.04, 0.08, 0.03), color: taillight, material: SIMD4(2, 0, 0.1, 0.9))
        // Stem + drop handlebars
        frame.appendCylinder(bottom: headTop, top: barCenter, bottomRadius: 0.018, topRadius: 0.018, segments: 6, color: carbon)
        frame.appendCylinder(bottom: barCenter + SIMD3(-0.21, 0, 0), top: barCenter + SIMD3(0.21, 0, 0), bottomRadius: 0.015, topRadius: 0.015, segments: 6, color: carbon)
        for sx in [-0.21 as Float, 0.21 as Float] {
            frame.appendCylinder(bottom: barCenter + SIMD3(sx, 0, 0), top: barCenter + SIMD3(sx, -0.09, -0.08), bottomRadius: 0.014, topRadius: 0.014, segments: 5, color: carbon)
        }

        // Aero wheel centered at origin, lying in YZ plane (spins around X axis!)
        var wheel = WorldMeshData()
        let tireCol = SIMD4<Float>(0.09, 0.09, 0.10, 1.0)
        let rimCol = SIMD4<Float>(0.18, 0.20, 0.24, 1.0)
        let spokeCol = SIMD4<Float>(0.76, 0.80, 0.86, 1.0)
        let rimSegs = 20
        let outerR: Float = 0.34
        let innerR: Float = 0.285
        for i in 0..<rimSegs {
            let a0 = (Float(i) / Float(rimSegs)) * 2.0 * .pi
            let a1 = (Float(i + 1) / Float(rimSegs)) * 2.0 * .pi
            let p0 = SIMD3<Float>(0, cos(a0) * outerR, sin(a0) * outerR)
            let p1 = SIMD3<Float>(0, cos(a1) * outerR, sin(a1) * outerR)
            wheel.appendCylinder(bottom: p0, top: p1, bottomRadius: 0.024, topRadius: 0.024, segments: 5, color: tireCol)
            let r0 = SIMD3<Float>(0, cos(a0) * innerR, sin(a0) * innerR)
            let r1 = SIMD3<Float>(0, cos(a1) * innerR, sin(a1) * innerR)
            wheel.appendCylinder(bottom: r0, top: r1, bottomRadius: 0.014, topRadius: 0.014, segments: 4, color: rimCol)
        }
        // Hub & 6 spinning spokes (clearly visible rotation during live motion!)
        wheel.appendCylinder(bottom: SIMD3(-0.04, 0, 0), top: SIMD3(0.04, 0, 0), bottomRadius: 0.025, topRadius: 0.025, segments: 6, color: spokeCol)
        for k in 0..<6 {
            let a = (Float(k) / 6.0) * 2.0 * .pi
            let rimPt = SIMD3<Float>(0, cos(a) * innerR, sin(a) * innerR)
            wheel.appendCylinder(bottom: .zero, top: rimPt, bottomRadius: 0.005, topRadius: 0.005, segments: 4, color: spokeCol)
        }

        // Rider upper body (hips around (0, 0.99, 0.25), shoulders around (0, 1.38, -0.16))
        var rider = WorldMeshData()
        let bibShorts = SIMD4<Float>(0.10, 0.12, 0.16, 1.0)
        let jerseyMain = SIMD4<Float>(0.04, 0.62, 0.88, 1.0)
        let jerseyStripe = SIMD4<Float>(0.96, 0.98, 1.0, 1.0)
        let helmetCol = SIMD4<Float>(0.95, 0.96, 0.98, 1.0)
        let skinCol = SIMD4<Float>(0.84, 0.67, 0.56, 1.0)

        let hipCenter = SIMD3<Float>(0, 1.00, 0.24)
        let chestCenter = SIMD3<Float>(0, 1.34, -0.10)
        let headCenter = SIMD3<Float>(0, 1.50, -0.25)

        rider.appendEllipsoid(center: hipCenter, radii: SIMD3(0.16, 0.11, 0.14), stacks: 4, slices: 8, color: bibShorts)
        rider.appendCylinder(bottom: hipCenter + SIMD3(0, 0.03, -0.02), top: chestCenter, bottomRadius: 0.145, topRadius: 0.165, segments: 8, color: jerseyMain)
        rider.appendCylinder(bottom: simd_mix(hipCenter, chestCenter, SIMD3(repeating: 0.55)), top: simd_mix(hipCenter, chestCenter, SIMD3(repeating: 0.75)), bottomRadius: 0.162, topRadius: 0.166, segments: 8, color: jerseyStripe)
        // Aero helmet & head
        rider.appendEllipsoid(center: headCenter, radii: SIMD3(0.095, 0.105, 0.11), stacks: 4, slices: 8, color: skinCol)
        rider.appendEllipsoid(center: headCenter + SIMD3(0, 0.04, 0.02), radii: SIMD3(0.105, 0.085, 0.145), stacks: 4, slices: 8, color: helmetCol, material: SIMD4(2, 0, 0.25, 0.3))
        // Arms from shoulders to handlebar hoods
        for sx in [-1.0 as Float, 1.0 as Float] {
            let shoulder = chestCenter + SIMD3(sx * 0.18, 0.02, -0.02)
            let elbow = SIMD3<Float>(sx * 0.20, 1.12, -0.26)
            let hand = barCenter + SIMD3(sx * 0.20, 0.01, -0.04)
            rider.appendCylinder(bottom: shoulder, top: elbow, bottomRadius: 0.048, topRadius: 0.040, segments: 6, color: jerseyMain)
            rider.appendCylinder(bottom: elbow, top: hand, bottomRadius: 0.038, topRadius: 0.032, segments: 6, color: skinCol)
        }

        // Unit limb segment (pure white vertex color so per-limb tintColor renders true bib-navy thighs & warm skin calves!)
        var limb = WorldMeshData()
        limb.appendCylinder(bottom: SIMD3(0, 0, 0), top: SIMD3(0, 1, 0), bottomRadius: 0.062, topRadius: 0.046, segments: 6, color: SIMD4(1.0, 1.0, 1.0, 1.0))

        return WorldCyclistMeshes(
            bikeFrame: frame,
            wheel: wheel,
            riderTorsoHeadArms: rider,
            limbSegment: limb
        )
    }
}
