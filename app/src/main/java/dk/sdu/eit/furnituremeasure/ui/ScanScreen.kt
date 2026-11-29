package dk.sdu.eit.furnituremeasure.ui

import android.opengl.GLSurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.ar.core.Config
import dk.sdu.eit.furnituremeasure.measure.Confidence
import dk.sdu.eit.furnituremeasure.measure.Measurement

@Composable
fun FurniScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(primary = Color(0xFFF5A623), secondary = Color(0xFF1FBCD2), surface = Color(0xFF14171C)),
        content = content,
    )
}

@Composable
fun ScanScreen(
    state: ScanUiState,
    glView: GLSurfaceView,
    onFinish: () -> Unit,
    onRescan: () -> Unit,
    onSave: (String) -> Unit,
    onToggleDepth: () -> Unit,
    onOpenList: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { glView }, modifier = Modifier.fillMaxSize())

        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { state.hint?.let { Chip(it) } }
                if (state.depthMode == Config.DepthMode.AUTOMATIC) {
                    FilledTonalButton(onClick = onToggleDepth) { Text(if (state.depthView) "Camera" else "Depth") }
                }
                FilledTonalButton(onClick = onOpenList) { Text("Scans") }
            }
            Spacer(Modifier.weight(1f))
            state.message?.let { Chip(it, Color(0xCC8A2B2B)); Spacer(Modifier.height(8.dp)) }
            when (val phase = state.phase) {
                is ScanPhase.Unsupported -> Panel { Text(phase.message, color = MaterialTheme.colorScheme.error) }
                is ScanPhase.Initializing, is ScanPhase.Searching -> {}
                is ScanPhase.Ready -> Panel { Text("Stand 1–3 m away, keep the floor in view, then tap the furniture.") }
                is ScanPhase.Collecting -> CollectingPanel(phase, onFinish)
                is ScanPhase.Processing -> Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.width(24.dp).height(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Fitting the box…")
                    }
                }
                is ScanPhase.Result -> ResultPanel(phase.measurement, saved = false, onRescan = onRescan, onSave = onSave)
                is ScanPhase.Saved -> ResultPanel(phase.measurement, saved = true, onRescan = onRescan, onSave = onSave)
            }
        }
    }
}

@Composable
private fun Chip(text: String, color: Color = Color(0xB3000000)) {
    Box(Modifier.background(color, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, color = Color.White, fontSize = 14.sp)
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xE614171C)),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun CollectingPanel(phase: ScanPhase.Collecting, onFinish: () -> Unit) {
    Panel {
        Text("Scanning… ${phase.points} points", fontWeight = FontWeight.SemiBold)
        LinearProgressIndicator(progress = { phase.progress }, modifier = Modifier.fillMaxWidth())
        Text("Walk a half circle around the furniture, keeping all of it in view.", fontSize = 13.sp)
        OutlinedButton(onClick = onFinish, enabled = phase.canFinish) { Text("Finish now") }
    }
}

@Composable
private fun ResultPanel(m: Measurement, saved: Boolean, onRescan: () -> Unit, onSave: (String) -> Unit) {
    var label by rememberSaveable { mutableStateOf("") }
    Panel {
        Text("${m.widthCm} × ${m.depthCm} × ${m.heightCm} cm", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("width × depth × height", fontSize = 12.sp, color = Color(0xFFB0B6C0))
        val confColor = when (m.confidence) {
            Confidence.GOOD -> Color(0xFF4CD964); Confidence.OK -> Color(0xFFF5A623); Confidence.LOW -> Color(0xFFFF5B5B)
        }
        Text(
            "Confidence ${m.confidence.name.lowercase()} · ${m.pointCount} points · ${m.coverageDeg}° coverage",
            fontSize = 13.sp, color = confColor,
        )
        if (!saved) {
            OutlinedTextField(
                value = label, onValueChange = { label = it }, singleLine = true,
                label = { Text("Label (e.g. armchair)") }, modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRescan, modifier = Modifier.weight(1f)) { Text(if (saved) "New scan" else "Rescan") }
            Button(onClick = { onSave(label) }, modifier = Modifier.weight(1f), enabled = !saved) { Text(if (saved) "Saved ✓" else "Save") }
        }
    }
}
