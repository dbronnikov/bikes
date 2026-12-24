import SwiftUI
import Metal
import MetalKit
import QuartzCore
import simd
#if canImport(AppKit)
import AppKit
#endif

/// Hardware-accelerated 60fps Metal 3D First-Person Bay Area World view,
/// with graceful SwiftUI fallback if Metal is unavailable.
struct World3DMetalView: View {
    @ObservedObject var controller: World3DController
    let isActiveRendering: Bool
    var interactiveLook: Bool = false

    @State private var lastDragTranslation: CGSize = .zero

    var body: some View {
        if interactiveLook {
            baseContent
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 2)
                        .onChanged { value in
                            let dx = Float(value.translation.width - lastDragTranslation.width)
                            let dy = Float(value.translation.height - lastDragTranslation.height)
                            lastDragTranslation = value.translation
                            controller.applyLookDelta(yawDelta: -dx * 0.0055, pitchDelta: -dy * 0.004)
                        }
                        .onEnded { _ in
                            lastDragTranslation = .zero
                        }
                )
                .onTapGesture(count: 2) {
                    controller.resetInteractiveLook()
                }
        } else {
            baseContent
        }
    }

    @ViewBuilder
    private var baseContent: some View {
        if MTLCreateSystemDefaultDevice() != nil {
            World3DMTKViewRepresentable(
                controller: controller,
                sceneRevision: controller.sceneRevision,
                cameraMode: controller.cameraMode,
                atmosphere: controller.activeAtmosphere,
                showPacer: controller.showPacer,
                isActiveRendering: isActiveRendering
            )
        } else {
            World3DFallbackView(atmosphere: controller.activeAtmosphere, biome: controller.activeBiome)
        }
    }
}

@MainActor
private struct World3DMTKViewRepresentable {
    let controller: World3DController
    let sceneRevision: Int
    let cameraMode: WorldCameraMode
    let atmosphere: WorldAtmosphere
    let showPacer: Bool
    let isActiveRendering: Bool

    func makeCoordinator() -> World3DMetalCoordinator {
        World3DMetalCoordinator(controller: controller)
    }

    fileprivate func configureMTKView(
        _ view: MTKView,
        coordinator: World3DMetalCoordinator,
        isActiveRendering: Bool
    ) {
        let device = coordinator.device
        view.device = device
        view.colorPixelFormat = .bgra8Unorm
        view.depthStencilPixelFormat = .depth32Float
        view.sampleCount = coordinator.preferredSampleCount
        view.framebufferOnly = true
        #if os(iOS)
        view.isOpaque = true
        view.backgroundColor = .black
        #elseif os(macOS)
        view.wantsLayer = true
        view.layer?.isOpaque = true
        view.layer?.backgroundColor = NSColor.black.cgColor
        #endif
        view.clearColor = MTLClearColor(red: 0.12, green: 0.24, blue: 0.42, alpha: 1.0)
        view.clearDepth = 1.0
        view.preferredFramesPerSecond = 60
        view.enableSetNeedsDisplay = false
        view.isPaused = !isActiveRendering
        view.delegate = coordinator

        coordinator.mtkView = view
        coordinator.syncSceneIfNeeded()
    }

    fileprivate func updateMTKView(
        _ view: MTKView,
        coordinator: World3DMetalCoordinator,
        isActiveRendering: Bool
    ) {
        coordinator.mtkView = view
        coordinator.syncSceneIfNeeded()
        if view.isPaused == isActiveRendering {
            view.isPaused = !isActiveRendering
        }
        if view.isPaused {
            view.draw()
        }
    }
}

#if os(iOS)
extension World3DMTKViewRepresentable: UIViewRepresentable {
    func makeUIView(context: Context) -> MTKView {
        let view = MTKView()
        configureMTKView(view, coordinator: context.coordinator, isActiveRendering: isActiveRendering)
        return view
    }

    func updateUIView(_ uiView: MTKView, context: Context) {
        updateMTKView(uiView, coordinator: context.coordinator, isActiveRendering: isActiveRendering)
    }
}
#elseif os(macOS)
extension World3DMTKViewRepresentable: NSViewRepresentable {
    func makeNSView(context: Context) -> MTKView {
        let view = MTKView()
        configureMTKView(view, coordinator: context.coordinator, isActiveRendering: isActiveRendering)
        return view
    }

    func updateNSView(_ nsView: MTKView, context: Context) {
        updateMTKView(nsView, coordinator: context.coordinator, isActiveRendering: isActiveRendering)
    }
}
#endif

// MARK: - GPU Buffer Wrappers

