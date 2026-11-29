package dk.sdu.eit.furnituremeasure.ar

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix as GraphicsMatrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import android.opengl.GLES30
import android.opengl.Matrix
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.ar.core.Camera
import com.google.ar.core.Config
import com.google.ar.core.DepthPoint
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.examples.java.common.helpers.DisplayRotationHelper
import com.google.ar.core.examples.java.common.helpers.TapHelper
import com.google.ar.core.examples.java.common.helpers.TrackingStateHelper
import com.google.ar.core.examples.java.common.samplerender.Mesh
import com.google.ar.core.examples.java.common.samplerender.SampleRender
import com.google.ar.core.examples.java.common.samplerender.Shader
import com.google.ar.core.examples.java.common.samplerender.VertexBuffer
import com.google.ar.core.examples.java.common.samplerender.arcore.BackgroundRenderer
import com.google.ar.core.examples.java.common.samplerender.arcore.PlaneRenderer
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.NotYetAvailableException
import dk.sdu.eit.furnituremeasure.measure.BoxFit
import dk.sdu.eit.furnituremeasure.ui.ScanPhase
import dk.sdu.eit.furnituremeasure.ui.ScanViewModel
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Per-frame ARCore work on the GL thread: camera background (optionally the depth colour view), floor
 * planes, tap hit-test, raw-depth sampling while collecting, and drawing the accumulated points, the tap
 * marker and the fitted box. Rendering helpers are Google's sample classes (Apache 2.0).
 */
