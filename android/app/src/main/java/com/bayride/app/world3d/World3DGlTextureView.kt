package com.bayride.app.world3d

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.util.Log
import android.view.Choreographer
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import com.bayride.app.model.SurfaceType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/**
 * Native 60fps OpenGL ES 3.0 3D Cycling World View hosted on a Compose-friendly `TextureView`
 * with a 24-bit depth buffer, hardware-instanced California flora/buildings, iconic Bay Area
 * landmarks, procedural crowned road, specular water, and articulated cyclist + virtual pacer.
 */
@Composable
fun World3DSurface(
    controller: World3DSessionController,
    interactiveLook: Boolean = true,
    modifier: Modifier = Modifier
) {
    val scene by controller.scene.collectAsState()
    var glFailed by remember { mutableStateOf(false) }
    val viewRef = remember { AtomicReference<World3DGlTextureView?>(null) }

    val dragModifier = if (interactiveLook) {
        Modifier.pointerInput(controller) {
            detectDragGestures(
                onDragEnd = { viewRef.get()?.endUserLook() },
                onDragCancel = { viewRef.get()?.endUserLook() },
                onDrag = { change, dragAmount ->
                    change.consume()
                    val yawDelta = -(dragAmount.x / max(1f, size.width.toFloat())) * 2.0f
                    val pitchDelta = (dragAmount.y / max(1f, size.height.toFloat())) * 1.0f
                    viewRef.get()?.applyUserLookDrag(yawDelta, pitchDelta)
                }
            )
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF1A3A6A), Color(0xFF5D7A96), Color(0xFF0A0F1C))
                )
            )
            .then(dragModifier)
    ) {
        if (!glFailed) {
            DisposableEffect(controller) {
                onDispose {
                    viewRef.get()?.releaseRenderer()
                    viewRef.set(null)
                }
            }

            AndroidView(
                factory = { ctx ->
                    World3DGlTextureView(
                        context = ctx,
                        sceneProvider = { controller.scene.value },
                        telemetryProvider = { controller.telemetryRef.get() },
                        onGlFailure = { glFailed = true }
                    ).also { view ->
                        viewRef.set(view)
                        view.setSceneGeometry(scene)
                    }
                },
                update = { view ->
                    viewRef.set(view)
                    view.setSceneGeometry(scene)
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * Custom `TextureView` managing an EGL14 + GLES 3.0 render thread synced via `Choreographer`
 * with adaptive software-GPU pacing (keeps emulator & real phones silky smooth without starving UI).
 */
class World3DGlTextureView(
    context: Context,
    private val sceneProvider: () -> World3DSceneGeometry?,
    private val telemetryProvider: () -> World3DRenderTelemetry,
    private val onGlFailure: () -> Unit
) : TextureView(context), TextureView.SurfaceTextureListener {

    private val sceneRef = AtomicReference<World3DSceneGeometry?>(null)
    private var renderThread: World3DRenderThread? = null
    private var choreographerRunning = false

    @Volatile private var userYawRad = 0f
    @Volatile private var userPitchRad = 0f
    @Volatile private var userDragging = false

    private val vsyncCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!choreographerRunning) return
            renderThread?.requestFrame(frameTimeNanos, userYawRad, userPitchRad, userDragging)
            if (!userDragging && (abs(userYawRad) > 0.001f || abs(userPitchRad) > 0.001f)) {
                val decay = exp(-5.5 * 0.016).toFloat()
                userYawRad *= decay
                userPitchRad *= decay
                if (abs(userYawRad) < 0.002f) userYawRad = 0f
                if (abs(userPitchRad) < 0.002f) userPitchRad = 0f
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    fun setSceneGeometry(geometry: World3DSceneGeometry?) {
        val prev = sceneRef.getAndSet(geometry)
        if (prev !== geometry) {
            renderThread?.notifySceneChanged()
        }
    }

    fun applyUserLookDrag(deltaYawRad: Float, deltaPitchRad: Float) {
        userDragging = true
        userYawRad = (userYawRad + deltaYawRad).coerceIn(-1.65f, 1.65f)
        userPitchRad = (userPitchRad + deltaPitchRad).coerceIn(-0.42f, 0.42f)
    }

    fun endUserLook() {
        userDragging = false
    }

    fun releaseRenderer() {
        stopChoreographer()
        renderThread?.requestExitAndWait()
        renderThread = null
    }

    private fun startChoreographer() {
        if (choreographerRunning) return
        choreographerRunning = true
        Choreographer.getInstance().postFrameCallback(vsyncCallback)
    }

    private fun stopChoreographer() {
        if (!choreographerRunning) return
        choreographerRunning = false
        Choreographer.getInstance().removeFrameCallback(vsyncCallback)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        releaseRenderer()
        val thread = World3DRenderThread(
            surfaceTexture = surface,
            initialWidth = width,
            initialHeight = height,
            sceneProvider = { sceneProvider() ?: sceneRef.get() },
            telemetryProvider = telemetryProvider,
            onGlFailure = { post { onGlFailure() } }
        )
        renderThread = thread
        thread.start()
        startChoreographer()
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderThread?.onResize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        releaseRenderer()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    // ─── Dedicated EGL14 + GLES 3.0 3D Render Thread ────────────────────────────

    private class World3DRenderThread(
        private val surfaceTexture: SurfaceTexture,
        initialWidth: Int,
        initialHeight: Int,
        private val sceneProvider: () -> World3DSceneGeometry?,
        private val telemetryProvider: () -> World3DRenderTelemetry,
        private val onGlFailure: () -> Unit
    ) : Thread("BayRideWorld3DGL") {

        private val lock = ReentrantLock()
        private val wake = lock.newCondition()
        private val running = AtomicBoolean(true)

        private var framePending = true
        private var sceneDirty = true
        private var surfaceW = max(1, initialWidth)
        private var surfaceH = max(1, initialHeight)
        private var latestFrameNanos = System.nanoTime()
        private var userYaw = 0f
        private var userPitch = 0f
        private var minFrameGapNanos = 16_000_000L
        private var lastDrawnNanos = 0L

        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

        // Programs
        private var skyProg = 0
        private var staticProg = 0
        private var roadProg = 0
        private var instProg = 0
        private var waterProg = 0
        private var skyQuadVao = 0
        private var skyQuadVbo = 0

        // Uploaded scene GPU buffers
        private var uploadedScene: World3DSceneGeometry? = null
        private var terrainBuf: GpuIndexedMesh? = null
        private var roadBuf: GpuIndexedMesh? = null
        private var fixturesBuf: GpuIndexedMesh? = null
        private var waterBuf: GpuIndexedMesh? = null
        private val sceneryBufs = mutableListOf<GpuInstancedMesh>()
        private var cyclistBikeBuf: GpuIndexedMesh? = null
        private var cyclistWheelBuf: GpuIndexedMesh? = null
        private var cyclistTorsoBuf: GpuIndexedMesh? = null
        private var cyclistUpperLegBuf: GpuIndexedMesh? = null
        private var cyclistLowerLegBuf: GpuIndexedMesh? = null

        // Continuous animation state
        private var animTimeSec = 0f
        private var crankAngleRad = 0f
        private var pacerCrankRad = 1.4f
        private var lastAnimNanos = System.nanoTime()

        private data class GpuIndexedMesh(val vao: Int, val vbo: Int, val ebo: Int, val indexCount: Int)
        private data class GpuInstancedMesh(val vao: Int, val vbo: Int, val ebo: Int, val instVbo: Int, val indexCount: Int, val instanceCount: Int)

        fun requestFrame(frameNanos: Long, yaw: Float, pitch: Float, dragging: Boolean) {
            lock.withLock {
                latestFrameNanos = frameNanos
                userYaw = yaw
                userPitch = pitch
                if (dragging || (frameNanos - lastDrawnNanos) >= minFrameGapNanos) {
                    framePending = true
                    wake.signalAll()
                }
            }
        }

        fun notifySceneChanged() {
            lock.withLock {
                sceneDirty = true
                framePending = true
                wake.signalAll()
            }
        }

        fun onResize(width: Int, height: Int) {
            lock.withLock {
                surfaceW = max(1, width)
                surfaceH = max(1, height)
                framePending = true
                wake.signalAll()
            }
        }

        fun requestExitAndWait() {
            running.set(false)
            lock.withLock { wake.signalAll() }
            runCatching { join(600L) }
        }

        override fun run() {
            if (!initEgl() || !initShaders()) {
                cleanupGl()
                onGlFailure()
                return
            }

            while (running.get()) {
                var w = 1
                var h = 1
                var frameNanos = System.nanoTime()
                var yaw = 0f
                var pitch = 0f
                var needUpload = false
                lock.withLock {
                    while (running.get() && !framePending) {
                        runCatching { wake.await(80L, TimeUnit.MILLISECONDS) }
                    }
                    if (!running.get()) return@withLock
                    framePending = false
                    w = surfaceW
                    h = surfaceH
                    frameNanos = latestFrameNanos
                    yaw = userYaw
                    pitch = userPitch
                    needUpload = sceneDirty
                    sceneDirty = false
                }
                if (!running.get()) break

                val t0 = System.nanoTime()
                if (needUpload || uploadedScene !== sceneProvider()) {
                    uploadSceneIfNeeded(sceneProvider())
                }
                drawFrame(w, h, frameNanos, yaw, pitch)
                val drawDurationMs = (System.nanoTime() - t0) / 1_000_000L
                lastDrawnNanos = System.nanoTime()
                // Adaptive pacing: real mobile GPU (<12ms) runs full 60fps; software SwiftShader yields gently
                minFrameGapNanos = if (drawDurationMs > 24L) 34_000_000L else 15_000_000L
            }

            cleanupGl()
        }

        private fun initEgl(): Boolean {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false

            val ver = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, ver, 0, ver, 1)) return false

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x00000040, // EGL_OPENGL_ES3_BIT_KHR
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 24,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0) ||
                numConfigs[0] <= 0
            ) {
                return false
            }
            val cfg = configs[0] ?: return false
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, cfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false

            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, cfg, surfaceTexture, intArrayOf(EGL14.EGL_NONE), 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) return false

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false
            EGL14.eglSwapInterval(eglDisplay, 1)
            return true
        }

        private fun initShaders(): Boolean {
            skyProg = buildProgram(World3DShaders.SKY_VERTEX, World3DShaders.SKY_FRAGMENT, "Sky")
            staticProg = buildProgram(World3DShaders.STATIC_VERTEX, World3DShaders.STATIC_FRAGMENT, "Static")
            roadProg = buildProgram(World3DShaders.ROAD_VERTEX, World3DShaders.ROAD_FRAGMENT, "Road")
            instProg = buildProgram(World3DShaders.INSTANCED_VERTEX, World3DShaders.INSTANCED_FRAGMENT, "Instanced")
            waterProg = buildProgram(World3DShaders.WATER_VERTEX, World3DShaders.WATER_FRAGMENT, "Water")
            if (skyProg == 0 || staticProg == 0 || roadProg == 0 || instProg == 0 || waterProg == 0) {
                return false
            }

            // Full-screen sky quad VAO
            val vaoIds = IntArray(1)
            val vboIds = IntArray(1)
            GLES30.glGenVertexArrays(1, vaoIds, 0)
            GLES30.glGenBuffers(1, vboIds, 0)
            skyQuadVao = vaoIds[0]
            skyQuadVbo = vboIds[0]
            GLES30.glBindVertexArray(skyQuadVao)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skyQuadVbo)
            val quadData = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quadData.size * 4, toFloatBuffer(quadData), GLES30.GL_STATIC_DRAW)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
            GLES30.glBindVertexArray(0)
            return true
        }

        private fun buildProgram(vsSrc: String, fsSrc: String, label: String): Int {
            val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc, "${label}VS")
            val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc, "${label}FS")
            if (vs == 0 || fs == 0) return 0
            val prog = GLES30.glCreateProgram()
            GLES30.glAttachShader(prog, vs)
            GLES30.glAttachShader(prog, fs)
            GLES30.glLinkProgram(prog)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, ok, 0)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            if (ok[0] == 0) {
                Log.e(TAG, "GLSL link failed ($label): ${GLES30.glGetProgramInfoLog(prog)}")
                GLES30.glDeleteProgram(prog)
                return 0
            }
            return prog
        }

        private fun compileShader(type: Int, src: String, label: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                Log.e(TAG, "GLSL compile failed ($label): ${GLES30.glGetShaderInfoLog(s)}")
                GLES30.glDeleteShader(s)
                return 0
            }
            return s
        }

        private fun uploadSceneIfNeeded(scene: World3DSceneGeometry?) {
            if (scene === uploadedScene) return
            deleteSceneBuffers()
            uploadedScene = scene
            if (scene == null) return

            terrainBuf = uploadStaticMesh(scene.terrainMesh)
            roadBuf = uploadRoadMesh(scene.roadMesh)
            fixturesBuf = uploadStaticMesh(scene.fixturesAndLandmarksMesh)
            waterBuf = uploadWaterMesh(scene.waterMesh)
            for (batch in scene.sceneryBatches) {
                uploadInstancedBatch(batch)?.let { sceneryBufs.add(it) }
            }
            cyclistBikeBuf = uploadStaticMesh(scene.cyclistMeshes.bikeFrame)
            cyclistWheelBuf = uploadStaticMesh(scene.cyclistMeshes.wheel)
            cyclistTorsoBuf = uploadStaticMesh(scene.cyclistMeshes.torsoAndHead)
            cyclistUpperLegBuf = uploadStaticMesh(scene.cyclistMeshes.upperLeg)
            cyclistLowerLegBuf = uploadStaticMesh(scene.cyclistMeshes.lowerLeg)
        }

        private fun uploadStaticMesh(mesh: StaticMeshData): GpuIndexedMesh? {
            if (mesh.indexCount == 0) return null
            val vao = IntArray(1); val bufs = IntArray(2)
            GLES30.glGenVertexArrays(1, vao, 0)
            GLES30.glGenBuffers(2, bufs, 0)
            GLES30.glBindVertexArray(vao[0])
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.vertices.size * 4, toFloatBuffer(mesh.vertices), GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufs[1])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 4, toIntBuffer(mesh.indices), GLES30.GL_STATIC_DRAW)

            val stride = StaticMeshData.STRIDE_BYTES
            GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12)
            GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, stride, 24)
            GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, stride, 36)
            GLES30.glBindVertexArray(0)
            return GpuIndexedMesh(vao[0], bufs[0], bufs[1], mesh.indexCount)
        }

        private fun uploadRoadMesh(mesh: RoadMeshData): GpuIndexedMesh? {
            if (mesh.indexCount == 0) return null
            val vao = IntArray(1); val bufs = IntArray(2)
            GLES30.glGenVertexArrays(1, vao, 0)
            GLES30.glGenBuffers(2, bufs, 0)
            GLES30.glBindVertexArray(vao[0])
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.vertices.size * 4, toFloatBuffer(mesh.vertices), GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufs[1])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 4, toIntBuffer(mesh.indices), GLES30.GL_STATIC_DRAW)

            val stride = RoadMeshData.STRIDE_BYTES
            GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12)
            GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 24)
            GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, stride, 32)
            GLES30.glBindVertexArray(0)
            return GpuIndexedMesh(vao[0], bufs[0], bufs[1], mesh.indexCount)
        }

        private fun uploadWaterMesh(mesh: WaterMeshData): GpuIndexedMesh? {
            if (mesh.indexCount == 0) return null
            val vao = IntArray(1); val bufs = IntArray(2)
            GLES30.glGenVertexArrays(1, vao, 0)
            GLES30.glGenBuffers(2, bufs, 0)
            GLES30.glBindVertexArray(vao[0])
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.vertices.size * 4, toFloatBuffer(mesh.vertices), GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufs[1])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 4, toIntBuffer(mesh.indices), GLES30.GL_STATIC_DRAW)

            val stride = WaterMeshData.STRIDE_BYTES
            GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12)
            GLES30.glBindVertexArray(0)
            return GpuIndexedMesh(vao[0], bufs[0], bufs[1], mesh.indexCount)
        }

        private fun uploadInstancedBatch(batch: InstancedSceneryBatch): GpuInstancedMesh? {
            if (batch.instanceCount == 0 || batch.archetype.indexCount == 0) return null
            val vao = IntArray(1); val bufs = IntArray(3)
            GLES30.glGenVertexArrays(1, vao, 0)
            GLES30.glGenBuffers(3, bufs, 0)
            GLES30.glBindVertexArray(vao[0])

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, batch.archetype.vertices.size * 4, toFloatBuffer(batch.archetype.vertices), GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufs[1])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, batch.archetype.indices.size * 4, toIntBuffer(batch.archetype.indices), GLES30.GL_STATIC_DRAW)

            val stride = StaticMeshData.STRIDE_BYTES
            GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12)
            GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, stride, 24)
            GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, stride, 36)

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[2])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, batch.instances.size * 4, toFloatBuffer(batch.instances), GLES30.GL_STATIC_DRAW)
            val instStride = InstancedSceneryBatch.INSTANCE_STRIDE_BYTES
            GLES30.glEnableVertexAttribArray(4); GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, instStride, 0)
            GLES30.glVertexAttribDivisor(4, 1)
            GLES30.glEnableVertexAttribArray(5); GLES30.glVertexAttribPointer(5, 4, GLES30.GL_FLOAT, false, instStride, 16)
            GLES30.glVertexAttribDivisor(5, 1)

            GLES30.glBindVertexArray(0)
            return GpuInstancedMesh(vao[0], bufs[0], bufs[1], bufs[2], batch.archetype.indexCount, batch.instanceCount)
        }

        private fun drawFrame(width: Int, height: Int, frameNanos: Long, yaw: Float, pitch: Float) {
            val dt = ((frameNanos - lastAnimNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
            lastAnimNanos = frameNanos

            val tel = telemetryProvider()
            if (!tel.isPaused) {
                animTimeSec += dt
                val cadenceHz = (tel.cadenceRPM.toFloat().coerceIn(20f, 130f) / 60f)
                crankAngleRad = (crankAngleRad + cadenceHz * 2f * PI.toFloat() * dt) % (2f * PI.toFloat())
                pacerCrankRad = (pacerCrankRad + (88f / 60f) * 2f * PI.toFloat() * dt) % (2f * PI.toFloat())
            }

            val palette = AtmospherePalette.forAtmosphere(tel.atmosphere)
            val aspect = width.toFloat() / max(1, height).toFloat()

            GLES30.glViewport(0, 0, width, height)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glClearColor(palette.horizonColor[0], palette.horizonColor[1], palette.horizonColor[2], 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

            val scene = uploadedScene
            val routeMismatch = scene != null && tel.routeId.isNotEmpty() && scene.pack.routeId != tel.routeId
            if (scene == null || routeMismatch) {
                // Render atmospheric sky dome cleanly while the active route geometry finishes building (<100ms)
                drawSky(
                    camForward = Vec3(0f, 0.05f, -1f).normalized(),
                    camRight = Vec3(1f, 0f, 0f),
                    camUp = Vec3(0f, 1f, 0f),
                    vfovRad = 1.05f,
                    aspect = aspect,
                    palette = palette
                )
                EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                return
            }

            val sinceAnchorSec = ((frameNanos - tel.anchorNanos) / 1_000_000_000.0).coerceAtLeast(0.0)
            val liveDistance = World3DSpline.deadReckonDistance(
                anchorDistanceMeters = tel.distanceMeters,
                speedMPS = tel.speedMPS,
                elapsedSeconds = sinceAnchorSec,
                totalRouteDistanceMeters = scene.spline.totalDistanceMeters,
                isPaused = tel.isPaused
            )
            val pacerLiveDist = World3DSpline.deadReckonDistance(
                anchorDistanceMeters = tel.pacerDistanceMeters,
                speedMPS = tel.pacerSpeedMPS,
                elapsedSeconds = sinceAnchorSec,
                totalRouteDistanceMeters = scene.spline.totalDistanceMeters,
                isPaused = tel.isPaused
            )

            val cam = scene.spline.computeCameraFrame(
                distanceMeters = liveDistance,
                speedMPS = tel.speedMPS,
                preset = tel.cameraPreset,
                elapsedSeconds = animTimeSec.toDouble(),
                userYawRad = yaw,
                userPitchRad = pitch,
                aspect = aspect
            )

            val proj = Mat4.perspective(cam.vfovRad, aspect, near = 0.45f, far = 18_500f)
            val view = Mat4.lookAt(cam.eye, cam.target, cam.up)
            val viewProj = Mat4.multiply(proj, view)
            val identity = Mat4.identity()

            // 1. Sky Dome (background depth = 0.9999)
            GLES30.glDepthMask(false)
            drawSky(cam.forward, cam.right, cam.up, cam.vfovRad, aspect, palette)
            GLES30.glDepthMask(true)

            // 2. Water Plane (Bay / Pacific / Reservoirs)
            waterBuf?.let { wb ->
                GLES30.glUseProgram(waterProg)
                GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(waterProg, "uViewProj"), 1, false, viewProj, 0)
                setCommonEnvUniforms(waterProg, cam.eye, palette)
                GLES30.glUniform3fv(GLES30.glGetUniformLocation(waterProg, "uWaterDeepColor"), 1, palette.waterDeepColor, 0)
                GLES30.glUniform3fv(GLES30.glGetUniformLocation(waterProg, "uWaterShallowColor"), 1, palette.waterShallowColor, 0)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(waterProg, "uTime"), animTimeSec)
                GLES30.glBindVertexArray(wb.vao)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, wb.indexCount, GLES30.GL_UNSIGNED_INT, 0)
                GLES30.glBindVertexArray(0)
            }

            // 3. Stitched Real-DEM Terrain Corridor + Guardrails & Iconic Landmarks
            GLES30.glUseProgram(staticProg)
            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(staticProg, "uViewProj"), 1, false, viewProj, 0)
            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(staticProg, "uModel"), 1, false, identity, 0)
            setCommonEnvUniforms(staticProg, cam.eye, palette)
            GLES30.glUniform4f(GLES30.glGetUniformLocation(staticProg, "uTintOverride"), 1f, 1f, 1f, 1f)
            terrainBuf?.let { tb ->
                GLES30.glBindVertexArray(tb.vao)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, tb.indexCount, GLES30.GL_UNSIGNED_INT, 0)
            }
            fixturesBuf?.let { fb ->
                GLES30.glBindVertexArray(fb.vao)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, fb.indexCount, GLES30.GL_UNSIGNED_INT, 0)
            }
            GLES30.glBindVertexArray(0)

            // 4. Crowned Procedural 3D Road Ribbon (slight polygon offset prevents any grazing-angle z-fight)
            roadBuf?.let { rb ->
                GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
                GLES30.glPolygonOffset(-1.0f, -1.0f)
                GLES30.glUseProgram(roadProg)
                GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(roadProg, "uViewProj"), 1, false, viewProj, 0)
                setCommonEnvUniforms(roadProg, cam.eye, palette)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(roadProg, "uRoadHalfWidth"), scene.roadHalfWidthMeters)
                GLES30.glUniform1i(GLES30.glGetUniformLocation(roadProg, "uHasCenterline"), if (scene.pack.hasCenterline) 1 else 0)
                val surfaceKind = when (tel.surfaceType) {
                    SurfaceType.pavedSmooth -> 0
                    SurfaceType.pavedRough -> 1
                    SurfaceType.gravel -> 2
                    SurfaceType.dirt -> 3
                }
                GLES30.glUniform1i(GLES30.glGetUniformLocation(roadProg, "uSurfaceKind"), surfaceKind)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(roadProg, "uTime"), animTimeSec)
                GLES30.glBindVertexArray(rb.vao)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, rb.indexCount, GLES30.GL_UNSIGNED_INT, 0)
                GLES30.glBindVertexArray(0)
                GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
            }

            // 5. Hardware-Instanced Biome Flora & SF Hillside Houses
            if (sceneryBufs.isNotEmpty()) {
                GLES30.glUseProgram(instProg)
                GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(instProg, "uViewProj"), 1, false, viewProj, 0)
                setCommonEnvUniforms(instProg, cam.eye, palette)
                for (batch in sceneryBufs) {
                    GLES30.glBindVertexArray(batch.vao)
                    GLES30.glDrawElementsInstanced(
                        GLES30.GL_TRIANGLES,
                        batch.indexCount,
                        GLES30.GL_UNSIGNED_INT,
                        0,
                        batch.instanceCount
                    )
                }
                GLES30.glBindVertexArray(0)
            }

            // 6. Articulated 3D Rider Cyclist (visible in RiderChase & ScenicDrone)
            if (tel.cameraPreset != WorldCameraPreset.RoadPOV) {
                val riderPose = scene.spline.sampleAt(liveDistance)
                drawArticulatedCyclist(
                    viewProj = viewProj,
                    camEye = cam.eye,
                    palette = palette,
                    pose = riderPose,
                    laneRightOffset = 1.10f,
                    wheelSpinRad = (liveDistance / 0.34).toFloat(),
                    crankRad = crankAngleRad,
                    speedMPS = tel.speedMPS.toFloat(),
                    isOutOfSaddle = tel.gradePercent >= 7.5 && tel.powerWatts > 120,
                    tintR = 1f, tintG = 1f, tintB = 1f, alpha = 1f
                )
            }

            // 7. Virtual Pacer Ghost Cyclist (visible ahead in ALL camera modes including Road POV!)
            if (tel.showPacer && abs(pacerLiveDist - liveDistance) in 2.5..240.0) {
                val pacerPose = scene.spline.sampleAt(pacerLiveDist)
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                drawArticulatedCyclist(
                    viewProj = viewProj,
                    camEye = cam.eye,
                    palette = palette,
                    pose = pacerPose,
                    laneRightOffset = 0.65f,
                    wheelSpinRad = (pacerLiveDist / 0.34).toFloat(),
                    crankRad = pacerCrankRad,
                    speedMPS = tel.pacerSpeedMPS.toFloat(),
                    isOutOfSaddle = pacerPose.gradePercent >= 7.5,
                    tintR = 0.08f, tintG = 0.90f, tintB = 1.0f, alpha = 0.68f
                )
                GLES30.glDisable(GLES30.GL_BLEND)
            }

            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }

        private fun drawSky(
            camForward: Vec3,
            camRight: Vec3,
            camUp: Vec3,
            vfovRad: Float,
            aspect: Float,
            palette: AtmospherePalette
        ) {
            GLES30.glUseProgram(skyProg)
            GLES30.glUniform3f(GLES30.glGetUniformLocation(skyProg, "uCamForward"), camForward.x, camForward.y, camForward.z)
            GLES30.glUniform3f(GLES30.glGetUniformLocation(skyProg, "uCamRight"), camRight.x, camRight.y, camRight.z)
            GLES30.glUniform3f(GLES30.glGetUniformLocation(skyProg, "uCamUp"), camUp.x, camUp.y, camUp.z)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(skyProg, "uTanHalfV"), tan(vfovRad * 0.5f))
            GLES30.glUniform1f(GLES30.glGetUniformLocation(skyProg, "uAspect"), aspect)
            GLES30.glUniform3f(GLES30.glGetUniformLocation(skyProg, "uSunDir"), palette.sunDirection.x, palette.sunDirection.y, palette.sunDirection.z)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(skyProg, "uSunColor"), 1, palette.sunColor, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(skyProg, "uZenithColor"), 1, palette.zenithColor, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(skyProg, "uHorizonColor"), 1, palette.horizonColor, 0)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(skyProg, "uCloudCoverage"), palette.cloudCoverage)
            GLES30.glUniform1f(GLES30.glGetUniformLocation(skyProg, "uTime"), animTimeSec)
            GLES30.glBindVertexArray(skyQuadVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glBindVertexArray(0)
        }

        private fun drawArticulatedCyclist(
            viewProj: FloatArray,
            camEye: Vec3,
            palette: AtmospherePalette,
            pose: SplinePose,
            laneRightOffset: Float,
            wheelSpinRad: Float,
            crankRad: Float,
            speedMPS: Float,
            isOutOfSaddle: Boolean,
            tintR: Float,
            tintG: Float,
            tintB: Float,
            alpha: Float
        ) {
            val bikeBuf = cyclistBikeBuf ?: return
            val wheelBuf = cyclistWheelBuf ?: return
            val torsoBuf = cyclistTorsoBuf ?: return
            val upperLegBuf = cyclistUpperLegBuf ?: return
            val lowerLegBuf = cyclistLowerLegBuf ?: return

            GLES30.glUseProgram(staticProg)
            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(staticProg, "uViewProj"), 1, false, viewProj, 0)
            setCommonEnvUniforms(staticProg, camEye, palette)
            GLES30.glUniform4f(GLES30.glGetUniformLocation(staticProg, "uTintOverride"), tintR, tintG, tintB, alpha)
            val uModel = GLES30.glGetUniformLocation(staticProg, "uModel")

            // Bike world root basis (right-handed det=+1: +Z = spline forward, +Y = spline up, +X = -spline right)
            val groundOrigin = pose.position + pose.right * laneRightOffset + pose.up * 0.055f
            val bankRad = (pose.curvatureRadPerMeter * speedMPS * 0.65f).coerceIn(-0.18f, 0.18f)
            val rockRad = if (isOutOfSaddle) sin(crankRad) * 0.08f else 0f
            val rootBasis = Mat4.fromBasis(groundOrigin, -pose.right, pose.up, pose.forward)
            val bikeModel = Mat4.multiply(rootBasis, Mat4.rotateZ(-(bankRad + rockRad)))

            fun drawPart(buf: GpuIndexedMesh, localMat: FloatArray) {
                val m = Mat4.multiply(bikeModel, localMat)
                GLES30.glUniformMatrix4fv(uModel, 1, false, m, 0)
                GLES30.glBindVertexArray(buf.vao)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, buf.indexCount, GLES30.GL_UNSIGNED_INT, 0)
            }

            // Bike frame
            drawPart(bikeBuf, Mat4.identity())

            // Spinning rear & front wheels synced to live distance
            val wheelSpin = Mat4.rotateX(wheelSpinRad)
            drawPart(wheelBuf, Mat4.multiply(Mat4.translate(0f, 0.34f, -0.52f), wheelSpin))
            drawPart(wheelBuf, Mat4.multiply(Mat4.translate(0f, 0.34f, 0.52f), wheelSpin))

            // Torso + aero helmet + arms (lifts out of saddle on steep climbs > 7.5%!)
            val hipY = if (isOutOfSaddle) 1.12f else 0.96f
            val hipZ = if (isOutOfSaddle) -0.10f else -0.22f
            val torsoPitch = if (isOutOfSaddle) 0.10f else 0.0f
            drawPart(torsoBuf, Mat4.multiply(Mat4.translate(0f, hipY, hipZ), Mat4.rotateX(torsoPitch)))

            // Articulated left & right pedaling legs (2-link IK around bottom bracket at z=-0.06, y=0.30)
            val crankR = 0.17f
            val bbY = 0.30f
            val bbZ = -0.06f
            for (side in 0..1) {
                val sx = if (side == 0) -0.12f else 0.12f
                val phase = crankRad + (if (side == 1) PI.toFloat() else 0f)
                val footZ = bbZ + cos(phase) * crankR
                val footY = bbY + sin(phase) * crankR

                val dz = footZ - hipZ
                val dy = footY - hipY
                val dist = max(0.20f, kotlin.math.sqrt(dz * dz + dy * dy).coerceAtMost(0.80f))
                val baseAngle = atan2(dz, -dy)
                val kneeBend = kotlin.math.acos((dist / 0.84f).coerceIn(-0.98f, 0.98f))
                val thighAngle = baseAngle + kneeBend

                val kneeZ = hipZ + sin(thighAngle) * 0.42f
                val kneeY = hipY - cos(thighAngle) * 0.42f
                val shinAngle = atan2(footZ - kneeZ, -(footY - kneeY))

                drawPart(upperLegBuf, Mat4.multiply(Mat4.translate(sx, hipY, hipZ), Mat4.rotateX(-thighAngle)))
                drawPart(lowerLegBuf, Mat4.multiply(Mat4.translate(sx, kneeY, kneeZ), Mat4.rotateX(-shinAngle)))
            }
            GLES30.glBindVertexArray(0)
        }

        private fun setCommonEnvUniforms(prog: Int, camEye: Vec3, palette: AtmospherePalette) {
            GLES30.glUniform3f(GLES30.glGetUniformLocation(prog, "uCamPos"), camEye.x, camEye.y, camEye.z)
            GLES30.glUniform3f(GLES30.glGetUniformLocation(prog, "uSunDir"), palette.sunDirection.x, palette.sunDirection.y, palette.sunDirection.z)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(prog, "uSunColor"), 1, palette.sunColor, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(prog, "uZenithColor"), 1, palette.zenithColor, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(prog, "uHorizonColor"), 1, palette.horizonColor, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(prog, "uFogColor"), 1, palette.fogColor, 0)
            val ambLoc = GLES30.glGetUniformLocation(prog, "uGroundAmbient")
            if (ambLoc >= 0) {
                GLES30.glUniform3fv(ambLoc, 1, palette.groundAmbient, 0)
            }
            GLES30.glUniform1f(GLES30.glGetUniformLocation(prog, "uFogDensity"), palette.fogDensity)
        }

        private fun deleteSceneBuffers() {
            fun del(m: GpuIndexedMesh?) {
                if (m == null) return
                GLES30.glDeleteVertexArrays(1, intArrayOf(m.vao), 0)
                GLES30.glDeleteBuffers(2, intArrayOf(m.vbo, m.ebo), 0)
            }
            del(terrainBuf); terrainBuf = null
            del(roadBuf); roadBuf = null
            del(fixturesBuf); fixturesBuf = null
            del(waterBuf); waterBuf = null
            del(cyclistBikeBuf); cyclistBikeBuf = null
            del(cyclistWheelBuf); cyclistWheelBuf = null
            del(cyclistTorsoBuf); cyclistTorsoBuf = null
            del(cyclistUpperLegBuf); cyclistUpperLegBuf = null
            del(cyclistLowerLegBuf); cyclistLowerLegBuf = null
            for (b in sceneryBufs) {
                GLES30.glDeleteVertexArrays(1, intArrayOf(b.vao), 0)
                GLES30.glDeleteBuffers(3, intArrayOf(b.vbo, b.ebo, b.instVbo), 0)
            }
            sceneryBufs.clear()
            uploadedScene = null
        }

        private fun cleanupGl() {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY && eglContext != EGL14.EGL_NO_CONTEXT) {
                deleteSceneBuffers()
                if (skyQuadVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(skyQuadVao), 0)
                if (skyQuadVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(skyQuadVbo), 0)
                for (p in intArrayOf(skyProg, staticProg, roadProg, instProg, waterProg)) {
                    if (p != 0) GLES30.glDeleteProgram(p)
                }
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            }
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglTerminate(eglDisplay)
                eglDisplay = EGL14.EGL_NO_DISPLAY
            }
        }

        private fun toFloatBuffer(arr: FloatArray): FloatBuffer = ByteBuffer
            .allocateDirect(arr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(arr); position(0) }

        private fun toIntBuffer(arr: IntArray): IntBuffer = ByteBuffer
            .allocateDirect(arr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asIntBuffer()
            .apply { put(arr); position(0) }
    }

    companion object {
        private const val TAG = "World3DGlTextureView"
    }
}