private struct GPUMesh {
    let vertexBuffer: MTLBuffer
    let indexBuffer: MTLBuffer
    let indexCount: Int
}

private struct GPUPropBatch {
    let mesh: GPUMesh
    let instanceBuffer: MTLBuffer
    let instanceCount: Int
}

private struct GPUCyclistBuffers {
    let bikeFrame: GPUMesh
    let wheel: GPUMesh
    let riderUpper: GPUMesh
    let limbSegment: GPUMesh
}

// MARK: - Metal Coordinator & 60fps Render Loop

@MainActor
final class World3DMetalCoordinator: NSObject, MTKViewDelegate {
    let device: MTLDevice?
    let preferredSampleCount: Int
    weak var mtkView: MTKView?

    private let commandQueue: MTLCommandQueue?
    private let skyPipeline: MTLRenderPipelineState?
    private let staticOpaquePipeline: MTLRenderPipelineState?
    private let instancedOpaquePipeline: MTLRenderPipelineState?
    private let pacerBlendPipeline: MTLRenderPipelineState?
    private let depthWriteState: MTLDepthStencilState?
    private let depthReadOnlyState: MTLDepthStencilState?
    private let skyDepthState: MTLDepthStencilState?

    private let controller: World3DController
    private var uploadedRevision: Int = -1

    private var terrainGPU: GPUMesh?
    private var roadGPU: GPUMesh?
    private var sceneryGPU: GPUMesh?
    private var waterGPU: GPUMesh?
    private var propBatchesGPU: [GPUPropBatch] = []
    private var cyclistGPU: GPUCyclistBuffers?

    // Smooth camera state to eliminate switchback jitter
    private var smoothedCamEye: SIMD3<Float>?
    private var smoothedCamTarget: SIMD3<Float>?
    private var smoothedRoll: Float = 0
    private var lastCameraMode: WorldCameraMode = .roadPOV
    private var lastDrawTime: CFTimeInterval = CACurrentMediaTime()

    init(controller: World3DController) {
        self.controller = controller
        let dev = MTLCreateSystemDefaultDevice()
        self.device = dev
        self.commandQueue = dev?.makeCommandQueue()

        let msaa: Int
        if let dev, dev.supportsTextureSampleCount(4) {
            msaa = 4
        } else {
            msaa = 1
        }
        self.preferredSampleCount = msaa

        if let dev, let library = try? World3DShaderSource.makeLibrary(device: dev) {
            // 1. Sky Dome pipeline
            let skyDesc = MTLRenderPipelineDescriptor()
            skyDesc.vertexFunction = library.makeFunction(name: "worldSkyVertex")
            skyDesc.fragmentFunction = library.makeFunction(name: "worldSkyFragment")
            skyDesc.colorAttachments[0].pixelFormat = .bgra8Unorm
            skyDesc.depthAttachmentPixelFormat = .depth32Float
            skyDesc.rasterSampleCount = msaa
            self.skyPipeline = try? dev.makeRenderPipelineState(descriptor: skyDesc)

            // 2. Static opaque meshes (terrain, road, guardrails, landmarks, water, cyclist)
            let staticDesc = MTLRenderPipelineDescriptor()
            staticDesc.vertexFunction = library.makeFunction(name: "worldStaticVertex")
            staticDesc.fragmentFunction = library.makeFunction(name: "worldMeshFragment")
            staticDesc.colorAttachments[0].pixelFormat = .bgra8Unorm
            staticDesc.depthAttachmentPixelFormat = .depth32Float
            staticDesc.rasterSampleCount = msaa
            self.staticOpaquePipeline = try? dev.makeRenderPipelineState(descriptor: staticDesc)

            // 3. Instanced opaque props (trees, shrubs, SF houses, mileposts)
            let instDesc = MTLRenderPipelineDescriptor()
            instDesc.vertexFunction = library.makeFunction(name: "worldInstancedVertex")
            instDesc.fragmentFunction = library.makeFunction(name: "worldMeshFragment")
            instDesc.colorAttachments[0].pixelFormat = .bgra8Unorm
            instDesc.depthAttachmentPixelFormat = .depth32Float
            instDesc.rasterSampleCount = msaa
            self.instancedOpaquePipeline = try? dev.makeRenderPipelineState(descriptor: instDesc)

            // 4. Translucent pacer hologram pipeline
            let pacerDesc = MTLRenderPipelineDescriptor()
            pacerDesc.vertexFunction = library.makeFunction(name: "worldStaticVertex")
            pacerDesc.fragmentFunction = library.makeFunction(name: "worldMeshFragment")
            pacerDesc.colorAttachments[0].pixelFormat = .bgra8Unorm
            pacerDesc.colorAttachments[0].isBlendingEnabled = true
            pacerDesc.colorAttachments[0].sourceRGBBlendFactor = .sourceAlpha
            pacerDesc.colorAttachments[0].destinationRGBBlendFactor = .oneMinusSourceAlpha
            pacerDesc.colorAttachments[0].sourceAlphaBlendFactor = .one
            pacerDesc.colorAttachments[0].destinationAlphaBlendFactor = .oneMinusSourceAlpha
            pacerDesc.depthAttachmentPixelFormat = .depth32Float
            pacerDesc.rasterSampleCount = msaa
            self.pacerBlendPipeline = try? dev.makeRenderPipelineState(descriptor: pacerDesc)

            let dwDesc = MTLDepthStencilDescriptor()
            dwDesc.depthCompareFunction = .lessEqual
            dwDesc.isDepthWriteEnabled = true
            self.depthWriteState = dev.makeDepthStencilState(descriptor: dwDesc)

            let drDesc = MTLDepthStencilDescriptor()
            drDesc.depthCompareFunction = .lessEqual
            drDesc.isDepthWriteEnabled = false
            self.depthReadOnlyState = dev.makeDepthStencilState(descriptor: drDesc)

            let skyDepthDesc = MTLDepthStencilDescriptor()
            skyDepthDesc.depthCompareFunction = .always
            skyDepthDesc.isDepthWriteEnabled = false
            self.skyDepthState = dev.makeDepthStencilState(descriptor: skyDepthDesc)
        } else {
            self.skyPipeline = nil
            self.staticOpaquePipeline = nil
            self.instancedOpaquePipeline = nil
            self.pacerBlendPipeline = nil
            self.depthWriteState = nil
            self.depthReadOnlyState = nil
            self.skyDepthState = nil
        }

        super.init()
    }

