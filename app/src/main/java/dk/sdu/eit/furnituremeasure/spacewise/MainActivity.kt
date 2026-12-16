package dk.sdu.eit.furnituremeasure.spacewise

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.sdu.eit.furnituremeasure.ui.ArMeasureActivity
import java.io.File

/**
 * SpaceWise main screen: the native version of the web scan page (scan/web/index.html).
 * Records a video with the camera app (or picks files / an example), sends it to the scan server and shows
 * the measured size, the 3D view and the history. The on-device ARCore flow is under ••• → AR measure (beta).
 */
class MainActivity : ComponentActivity() {
    private val vm: SpaceWiseViewModel by viewModels()
    private var captureUri: Uri? = null

    private val capture = registerForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val uri = captureUri
        if (ok && uri != null) vm.onPicked(listOf(ScanClient.describe(contentResolver, uri, "video.mp4").copy(mime = "video/mp4")))
    }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else toast("SpaceWise needs the camera to record a video.")
    }
    private val picker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isNotEmpty()) vm.onPicked(uris.mapIndexed { i, u -> ScanClient.describe(contentResolver, u, "file$i") })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        captureUri = savedInstanceState?.getString("captureUri")?.let(Uri::parse)
        enableEdgeToEdge()
        val actions = ScreenActions(
            record = ::record,
            pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
            openArMeasure = { startActivity(Intent(this, ArMeasureActivity::class.java)) },
            openLink = { url ->
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: ActivityNotFoundException) { toast("No app can open $url") }
            },
        )
        setContent {
            val s by vm.state.collectAsStateWithLifecycle()
            LaunchedEffect(s.dark) {
                val style = if (s.dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
            }
            SpaceWiseTheme(s.dark) { SpaceWiseScreen(s, vm, actions) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        captureUri?.let { outState.putString("captureUri", it.toString()) }
    }

    /** The manifest declares CAMERA (for AR measure), so the camera app intent also needs it granted. */
    private fun record() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun launchCamera() {
        val dir = File(cacheDir, "captures").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
        val f = File(dir, "scan-${System.currentTimeMillis()}.mp4")
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        captureUri = uri
        try { capture.launch(uri) } catch (_: ActivityNotFoundException) { toast("No camera app found.") }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
}
