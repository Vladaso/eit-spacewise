package dk.sdu.eit.furnituremeasure.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dk.sdu.eit.furnituremeasure.data.ScanRecord
import dk.sdu.eit.furnituremeasure.data.ScanRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SavedScansActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = ScanRepository(filesDir)
        setContent {
            FurniScanTheme {
                var records by remember { mutableStateOf<List<ScanRecord>?>(null) }
                val scope = rememberCoroutineScope()
                LaunchedEffect(Unit) { records = withContext(Dispatchers.IO) { repo.loadAll() } }
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Saved scans", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { finish() }) { Text("Back") }
                    }
                    if (records?.isEmpty() == true) {
                        Spacer(Modifier.padding(24.dp))
                        Text("No scans yet. Measure a piece of furniture and tap Save.", color = Color(0xFFB0B6C0))
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(records.orEmpty(), key = { it.id }) { r ->
                            ScanRow(r) { scope.launch { records = withContext(Dispatchers.IO) { repo.delete(r.id); repo.loadAll() } } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanRow(r: ScanRecord, onDelete: () -> Unit) {
    var thumb by remember(r.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(r.id) {
        thumb = withContext(Dispatchers.IO) {
            r.photoFile?.takeIf { it.exists() }?.let {
                BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = 4 })
            }
        }
    }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF2A2F38))) {
                thumb?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Column(Modifier.weight(1f)) {
                Text(r.label.ifBlank { "Furniture" }, fontWeight = FontWeight.SemiBold)
                Text("${r.widthCm} × ${r.depthCm} × ${r.heightCm} cm", fontSize = 18.sp)
                Text("${r.createdAt.take(16).replace('T', ' ')} · ${r.points} pts · ${r.confidence}", fontSize = 12.sp, color = Color(0xFFB0B6C0))
            }
            TextButton(onClick = onDelete) { Text("Delete") }
        }
    }
}
