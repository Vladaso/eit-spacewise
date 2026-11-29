package dk.sdu.eit.furnituremeasure.ar

import android.app.Activity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.examples.java.common.helpers.CameraPermissionHelper
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException

/**
 * Owns the ARCore [Session] and ties it to the activity lifecycle (adapted from Google's
 * ARCoreSessionLifecycleHelper, Apache 2.0). On resume it asks for the camera permission, requests the
 * "Google Play Services for AR" install if needed, creates and configures the session, and resumes it.
 */
class ArSessionHelper(private val activity: Activity) : DefaultLifecycleObserver {
    @Volatile var session: Session? = null
        private set

    /** Depth mode actually configured; DISABLED means this phone cannot measure. */
    @Volatile var depthMode: Config.DepthMode = Config.DepthMode.DISABLED
        private set

    var onError: ((String) -> Unit)? = null
    var onSessionResumed: ((Session) -> Unit)? = null

    private var installRequested = false

    private fun createSession(): Session? {
        if (activity.isFinishing) return null
        if (!CameraPermissionHelper.hasCameraPermission(activity)) {
            CameraPermissionHelper.requestCameraPermission(activity)
            return null
        }
        return try {
            when (ArCoreApk.getInstance().requestInstall(activity, !installRequested)) {
                ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                    installRequested = true
                    return null
                }
                else -> {}
            }
            Session(activity).also { configure(it) }
        } catch (e: Exception) {
            onError?.invoke(messageFor(e))
            null
        }
    }

    private fun configure(session: Session) {
        depthMode = when {
            session.isDepthModeSupported(Config.DepthMode.AUTOMATIC) -> Config.DepthMode.AUTOMATIC
            session.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY) -> Config.DepthMode.RAW_DEPTH_ONLY
            else -> Config.DepthMode.DISABLED
        }
        session.configure(
            session.config.apply {
                depthMode = this@ArSessionHelper.depthMode
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                focusMode = Config.FocusMode.AUTO
                lightEstimationMode = Config.LightEstimationMode.DISABLED
                instantPlacementMode = Config.InstantPlacementMode.DISABLED
                updateMode = Config.UpdateMode.BLOCKING
            }
        )
    }

    override fun onResume(owner: LifecycleOwner) {
        val s = session ?: createSession() ?: return
        try {
            s.resume()
            session = s
            onSessionResumed?.invoke(s)
        } catch (e: CameraNotAvailableException) {
            if (session == null) s.close()
            onError?.invoke(messageFor(e))
        }
    }

    override fun onPause(owner: LifecycleOwner) {
        session?.pause()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        session?.close()
        session = null
    }

    private fun messageFor(e: Exception): String = when (e) {
        is UnavailableUserDeclinedInstallationException -> "Please install Google Play Services for AR."
        is UnavailableArcoreNotInstalledException -> "Google Play Services for AR is not installed."
        is UnavailableApkTooOldException -> "Please update Google Play Services for AR."
        is UnavailableSdkTooOldException -> "Please update this app."
        is UnavailableDeviceNotCompatibleException -> "This phone does not support ARCore."
        is CameraNotAvailableException -> "Camera not available. Restart the app."
        else -> "Could not start AR: ${e.message}"
    }
}