    func syncSceneIfNeeded() {
        guard controller.sceneRevision != uploadedRevision,
              let dev = device,
              let geom = controller.sceneGeometry else {
            return
        }
        uploadedRevision = controller.sceneRevision
        smoothedCamEye = nil
        smoothedCamTarget = nil

        terrainGPU = uploadMesh(geom.terrainMesh, device: dev)
        roadGPU = uploadMesh(geom.roadMesh, device: dev)
        sceneryGPU = uploadMesh(geom.staticSceneryMesh, device: dev)
        waterGPU = uploadMesh(geom.waterMesh, device: dev)

        propBatchesGPU = geom.propBatches.compactMap { batch in
            guard let gpuMesh = uploadMesh(batch.mesh, device: dev),
                  !batch.instances.isEmpty,
                  let instBuf = dev.makeBuffer(
                      bytes: batch.instances,
                      length: MemoryLayout<WorldInstanceData>.stride * batch.instances.count,
                      options: .storageModeShared
                  ) else {
                return nil
            }
            return GPUPropBatch(mesh: gpuMesh, instanceBuffer: instBuf, instanceCount: batch.instances.count)
        }

        if let frame = uploadMesh(geom.cyclistMeshes.bikeFrame, device: dev),
           let wheel = uploadMesh(geom.cyclistMeshes.wheel, device: dev),
           let upper = uploadMesh(geom.cyclistMeshes.riderTorsoHeadArms, device: dev),
           let limb = uploadMesh(geom.cyclistMeshes.limbSegment, device: dev) {
            cyclistGPU = GPUCyclistBuffers(bikeFrame: frame, wheel: wheel, riderUpper: upper, limbSegment: limb)
        }

        if mtkView?.isPaused == true {
            mtkView?.draw()
        }
    }

    private func uploadMesh(_ mesh: WorldMeshData, device: MTLDevice) -> GPUMesh? {
        guard !mesh.isEmpty,
              let vb = device.makeBuffer(
                  bytes: mesh.vertices,
                  length: MemoryLayout<WorldVertex>.stride * mesh.vertices.count,
                  options: .storageModeShared
              ),
              let ib = device.makeBuffer(
                  bytes: mesh.indices,
                  length: MemoryLayout<UInt32>.stride * mesh.indices.count,
                  options: .storageModeShared
              ) else {
            return nil
        }
        return GPUMesh(vertexBuffer: vb, indexBuffer: ib, indexCount: mesh.indices.count)
    }

    func mtkView(_ view: MTKView, drawableSizeWillChange size: CGSize) {}

