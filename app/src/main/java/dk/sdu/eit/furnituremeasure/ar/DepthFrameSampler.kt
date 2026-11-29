package dk.sdu.eit.furnituremeasure.ar

import android.media.Image
import com.google.ar.core.Frame
import com.google.ar.core.exceptions.NotYetAvailableException
import dk.sdu.eit.furnituremeasure.measure.VoxelAccumulator
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Turns one ARCore raw-depth frame into world-space points and feeds them to the accumulator.
 *
 * Geometry (docs/architecture.md §4.1): the raw depth image D (uint16 millimetres) and its confidence image
 * share the orientation of the camera *texture*, so the texture intrinsics scaled to the depth resolution
 * give, for pixel (u, v):
 *     z = D/1000;  p_cam = ( z·(u−cx)/fx,  z·(cy−v)/fy,  −z )      (camera frame, OpenGL: X right, Y up, Z back)
 *     p_world = T_camera · p_cam                                    (T_camera = frame.camera.pose)
 * Points with no estimate (D = 0), low confidence, outside 0.3–4 m or outside the region around the tap are
 * skipped. Pixels are sub-sampled so a frame costs at most ~maxSamplesPerFrame unprojections.
 */
class DepthFrameSampler(
    private val minConfidence: Float = 0.3f,
    private val minDepthM: Float = 0.3f,
    private val maxDepthM: Float = 4.0f,
    private val maxSamplesPerFrame: Int = 20_000,
) {
    /** Cylinder around the tapped point: horizontal radius plus a height band (metres, world frame). */
    class Region(val centerX: Float, val centerZ: Float, val radius: Float, val minY: Float, val maxY: Float)

    private val pose = FloatArray(16)
    private var lastDepthTimestamp = Long.MIN_VALUE

    /** @return points added (0 when the depth image is not new), or -1 when no depth image was available for this frame. */
    fun sample(frame: Frame, region: Region, into: VoxelAccumulator, frameId: Int): Int {
        val depth: Image = try { frame.acquireRawDepthImage16Bits() } catch (e: NotYetAvailableException) { return -1 }
        val confidence: Image = try { frame.acquireRawDepthConfidenceImage() } catch (e: NotYetAvailableException) { depth.close(); return -1 }
        try {
            // Not every ARCore frame carries new raw depth; a repeated timestamp is a reprojection of old data
            // and would count the same observation twice in the per-voxel frame counter.
            if (depth.timestamp == lastDepthTimestamp) return 0
            lastDepthTimestamp = depth.timestamp
            val intrinsics = frame.camera.textureIntrinsics
            val dims = intrinsics.imageDimensions
            val w = depth.width
            val h = depth.height
            val fx = intrinsics.focalLength[0] * w / dims[0]
            val fy = intrinsics.focalLength[1] * h / dims[1]
            val cx = intrinsics.principalPoint[0] * w / dims[0]
            val cy = intrinsics.principalPoint[1] * h / dims[1]
            frame.camera.pose.toMatrix(pose, 0)

            val depthPlane = depth.planes[0]
            val depthBuf = depthPlane.buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
            val depthRowStride = depthPlane.rowStride / 2
            val confPlane = confidence.planes[0]
            val confBuf = confPlane.buffer
            val step = ceil(sqrt(w.toFloat() * h / maxSamplesPerFrame)).toInt().coerceAtLeast(1)
            val r2 = region.radius * region.radius

            var added = 0
            var v = 0
            while (v < h) {
                var u = 0
                while (u < w) {
                    val mm = depthBuf.get(v * depthRowStride + u).toInt() and 0xffff
                    if (mm != 0) {
                        val z = mm / 1000f
                        if (z in minDepthM..maxDepthM) {
                            val c = (confBuf.get(v * confPlane.rowStride + u * confPlane.pixelStride).toInt() and 0xff) / 255f
                            if (c >= minConfidence) {
                                val xc = z * (u - cx) / fx
                                val yc = z * (cy - v) / fy
                                val zc = -z
                                val wx = pose[0] * xc + pose[4] * yc + pose[8] * zc + pose[12]
                                val wy = pose[1] * xc + pose[5] * yc + pose[9] * zc + pose[13]
                                val wz = pose[2] * xc + pose[6] * yc + pose[10] * zc + pose[14]
                                if (wy in region.minY..region.maxY) {
                                    val dx = wx - region.centerX
                                    val dz = wz - region.centerZ
                                    if (dx * dx + dz * dz <= r2) {
                                        into.add(wx, wy, wz, frameId)
                                        added++
                                    }
                                }
                            }
                        }
                    }
                    u += step
                }
                v += step
            }
            return added
        } finally {
            depth.close()
            confidence.close()
        }
    }
}
