package dk.sdu.eit.furnituremeasure.ui

import android.content.Intent
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.ar.core.examples.java.common.helpers.CameraPermissionHelper
import com.google.ar.core.examples.java.common.helpers.TapHelper
import com.google.ar.core.examples.java.common.samplerender.SampleRender
import dk.sdu.eit.furnituremeasure.ar.ArRenderer
import dk.sdu.eit.furnituremeasure.ar.ArSessionHelper

class ArMeasureActivity : ComponentActivity() {
    private val vm: ScanViewModel by viewModels()
    private lateinit var sessionHelper: ArSessionHelper
    private lateinit var glView: GLSurfaceView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        sessionHelper = ArSessionHelper(this).apply {
            onError = { vm.onError(it) }
            onSessionResumed = { vm.onSessionResumed(depthMode) }
        }
        lifecycle.addObserver(sessionHelper)

        glView = GLSurfaceView(this)
        val tapHelper = TapHelper(this)
        glView.setOnTouchListener(tapHelper)
        val renderer = ArRenderer(this, sessionHelper, vm, tapHelper)
        lifecycle.addObserver(renderer)
        SampleRender(glView, renderer, assets)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) = glView.onResume()
            override fun onPause(owner: LifecycleOwner) = glView.onPause()
        })

        setContent {
            FurniScanTheme {
                val state by vm.state.collectAsStateWithLifecycle()
                ScanScreen(
                    state = state,
                    glView = glView,
                    onFinish = vm::requestFinish,
                    onRescan = vm::rescan,
                    onSave = vm::save,
                    onToggleDepth = vm::toggleDepthView,
                    onOpenList = { startActivity(Intent(this, SavedScansActivity::class.java)) },
                )
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (!CameraPermissionHelper.hasCameraPermission(this)) {
            Toast.makeText(this, "Camera permission is needed to measure furniture", Toast.LENGTH_LONG).show()
            if (!CameraPermissionHelper.shouldShowRequestPermissionRationale(this)) {
                CameraPermissionHelper.launchPermissionSettings(this)
            }
            finish()
        }
    }
}