    func draw(in view: MTKView) {
        syncSceneIfNeeded()

        guard view.drawableSize.width > 1,
              view.drawableSize.height > 1,
              let commandQueue,
              let skyPipeline,
              let staticOpaquePipeline,
              let instancedOpaquePipeline,
              let depthWriteState,
              let skyDepthState,
              let renderPass = view.currentRenderPassDescriptor,
              let drawable = view.currentDrawable else {
            return
        }

        let now = CACurrentMediaTime()
        let dt = Float(max(0.001, min(0.1, now - lastDrawTime)))
        lastDrawTime = now

        let motion = controller.stepMotionSnapshot()
        let aspect = Float(view.drawableSize.width / max(1.0, view.drawableSize.height))
        let mode = controller.cameraMode
        if mode != lastCameraMode {
            lastCameraMode = mode
            smoothedCamEye = nil
            smoothedCamTarget = nil
            controller.resetInteractiveLook()
        }

        let spline = controller.spline
        let riderPose = spline?.pose(atDistance: motion.displayDistanceMeters) ?? WorldSplinePose(
            distanceMeters: 0,
            position: SIMD3(0, 75, 0),
            forward: SIMD3(0, 0, -1),
            horizontalForward: SIMD3(0, 0, -1),
            right: SIMD3(1, 0, 0),
            up: SIMD3(0, 1, 0),
            headingDegrees: 0,
            gradePercent: 0,
            curvatureRadPerMeter: 0
        )

        // Compute dynamic camera eye, target, roll, and portrait-aware vertical FOV
        let (eye, target, camUp) = computeCamera(
            mode: mode,
            riderPose: riderPose,
            spline: spline,
            motion: motion,
            dt: dt
        )

        // Natural wide FOV: ~60° VFOV in landscape (~85° HFOV), ~70° VFOV in portrait (zero tunnel vision!)
        let vfovDeg: Float = aspect >= 1.0 ? 58.0 : 68.0
        let speedFovBoost = Float(WorldMath.clamp((motion.speedMPS - 6.0) * 0.45, min: 0.0, max: 6.0))
        let proj = WorldMath.perspectiveRH(
            vfovRadians: (vfovDeg + speedFovBoost) * .pi / 180.0,
            aspect: aspect,
            near: 0.35,
            far: 18_500.0
        )
        let viewMat = WorldMath.lookAtRH(eye: eye, target: target, up: camUp)
        let viewProj = proj * viewMat
        let invViewProj = simd_inverse(viewProj)

        let pal = controller.activeAtmosphere.palette
        let waterY = Float(spline?.pack.waterLevelMeters ?? 0.0)
        var frameUniforms = WorldFrameUniforms(
            viewProj: viewProj,
            invViewProj: invViewProj,
            cameraPosAndTime: SIMD4(eye.x, eye.y, eye.z, motion.elapsedRenderTime),
            sunDirAndExposure: SIMD4(pal.sunDirection.x, pal.sunDirection.y, pal.sunDirection.z, pal.exposure),
            sunColorAndFogDensity: SIMD4(pal.sunColor.x, pal.sunColor.y, pal.sunColor.z, pal.fogDensity),
            skyZenithAndCloud: SIMD4(pal.skyZenith.x, pal.skyZenith.y, pal.skyZenith.z, pal.cloudDensity),
            skyHorizonAndWaterY: SIMD4(pal.skyHorizon.x, pal.skyHorizon.y, pal.skyHorizon.z, waterY),
            fogColorAndRiderDist: SIMD4(pal.fogColor.x, pal.fogColor.y, pal.fogColor.z, Float(motion.displayDistanceMeters)),
            ambientSkyAndSpeed: SIMD4(pal.ambientSky.x, pal.ambientSky.y, pal.ambientSky.z, Float(motion.speedMPS)),
            ambientGroundAndPad: SIMD4(pal.ambientGround.x, pal.ambientGround.y, pal.ambientGround.z, 0),
            waterDeepAndPad: SIMD4(pal.waterDeep.x, pal.waterDeep.y, pal.waterDeep.z, 0),
            waterShallowAndPad: SIMD4(pal.waterShallow.x, pal.waterShallow.y, pal.waterShallow.z, 0)
        )

        guard let cmdBuffer = commandQueue.makeCommandBuffer(),
              let encoder = cmdBuffer.makeRenderCommandEncoder(descriptor: renderPass) else {
            return
        }

        // Pass 1: Procedural California Sky Dome & Drifting Clouds
        encoder.setRenderPipelineState(skyPipeline)
        encoder.setDepthStencilState(skyDepthState)
        encoder.setCullMode(.none)
        encoder.setFragmentBytes(&frameUniforms, length: MemoryLayout<WorldFrameUniforms>.stride, index: 0)
        encoder.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 3)