class ArRenderer(
    private val activity: Activity,
    private val sessionHelper: ArSessionHelper,
    private val vm: ScanViewModel,
    private val tapHelper: TapHelper,
) : SampleRender.Renderer, DefaultLifecycleObserver {

    private val displayRotationHelper = DisplayRotationHelper(activity)
    private val trackingStateHelper = TrackingStateHelper(activity)
    private val sampler = DepthFrameSampler()

    private lateinit var backgroundRenderer: BackgroundRenderer
    private lateinit var planeRenderer: PlaneRenderer
    private lateinit var unlitShader: Shader
    private lateinit var cloudBuffer: VertexBuffer
    private lateinit var cloudMesh: Mesh
    private lateinit var boxBuffer: VertexBuffer
    private lateinit var boxMesh: Mesh
    private lateinit var markerBuffer: VertexBuffer
    private lateinit var markerMesh: Mesh
    private lateinit var cornerBuffer: VertexBuffer
    private lateinit var cornerMesh: Mesh
    private var lineWidth = 1f

    @Volatile private var hasSetTextureNames = false
    private var frameCounter = 0
    private var cloudPointsInBuffer = 0
    private var lastBox: BoxFit? = null
    private var lastObjectPoints: FloatArray? = null
    private var markerSet = false

    private val viewMatrix = FloatArray(16)
    private val projectionMatrix = FloatArray(16)
    private val viewProjection = FloatArray(16)

    override fun onResume(owner: LifecycleOwner) {
        displayRotationHelper.onResume()
        hasSetTextureNames = false
    }

    override fun onPause(owner: LifecycleOwner) {
        displayRotationHelper.onPause()
    }

    override fun onSurfaceCreated(render: SampleRender) {
        try {
            backgroundRenderer = BackgroundRenderer(render)
            planeRenderer = PlaneRenderer(render)
            unlitShader = Shader.createFromAssets(render, "shaders/point_cloud.vert", "shaders/point_cloud.frag", null)
                .setDepthTest(false)
                .setDepthWrite(false)
            cloudBuffer = VertexBuffer(render, 3, null)
            cloudMesh = Mesh(render, Mesh.PrimitiveMode.POINTS, null, arrayOf(cloudBuffer))
            boxBuffer = VertexBuffer(render, 3, null)
            boxMesh = Mesh(render, Mesh.PrimitiveMode.LINES, null, arrayOf(boxBuffer))
            markerBuffer = VertexBuffer(render, 3, null)
            markerMesh = Mesh(render, Mesh.PrimitiveMode.POINTS, null, arrayOf(markerBuffer))
            cornerBuffer = VertexBuffer(render, 3, null)
            cornerMesh = Mesh(render, Mesh.PrimitiveMode.POINTS, null, arrayOf(cornerBuffer))
            // Many GPUs only support 1 px lines; asking for more would raise a GL error that the sample
            // renderer turns into an exception, so clamp to the supported range and also mark the corners.
            val range = FloatArray(2)
            GLES30.glGetFloatv(GLES30.GL_ALIASED_LINE_WIDTH_RANGE, range, 0)
            lineWidth = LINE_WIDTH.coerceIn(range[0], range[1])
            hasSetTextureNames = false
            cloudPointsInBuffer = 0
            lastBox = null
            lastObjectPoints = null
            markerSet = false
        } catch (e: IOException) {
            Log.e(TAG, "Failed to read a required asset file", e)
            vm.onError("Failed to load renderer assets: $e")
        }
    }

    override fun onSurfaceChanged(render: SampleRender, width: Int, height: Int) {
        displayRotationHelper.onSurfaceChanged(width, height)
    }

    override fun onDrawFrame(render: SampleRender) {
        val session = sessionHelper.session ?: return
        if (!hasSetTextureNames) {
            session.setCameraTextureNames(intArrayOf(backgroundRenderer.cameraColorTexture.textureId))
            hasSetTextureNames = true
        }
        displayRotationHelper.updateSessionIfNeeded(session)

        val frame = try {
            session.update()
        } catch (e: CameraNotAvailableException) {
            vm.onError("Camera not available. Restart the app.")
            return
        }
        val camera = frame.camera
        val tracking = camera.trackingState == TrackingState.TRACKING
        val uiState = vm.state.value

        val depthView = uiState.depthView && sessionHelper.depthMode == Config.DepthMode.AUTOMATIC
        try {
            backgroundRenderer.setUseDepthVisualization(render, depthView)
        } catch (e: IOException) {
            vm.onError("Failed to load depth shader: $e")
            return
        }
        backgroundRenderer.updateDisplayGeometry(frame)
        if (depthView && tracking) {
            try {
                frame.acquireDepthImage16Bits().use { backgroundRenderer.updateCameraDepthTexture(it) }
            } catch (e: NotYetAvailableException) {
                // Normal right after start; the previous texture stays.
            }
        }

        trackingStateHelper.updateKeepScreenOnFlag(camera.trackingState)
        val floorPlanes = if (tracking) floorPlanes(session) else emptyList()
        vm.onTracking(tracking, floorPlanes.isNotEmpty(), if (tracking) null else TrackingStateHelper.getTrackingFailureReasonString(camera))

        if (tracking) handleTap(frame, camera, floorPlanes)

        if (tracking && vm.isCollecting) {
            val region = vm.collectingRegion()
            val added = sampler.sample(frame, region, vm.accumulator, frameCounter)
            if (added >= 0) {
                val t = camera.pose.translation
                vm.onFrameSampled(t[0], t[2], System.nanoTime())
            }
            if (vm.shouldFinishCollecting(System.nanoTime())) {
                val photo = grabPhoto(frame, session)
                vm.finishCollecting(photo)
            }
        }
        frameCounter++

        if (frame.timestamp != 0L) backgroundRenderer.drawBackground(render)
        if (!tracking) return

        camera.getProjectionMatrix(projectionMatrix, 0, Z_NEAR, Z_FAR)
        camera.getViewMatrix(viewMatrix, 0)
        Matrix.multiplyMM(viewProjection, 0, projectionMatrix, 0, viewMatrix, 0)

        val phase = uiState.phase
        if (phase is ScanPhase.Searching || phase is ScanPhase.Ready) {
            planeRenderer.drawPlanes(render, session.getAllTrackables(Plane::class.java), camera.displayOrientedPose, projectionMatrix)
        }
        drawCloud(render, phase)
        drawMarker(render, phase)
        drawBox(render)
    }

    // ---- tap → target ------------------------------------------------------------------------------

    private fun handleTap(frame: Frame, camera: Camera, floorPlanes: List<Plane>) {
        val tap = tapHelper.poll() ?: return
        if (vm.state.value.phase !is ScanPhase.Ready) return
        val hit = frame.hitTest(tap).firstOrNull { h ->
            when (val t = h.trackable) {
                is Plane -> t.isPoseInPolygon(h.hitPose) && PlaneRenderer.calculateDistanceToPlane(h.hitPose, camera.pose) > 0
                is DepthPoint -> true
                is Point -> t.orientationMode == Point.OrientationMode.ESTIMATED_SURFACE_NORMAL
                else -> false
            }
        } ?: return
        val p = hit.hitPose.translation
        // Floor = the lowest tracked floor plane that is not above the tapped point.
        val floorY = floorPlanes.map { it.centerPose.ty() }.filter { it <= p[1] + 0.05f }.minOrNull()
        if (vm.startCollecting(p[0], p[1], p[2], floorY)) {
            markerSet = false
            cloudPointsInBuffer = 0
        }
    }

    private fun floorPlanes(session: Session): List<Plane> =
        session.getAllTrackables(Plane::class.java).filter {
            it.trackingState == TrackingState.TRACKING && it.subsumedBy == null &&
                it.type == Plane.Type.HORIZONTAL_UPWARD_FACING && it.extentX * it.extentZ >= MIN_FLOOR_AREA_M2
        }

    // ---- drawing -----------------------------------------------------------------------------------

    private fun drawCloud(render: SampleRender, phase: ScanPhase) {
        when (phase) {
            is ScanPhase.Collecting, is ScanPhase.Processing -> {
                if (frameCounter % CLOUD_REFRESH_FRAMES == 0 || cloudPointsInBuffer == 0) {
                    val pts = vm.accumulator.snapshot(minFrames = 1, maxPoints = MAX_CLOUD_POINTS)
                    cloudBuffer.set(direct(pts))
                    cloudPointsInBuffer = pts.size / 3
                }
                if (cloudPointsInBuffer > 0) drawPoints(render, cloudMesh, COLOR_COLLECTING, 6f)
            }
            is ScanPhase.Result, is ScanPhase.Saved -> {
                val obj = vm.renderObjectPoints
                if (obj != null && obj !== lastObjectPoints) {
                    cloudBuffer.set(direct(obj))
                    cloudPointsInBuffer = obj.size / 3
                    lastObjectPoints = obj
                }
                if (cloudPointsInBuffer > 0) drawPoints(render, cloudMesh, COLOR_OBJECT, 5f)
            }
            else -> {}
        }
    }

    private fun drawMarker(render: SampleRender, phase: ScanPhase) {
        val t = vm.target ?: return
        if (phase !is ScanPhase.Collecting && phase !is ScanPhase.Processing) return
        if (!markerSet) {
            markerBuffer.set(direct(floatArrayOf(t.x, t.y, t.z)))
            markerSet = true
        }
        drawPoints(render, markerMesh, COLOR_MARKER, 28f)
    }

    private fun drawBox(render: SampleRender) {
        val box = vm.renderBox ?: return
        if (box !== lastBox) {
            val corners = box.corners()
            boxBuffer.set(direct(boxEdges(corners)))
            cornerBuffer.set(direct(corners))
            lastBox = box
        }
        unlitShader.setMat4("u_ModelViewProjection", viewProjection).setVec4("u_Color", COLOR_BOX).setFloat("u_PointSize", 1f)
        GLES30.glLineWidth(lineWidth)
        render.draw(boxMesh, unlitShader)
        GLES30.glLineWidth(1f)
        drawPoints(render, cornerMesh, COLOR_BOX, 14f)
    }

    private fun drawPoints(render: SampleRender, mesh: Mesh, color: FloatArray, size: Float) {
        unlitShader.setMat4("u_ModelViewProjection", viewProjection).setVec4("u_Color", color).setFloat("u_PointSize", size)
        render.draw(mesh, unlitShader)
    }

    /** 12 edges of the box as 24 line endpoints from the 8 corners (bottom ring 0..3, top ring 4..7). */
    private fun boxEdges(c: FloatArray): FloatArray {
        val edges = intArrayOf(0, 1, 1, 2, 2, 3, 3, 0, 4, 5, 5, 6, 6, 7, 7, 4, 0, 4, 1, 5, 2, 6, 3, 7)
        val out = FloatArray(edges.size * 3)
        for ((i, v) in edges.withIndex()) {
            out[i * 3] = c[v * 3]; out[i * 3 + 1] = c[v * 3 + 1]; out[i * 3 + 2] = c[v * 3 + 2]
        }
        return out
    }

    private fun direct(values: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(values).also { it.rewind() }

    // ---- photo -------------------------------------------------------------------------------------

    /** JPEG of the current camera image, rotated to the display orientation and downscaled for storage. */
    private fun grabPhoto(frame: Frame, session: Session): ByteArray? = try {
        frame.acquireCameraImage().use { image ->
            val rotation = try {
                displayRotationHelper.getCameraSensorToDisplayRotation(session.cameraConfig.cameraId)
            } catch (e: Exception) { 90 }
            yuvToJpeg(image, rotation)
        }
    } catch (e: Exception) {
        Log.w(TAG, "photo capture failed", e)
        null
    }

    private fun yuvToJpeg(image: Image, rotationDegrees: Int): ByteArray {
        val nv21 = toNv21(image)
        val raw = ByteArrayOutputStream()
        YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
            .compressToJpeg(Rect(0, 0, image.width, image.height), 90, raw)
        val bytes = raw.toByteArray()
        val opts = BitmapFactory.Options().apply { inSampleSize = if (image.width > 1600) 2 else 1 }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val rotated = if (rotationDegrees != 0) {
            val m = GraphicsMatrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        } else bitmap
        val out = ByteArrayOutputStream()
        rotated.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return out.toByteArray()
    }

    private fun toNv21(image: Image): ByteArray {
        val w = image.width
        val h = image.height
        val out = ByteArray(w * h * 3 / 2)
        val y = image.planes[0]
        val u = image.planes[1]
        val v = image.planes[2]
        var pos = 0
        val yBuf = y.buffer
        for (row in 0 until h) {
            val base = row * y.rowStride
            if (y.pixelStride == 1) {
                yBuf.position(base); yBuf.get(out, pos, w); pos += w
            } else {
                for (col in 0 until w) out[pos++] = yBuf.get(base + col * y.pixelStride)
            }
        }
        val uBuf = u.buffer
        val vBuf = v.buffer
        for (row in 0 until h / 2) {
            for (col in 0 until w / 2) {
                val idx = row * u.rowStride + col * u.pixelStride
                out[pos++] = vBuf.get(idx)
                out[pos++] = uBuf.get(idx)
            }
        }
        return out
    }

    companion object {
        private const val TAG = ScanViewModel.TAG
        private const val Z_NEAR = 0.1f
        private const val Z_FAR = 100f
        private const val MIN_FLOOR_AREA_M2 = 0.15f
        private const val CLOUD_REFRESH_FRAMES = 4
        private const val MAX_CLOUD_POINTS = 60_000
        private const val LINE_WIDTH = 6f
        private val COLOR_COLLECTING = floatArrayOf(0.12f, 0.74f, 0.82f, 0.9f)
        private val COLOR_OBJECT = floatArrayOf(0.30f, 0.85f, 0.35f, 0.9f)
        private val COLOR_MARKER = floatArrayOf(1.0f, 0.60f, 0.10f, 1.0f)
        private val COLOR_BOX = floatArrayOf(1.0f, 0.80f, 0.20f, 1.0f)
    }
}