        // Pass 2: Static World Geometry (Water, Terrain, Road, Guardrails, Arches, Landmarks)
        encoder.setRenderPipelineState(staticOpaquePipeline)
        encoder.setDepthStencilState(depthWriteState)
        encoder.setCullMode(.none)
        encoder.setVertexBytes(&frameUniforms, length: MemoryLayout<WorldFrameUniforms>.stride, index: 1)
        encoder.setFragmentBytes(&frameUniforms, length: MemoryLayout<WorldFrameUniforms>.stride, index: 0)

        var identityDraw = WorldDrawUniforms(
            modelMatrix: matrix_identity_float4x4,
            tintColor: SIMD4(1, 1, 1, 1),
            flags: SIMD4(-1, 1, 0, 0)
        )

        if let waterGPU {
            drawStaticMesh(waterGPU, drawUniforms: &identityDraw, encoder: encoder)
        }
        if let terrainGPU {
            drawStaticMesh(terrainGPU, drawUniforms: &identityDraw, encoder: encoder)
        }
        if let roadGPU {
            drawStaticMesh(roadGPU, drawUniforms: &identityDraw, encoder: encoder)
        }
        if let sceneryGPU {
            drawStaticMesh(sceneryGPU, drawUniforms: &identityDraw, encoder: encoder)
        }

        // Pass 3: Instanced Flora, Hillside Houses, & Mileposts
        if !propBatchesGPU.isEmpty {
            encoder.setRenderPipelineState(instancedOpaquePipeline)
            encoder.setDepthStencilState(depthWriteState)
            encoder.setVertexBytes(&frameUniforms, length: MemoryLayout<WorldFrameUniforms>.stride, index: 1)
            encoder.setFragmentBytes(&frameUniforms, length: MemoryLayout<WorldFrameUniforms>.stride, index: 0)

            for batch in propBatchesGPU {
                encoder.setVertexBuffer(batch.mesh.vertexBuffer, offset: 0, index: 0)
                encoder.setVertexBuffer(batch.instanceBuffer, offset: 0, index: 2)
                encoder.drawIndexedPrimitives(
                    type: .triangle,
                    indexCount: batch.mesh.indexCount,
                    indexType: .uint32,
                    indexBuffer: batch.mesh.indexBuffer,
                    indexBufferOffset: 0,
                    instanceCount: batch.instanceCount
                )
            }
        }

        // Pass 4: Animated 3D Rider Cyclist (shown in Rider Chase & Scenic Drone views)
        if let cyclistGPU, mode != .roadPOV {
            encoder.setRenderPipelineState(staticOpaquePipeline)
            encoder.setDepthStencilState(depthWriteState)
            encoder.setVertexBytes(&frameUniforms, length: MemoryLayout<WorldFrameUniforms>.stride, index: 1)
            encoder.setFragmentBytes(&frameUniforms, length: MemoryLayout<WorldFrameUniforms>.stride, index: 0)

            let laneOffset = min(1.3, (controller.sceneGeometry?.roadHalfWidth ?? 3.6) * 0.36)
            drawAnimatedCyclist(
                buffers: cyclistGPU,
                pose: riderPose,
                lateralOffset: laneOffset,
                wheelAngle: motion.wheelAngleRad,
                crankAngle: motion.crankAngleRad,
                speedMPS: motion.speedMPS,
                gradePercent: motion.gradePercent,
                powerWatts: motion.powerWatts,
                isPacerGhost: false,
                encoder: encoder
            )
        }

        // Pass 5: Translucent Cyan Virtual Pacer Ghost Cyclist (visible in ALL camera modes including Road POV!)
        if controller.showPacer,
           let cyclistGPU,
           let spline,
           let pacerBlendPipeline,
           let depthReadOnlyState {
            let pacerDist = motion.pacerDistanceMeters
            if abs(pacerDist - motion.displayDistanceMeters) < 160.0 {
                let pacerPose = spline.pose(atDistance: pacerDist)
                encoder.setRenderPipelineState(pacerBlendPipeline)
                encoder.setDepthStencilState(depthReadOnlyState)
                encoder.setVertexBytes(&frameUniforms, length: MemoryLayout<WorldFrameUniforms>.stride, index: 1)
                encoder.setFragmentBytes(&frameUniforms, length: MemoryLayout<WorldFrameUniforms>.stride, index: 0)

                let pacerLane = -min(1.0, (controller.sceneGeometry?.roadHalfWidth ?? 3.6) * 0.25)
                drawAnimatedCyclist(
                    buffers: cyclistGPU,
                    pose: pacerPose,
                    lateralOffset: pacerLane,
                    wheelAngle: motion.pacerWheelAngleRad,
                    crankAngle: motion.pacerCrankAngleRad,
                    speedMPS: 5.0,
                    gradePercent: Double(pacerPose.gradePercent),
                    powerWatts: 220,
                    isPacerGhost: true,
                    encoder: encoder
                )
            }
        }

        encoder.endEncoding()
        cmdBuffer.present(drawable)
        cmdBuffer.commit()
    }

    // MARK: - Camera Kinematics (Road POV, Rider Chase, Scenic Drone)

    private func computeCamera(
        mode: WorldCameraMode,
        riderPose: WorldSplinePose,
        spline: World3DSpline?,
        motion: World3DMotionSnapshot,
        dt: Float
    ) -> (eye: SIMD3<Float>, target: SIMD3<Float>, up: SIMD3<Float>) {
        let laneRight = min(1.3, (controller.sceneGeometry?.roadHalfWidth ?? 3.6) * 0.36)
        let lookPoseAhead = spline?.pose(atDistance: motion.displayDistanceMeters + 26.0) ?? riderPose

        let desiredEye: SIMD3<Float>
        let desiredTarget: SIMD3<Float>
        let targetRoll: Float

        switch mode {
        case .roadPOV:
            // Authentic 1st-person handlebar eye-height (1.42m above road crown) with subtle cadence sway & corner bank
            let climbSway = (motion.gradePercent > 7.5 && motion.speedMPS > 1.2)
                ? sin(motion.crankAngleRad) * 0.045
                : 0.0
            desiredEye = riderPose.position
                + riderPose.right * (laneRight + climbSway)
                + SIMD3<Float>(0, 1.44, 0)
            desiredTarget = lookPoseAhead.position
                + lookPoseAhead.right * (laneRight * 0.55)
                + SIMD3<Float>(0, 1.22, 0)
            let speedFactor = Float(WorldMath.clamp(motion.speedMPS / 12.0, min: 0.0, max: 1.0))
            targetRoll = WorldMath.clamp(-riderPose.curvatureRadPerMeter * 1.4 * speedFactor, min: -0.075, max: 0.075)

        case .riderChase:
            // 3rd-person Zwift-style chase camera anchored to riderPose tangent so the full animated cyclist
            // stays framed cleanly left/above the Mini-Map PiP even around sharp right-hand bends!
            let riderPos = riderPose.position + riderPose.right * laneRight
            desiredEye = riderPos
                - riderPose.horizontalForward * 6.0
                + riderPose.right * 0.85
                + SIMD3<Float>(0, 2.30, 0)
            let chaseLookAhead = spline?.pose(atDistance: motion.displayDistanceMeters + 16.0) ?? lookPoseAhead
            let tangentTarget = riderPos + riderPose.forward * 14.0 + riderPose.right * 1.15 + SIMD3<Float>(0, 0.68, 0)
            let curveTarget = chaseLookAhead.position + chaseLookAhead.right * (laneRight + 0.95) + SIMD3<Float>(0, 0.72, 0)
            desiredTarget = simd_mix(tangentTarget, curveTarget, SIMD3<Float>(repeating: 0.45))
            targetRoll = WorldMath.clamp(-riderPose.curvatureRadPerMeter * 0.55, min: -0.035, max: 0.035)

        case .scenicDrone:
            // Sweeping cinematic elevated drone prominently framing the animated 3D rider cyclist + pacer + Bay Area vista
            let riderPos = riderPose.position + riderPose.right * laneRight
            let sideOrbit = -1.6 + sin(motion.elapsedRenderTime * 0.28) * 3.8
            desiredEye = riderPos
                - riderPose.horizontalForward * 10.5
                + riderPose.right * sideOrbit
                + SIMD3<Float>(0, 5.4, 0)
            desiredTarget = riderPos
                + riderPose.forward * 7.5
                + riderPose.right * 0.35
                + SIMD3<Float>(0, 1.05, 0)
            targetRoll = 0
        }

        let smoothAlpha = 1.0 - exp(-dt * (mode == .roadPOV ? 14.0 : 8.0))
        let eye: SIMD3<Float>
        let target: SIMD3<Float>
        if let prevEye = smoothedCamEye, let prevTarget = smoothedCamTarget {
            eye = simd_mix(prevEye, desiredEye, SIMD3<Float>(repeating: smoothAlpha))
            target = simd_mix(prevTarget, desiredTarget, SIMD3<Float>(repeating: smoothAlpha))
        } else {
            eye = desiredEye
            target = desiredTarget
        }
        smoothedCamEye = eye
        smoothedCamTarget = target
        smoothedRoll += (targetRoll - smoothedRoll) * min(1.0, dt * 8.0)

        let baseUp = SIMD3<Float>(0, 1, 0)
        var fwd = simd_normalize(target - eye)
        let yaw = controller.interactiveYawRad
        let pitch = controller.interactivePitchRad
        if abs(yaw) > 0.0005 || abs(pitch) > 0.0005 {
            let cy = cos(yaw), sy = sin(yaw)
            let yawed = SIMD3<Float>(fwd.x * cy + fwd.z * sy, fwd.y, -fwd.x * sy + fwd.z * cy)
            let rightAxis = simd_normalize(simd_cross(yawed, baseUp))
            let cp = cos(pitch), sp = sin(pitch)
            fwd = simd_normalize(yawed * cp + simd_cross(rightAxis, yawed) * sp)
        }
        let adjustedTarget = eye + fwd * max(1.0, simd_length(target - eye))
        let right = simd_normalize(simd_cross(fwd, baseUp))
        let rolledUp = simd_normalize(baseUp * cos(smoothedRoll) + right * sin(smoothedRoll))
        return (eye, adjustedTarget, rolledUp)
    }

    // MARK: - Animated 3D Cyclist Drawing (with Analytical 2-Bone Knee IK)

    private func drawAnimatedCyclist(
        buffers: GPUCyclistBuffers,
        pose: WorldSplinePose,
        lateralOffset: Float,
        wheelAngle: Float,
        crankAngle: Float,
        speedMPS: Double,
        gradePercent: Double,
        powerWatts: Int,
        isPacerGhost: Bool,
        encoder: MTLRenderCommandEncoder
    ) {
        let speedScale = Float(WorldMath.clamp(speedMPS / 12.0, min: 0.0, max: 1.0))
        let cornerLean = WorldMath.clamp(pose.curvatureRadPerMeter * 2.2 * speedScale, min: -0.24, max: 0.24)
        let outOfSaddle = !isPacerGhost && gradePercent > 7.5 && powerWatts > 170
        let climbRock: Float = outOfSaddle ? sin(crankAngle) * 0.095 : 0.0
        let saddleLift: Float = outOfSaddle ? 0.13 : 0.0

        let worldPos = pose.position + pose.right * lateralOffset + SIMD3<Float>(0, 0.05, 0)
        let shiftedPose = WorldSplinePose(
            distanceMeters: pose.distanceMeters,
            position: worldPos,
            forward: pose.forward,
            horizontalForward: pose.horizontalForward,
            right: pose.right,
            up: pose.up,
            headingDegrees: pose.headingDegrees,
            gradePercent: pose.gradePercent,
            curvatureRadPerMeter: pose.curvatureRadPerMeter
        )
        let bikeBase = shiftedPose.bankedBasisMatrix(rollRadians: cornerLean + climbRock)

        let flagVec = isPacerGhost ? SIMD4<Float>(4.0, 0.72, 1.0, 0.0) : SIMD4<Float>(-1.0, 1.0, 0.0, 0.0)
        let tint = isPacerGhost ? SIMD4<Float>(0.25, 0.94, 1.0, 1.0) : SIMD4<Float>(1, 1, 1, 1)

        // 1. Road bike frame
        var draw = WorldDrawUniforms(modelMatrix: bikeBase, tintColor: tint, flags: flagVec)
        drawStaticMesh(buffers.bikeFrame, drawUniforms: &draw, encoder: encoder)

        // 2. Spinning rear & front wheels (rotating around local +X axle)
        let spinMat = WorldMath.rotationX(-wheelAngle)
        for axleZ in [Float(0.50), Float(-0.52)] {
            draw.modelMatrix = bikeBase * WorldMath.translation(SIMD3(0, 0.34, axleZ)) * spinMat
            drawStaticMesh(buffers.wheel, drawUniforms: &draw, encoder: encoder)
        }

        // 3. Rider torso / helmet / arms (lifted slightly if climbing out of saddle)
        let upperOffset = SIMD3<Float>(0, saddleLift, outOfSaddle ? -0.08 : 0.0)
        draw.modelMatrix = bikeBase * WorldMath.translation(upperOffset)
        drawStaticMesh(buffers.riderUpper, drawUniforms: &draw, encoder: encoder)

        // 4. Articulated Left & Right Legs (2-bone knee IK from hip to rotating crank pedal)
        let bb = SIMD3<Float>(0, 0.28, 0.06)
        let crankRadius: Float = 0.172
        let thighLen: Float = 0.43
        let calfLen: Float = 0.42

        for (sideSign, phaseOffset) in [(Float(-1.0), Float(0.0)), (Float(1.0), Float.pi)] {
            let theta = crankAngle + phaseOffset
            let hip = SIMD3<Float>(sideSign * 0.105, 0.99 + saddleLift, 0.23 + (outOfSaddle ? -0.07 : 0))
            let pedal = SIMD3<Float>(
                sideSign * 0.115,
                bb.y + cos(theta) * crankRadius,
                bb.z - sin(theta) * crankRadius
            )
            let knee = solveKnee2D(hip: hip, pedal: pedal, l1: thighLen, l2: calfLen)

            // Thigh (bib shorts color)
            draw.modelMatrix = bikeBase * limbTransform(from: hip, to: knee)
            draw.tintColor = isPacerGhost ? tint : SIMD4(0.14, 0.16, 0.22, 1.0)
            drawStaticMesh(buffers.limbSegment, drawUniforms: &draw, encoder: encoder)

            // Calf + cycling shoe (skin/sock highlight)
            draw.modelMatrix = bikeBase * limbTransform(from: knee, to: pedal)
            draw.tintColor = isPacerGhost ? tint : SIMD4(0.84, 0.67, 0.56, 1.0)
            drawStaticMesh(buffers.limbSegment, drawUniforms: &draw, encoder: encoder)
        }
    }

    /// Analytical 2-bone IK in the sagittal YZ plane (knee bends forward toward -Z).
    private func solveKnee2D(hip: SIMD3<Float>, pedal: SIMD3<Float>, l1: Float, l2: Float) -> SIMD3<Float> {
        let dy = pedal.y - hip.y
        let dz = pedal.z - hip.z
        let dist = max(0.08, min(l1 + l2 - 0.01, hypot(dy, dz)))
        let cosA = WorldMath.clamp((l1 * l1 + dist * dist - l2 * l2) / (2.0 * l1 * dist), min: -1.0, max: 1.0)
        let sinA = sqrt(max(0.0, 1.0 - cosA * cosA))
        let uy = dy / dist
        let uz = dz / dist
        // Forward bend perpendicular to (uy, uz): knee points toward -Z (ahead of rider)
        var py = -uz
        var pz = uy
        if pz > 0 {
            py = -py
            pz = -pz
        }
        let kneeY = hip.y + (uy * cosA + py * sinA) * l1
        let kneeZ = hip.z + (uz * cosA + pz * sinA) * l1
        return SIMD3<Float>((hip.x + pedal.x) * 0.5, kneeY, kneeZ)
    }

    private func limbTransform(from start: SIMD3<Float>, to end: SIMD3<Float>) -> simd_float4x4 {
        let axis = end - start
        let len = max(0.05, simd_length(axis))
        let yDir = axis / len
        let ref: SIMD3<Float> = abs(yDir.x) < 0.9 ? SIMD3(1, 0, 0) : SIMD3(0, 0, 1)
        let zDir = simd_normalize(simd_cross(ref, yDir))
        let xDir = simd_cross(yDir, zDir)
        return simd_float4x4(
            SIMD4<Float>(xDir.x, xDir.y, xDir.z, 0),
            SIMD4<Float>(yDir.x * len, yDir.y * len, yDir.z * len, 0),
            SIMD4<Float>(zDir.x, zDir.y, zDir.z, 0),
            SIMD4<Float>(start.x, start.y, start.z, 1)
        )
    }

    private func drawStaticMesh(
        _ mesh: GPUMesh,
        drawUniforms: inout WorldDrawUniforms,
        encoder: MTLRenderCommandEncoder
    ) {
        encoder.setVertexBuffer(mesh.vertexBuffer, offset: 0, index: 0)
        encoder.setVertexBytes(&drawUniforms, length: MemoryLayout<WorldDrawUniforms>.stride, index: 2)
        encoder.drawIndexedPrimitives(
            type: .triangle,
            indexCount: mesh.indexCount,
            indexType: .uint32,
            indexBuffer: mesh.indexBuffer,
            indexBufferOffset: 0
        )
    }
}

// MARK: - Non-Metal Defensive Fallback

private struct World3DFallbackView: View {
    let atmosphere: WorldAtmosphere
    let biome: WorldBiome

    var body: some View {
        let pal = atmosphere.palette
        LinearGradient(
            colors: [
                Color(red: Double(pal.skyZenith.x), green: Double(pal.skyZenith.y), blue: Double(pal.skyZenith.z)),
                Color(red: Double(pal.skyHorizon.x), green: Double(pal.skyHorizon.y), blue: Double(pal.skyHorizon.z)),
                Color(red: 0.14, green: 0.18, blue: 0.16)
            ],
            startPoint: .top,
            endPoint: .bottom
        )
        .ignoresSafeArea()
    }
}
