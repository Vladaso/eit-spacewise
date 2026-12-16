package dk.sdu.eit.furnituremeasure.spacewise

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** What the screen asks the activity to do (camera, picker, other activities, links). */
class ScreenActions(
    val record: () -> Unit,
    val pick: () -> Unit,
    val openArMeasure: () -> Unit,
    val openLink: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpaceWiseScreen(s: UiState, vm: SpaceWiseViewModel, act: ScreenActions) {
    val c = LocalIos.current
    var menuOpen by remember { mutableStateOf(false) }
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    var serverDialog by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val progressReq = remember { BringIntoViewRequester() }
    val resultReq = remember { BringIntoViewRequester() }

    LaunchedEffect(s.focusTick) {
        if (s.focusTick == 0) return@LaunchedEffect
        delay(150)   // let the card appear first
        when (s.phase) { is Phase.Done -> resultReq.bringIntoView(); is Phase.Working -> progressReq.bringIntoView(); else -> {} }
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).statusBarsPadding().navigationBarsPadding().imePadding()
                .padding(horizontal = 16.dp).padding(bottom = 24.dp),
        ) {
            // ---------------------------------------------------------------- header
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(height = 34.dp)
                Spacer(Modifier.weight(1f))
                Box {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(c.fill).clickable { menuOpen = true }
                            .semantics { contentDescription = "Settings" },
                        contentAlignment = Alignment.Center,
                    ) { Text("•••", color = c.acc, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    SettingsMenu(menuOpen, { menuOpen = false }, s, vm, onHistory = { menuOpen = false; vm.refreshHistory(); historyOpen = true },
                        onServer = { menuOpen = false; serverDialog = true }, onAr = { menuOpen = false; act.openArMeasure() })
                }
            }
            s.health.banner?.let { b ->
                Text(b, Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(c.card).padding(horizontal = 14.dp, vertical = 10.dp),
                    fontSize = 15.sp, color = c.fg)
            }

            Spacer(Modifier.height(16.dp))
            ScanCard(s, vm, act)

            // ---------------------------------------------------------------- progress
            val ph = s.phase
            if (ph is Phase.Working || ph is Phase.Failed) {
                Spacer(Modifier.height(16.dp))
                Card(Modifier.bringIntoViewRequester(progressReq)) { ProgressBody(ph) }
            }

            // ---------------------------------------------------------------- result
            if (ph is Phase.Done) {
                Spacer(Modifier.height(16.dp))
                Card(Modifier.bringIntoViewRequester(resultReq)) { ResultBody(ph.result, s, vm, act) }
            }

            // ---------------------------------------------------------------- examples
            Spacer(Modifier.height(16.dp))
            ExamplesCard(s, vm)
        }
    }

    if (historyOpen) {
        ModalBottomSheet(
            onDismissRequest = { historyOpen = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
            containerColor = c.card,
        ) { HistorySheet(s, onOpen = { historyOpen = false; vm.openJob(it) }, onDone = { historyOpen = false }) }
    }
    if (serverDialog) ServerDialog(s.serverUrl, onDismiss = { serverDialog = false }, onSave = { serverDialog = false; vm.setServerUrl(it) })
}

// -------------------------------------------------------------------- ••• menu
@Composable
private fun SettingsMenu(open: Boolean, onClose: () -> Unit, s: UiState, vm: SpaceWiseViewModel, onHistory: () -> Unit, onServer: () -> Unit, onAr: () -> Unit) {
    val c = LocalIos.current
    DropdownMenu(open, onClose, containerColor = c.card, shape = RoundedCornerShape(14.dp), modifier = Modifier.widthIn(min = 260.dp)) {
        DropdownMenuItem(
            text = { Text("Dark mode", fontSize = 17.sp, color = c.fg) },
            onClick = { vm.setDark(!s.dark) },
            trailingIcon = {
                Switch(s.dark, { vm.setDark(it) }, colors = SwitchDefaults.colors(checkedTrackColor = c.ok, checkedThumbColor = Color.White,
                    uncheckedTrackColor = c.fill, uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent))
            },
        )
        HorizontalDivider(color = c.sep, thickness = 0.5.dp)
        DropdownMenuItem(
            text = { Text("Developer mode", fontSize = 17.sp, color = c.fg) },
            onClick = { vm.setDevMode(!s.devMode) },
            trailingIcon = {
                Switch(s.devMode, { vm.setDevMode(it) }, colors = SwitchDefaults.colors(checkedTrackColor = c.ok, checkedThumbColor = Color.White,
                    uncheckedTrackColor = c.fill, uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent))
            },
        )
        HorizontalDivider(color = c.sep, thickness = 0.5.dp)
        MenuRow("History", "›", onHistory)
        HorizontalDivider(color = c.sep, thickness = 0.5.dp)
        MenuRow("Server address", "›", onServer)
        HorizontalDivider(color = c.sep, thickness = 0.5.dp)
        MenuRow("AR measure (beta)", "›", onAr)
        Spacer(Modifier.height(8.dp).fillMaxWidth().background(c.bg))
        DropdownMenuItem(
            text = { Text("Scanner", fontSize = 17.sp, color = c.fg) }, onClick = {},
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dot = when (s.health.state) { ScannerState.Ready -> c.ok; ScannerState.Starting -> c.warn; else -> c.err }
                    Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                    Spacer(Modifier.width(6.dp))
                    Text(s.health.label, color = c.muted, fontSize = 15.sp)
                }
            },
        )
        if (s.health.detail.isNotBlank()) Text(s.health.detail, Modifier.padding(horizontal = 16.dp), fontSize = 12.sp, color = c.muted)
        Text("Your videos are processed on your own computer, not in the cloud.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 260.dp),
            fontSize = 12.sp, color = c.muted)
    }
}

@Composable
private fun MenuRow(text: String, rhs: String, onClick: () -> Unit) {
    val c = LocalIos.current
    DropdownMenuItem(text = { Text(text, fontSize = 17.sp, color = c.fg) }, onClick = onClick,
        trailingIcon = { Text(rhs, color = c.muted, fontSize = 20.sp) })
}

// -------------------------------------------------------------------- New scan
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScanCard(s: UiState, vm: SpaceWiseViewModel, act: ScreenActions) {
    val c = LocalIos.current
    var panel by rememberSaveable { mutableStateOf("") }   // "", "options", "tips"
    val busy = s.phase is Phase.Working
    Card {
        SectionTitle("New scan")
        Box(Modifier.fillMaxWidth().padding(top = 22.dp), contentAlignment = Alignment.Center) {
            // ring: 5 dp card-coloured gap, then a 3 dp outline, like the web box-shadow
            Box(
                Modifier.size(148.dp).shadow(14.dp, CircleShape, clip = false).clip(CircleShape).background(c.card)
                    .border(3.dp, c.record, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(132.dp).clip(CircleShape).background(c.record).clickable(enabled = !busy, onClick = act.record)
                        .semantics { contentDescription = "Record video" },
                    contentAlignment = Alignment.Center,
                ) { VideoIcon(c.onRecord, Modifier.size(46.dp)) }
            }
        }
        Text("Record video", Modifier.fillMaxWidth().padding(top = 12.dp), textAlign = TextAlign.Center, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.fg)
        if (s.pickedText.isNotEmpty()) Text(s.pickedText, Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = TextAlign.Center, fontSize = 15.sp, color = c.muted)
        if (s.picked.isNotEmpty() && !(s.picked.size == 1 && s.picked[0].isVideo)) {
            Spacer(Modifier.height(10.dp))
            FilledButton("Measure", enabled = !busy) { vm.upload() }
        }
        FlowRow(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            Chip("Upload file", onClick = act.pick)
            Chip("Options", active = panel == "options") { panel = if (panel == "options") "" else "options" }
            Chip("Tips", active = panel == "tips") { panel = if (panel == "tips") "" else "tips" }
        }
        AnimatedVisibility(panel == "options") { OptionsPanel(s, vm) }
        AnimatedVisibility(panel == "tips") {
            Column(Modifier.padding(top = 14.dp).clip(RoundedCornerShape(12.dp)).background(c.bg).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "Film for 5–12 seconds while walking slowly around the furniture.",
                    "Stay about 1 m away and keep all of it, and some floor, in view.",
                    "Leave some space between the furniture and walls.",
                    "Avoid mirrors, glass and very dark rooms.",
                ).forEach { Text("•  $it", fontSize = 15.sp, color = c.fg) }
            }
        }
    }
}

@Composable
private fun OptionsPanel(s: UiState, vm: SpaceWiseViewModel) {
    val c = LocalIos.current
    Column(Modifier.padding(top = 14.dp)) {
        Column(Modifier.clip(RoundedCornerShape(12.dp)).background(c.bg)) {
            OptionRow("Known height", s.knownHeight, "Optional", vm::setKnownHeight, KeyboardType.Decimal, unit = "cm")
            HorizontalDivider(Modifier.padding(start = 14.dp), color = c.sep, thickness = 0.5.dp)
            OptionRow("Name", s.label, "e.g. Office chair", vm::setLabel, KeyboardType.Text)
        }
        Text("Know the real height? Enter it for an exact scale.", Modifier.padding(start = 14.dp, top = 6.dp), fontSize = 13.sp, color = c.muted)
    }
}

@Composable
private fun OptionRow(title: String, value: String, placeholder: String, onChange: (String) -> Unit, kb: KeyboardType, unit: String? = null) {
    val c = LocalIos.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 17.sp, color = c.fg)
        Spacer(Modifier.width(12.dp))
        androidx.compose.foundation.text.BasicTextField(
            value, onChange, Modifier.weight(1f), singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = Onest, fontSize = 17.sp, color = c.fg, textAlign = TextAlign.End),
            keyboardOptions = KeyboardOptions(keyboardType = kb),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(c.acc),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) Text(placeholder, fontSize = 17.sp, color = c.muted.copy(alpha = 0.5f))
                    inner()
                }
            },
        )
        unit?.let { Text(" $it", fontSize = 17.sp, color = c.muted) }
    }
}

// -------------------------------------------------------------------- Measuring
@Composable
private fun ProgressBody(ph: Phase) {
    val c = LocalIos.current
    SectionTitle("Measuring")
    val frac = when (ph) { is Phase.Working -> ph.frac; else -> 1.0 }
    val anim by animateFloatAsState(frac.coerceIn(0.0, 1.0).toFloat(), label = "bar")
    Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.fill)) {
        Box(Modifier.fillMaxWidth(anim).height(6.dp).clip(RoundedCornerShape(3.dp)).background(if (ph is Phase.Failed) c.err else c.acc))
    }
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (ph is Phase.Working) {
            CircularProgressIndicator(Modifier.size(18.dp), color = c.muted, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(ph.text, fontSize = 15.sp, color = c.muted)
        } else if (ph is Phase.Failed) Text(ph.message, fontSize = 15.sp, color = c.err)
    }
}

// -------------------------------------------------------------------- Result
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultBody(r: ScanResult, s: UiState, vm: SpaceWiseViewModel, act: ScreenActions) {
    val c = LocalIos.current
    var objOnly by remember(r.jobId) { mutableStateOf(false) }
    var fitTick by remember(r.jobId) { mutableIntStateOf(0) }
    var more by remember(r.jobId) { mutableStateOf(false) }

    Text(r.title, fontSize = 15.sp, color = c.muted, fontWeight = FontWeight.Medium)
    Text(
        buildAnnotatedString {
            append("${r.dims.w.cm()} × ${r.dims.d.cm()} × ${r.dims.h.cm()} ")
            withStyle(SpanStyle(fontSize = 20.sp, color = c.muted, fontWeight = FontWeight.Medium)) { append("cm") }
        },
        fontSize = 40.sp, fontWeight = FontWeight.Bold, color = c.fg, letterSpacing = (-1).sp, lineHeight = 46.sp,
    )
    Row(Modifier.padding(top = 14.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf('w' to "Width", 'd' to "Depth", 'h' to "Height").forEach { (k, name) ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(c.bg).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(name, fontSize = 13.sp, color = c.muted)
                Text(buildAnnotatedString {
                    append("${r.dims[k].cm()} ")
                    withStyle(SpanStyle(fontSize = 14.sp, color = c.muted, fontWeight = FontWeight.Normal)) { append("cm") }
                }, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = c.fg)
                r.gt?.takeIf { s.devMode }?.let { gt ->
                    val e = errorPercent(r.dims[k], gt[k])
                    Text(errorText(r.dims[k], gt[k]), fontSize = 12.sp, lineHeight = 15.sp,
                        color = when (errorClass(e)) { 0 -> c.ok; 1 -> c.warn; else -> c.err })
                }
            }
        }
    }
    // "may be less accurate" only in developer mode; "couldn't work out the real size" always
    r.notice?.takeIf { r.unscaled || s.devMode }?.let {
        Text(it, Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x24FF9500)).padding(horizontal = 12.dp, vertical = 10.dp),
            fontSize = 15.sp, color = c.fg)
    }
    Spacer(Modifier.height(14.dp))
    key(r.jobId) {
        Viewer3D(vm.client.viewerUrl(r.jobId, s.dark), s.dark, objOnly, fitTick, Modifier.fillMaxWidth().heightIn(min = 320.dp).height(420.dp)) {
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.clip(RoundedCornerShape(9.dp)).background(c.fill).padding(2.dp)) {
                    SegButton("Scene", !objOnly) { objOnly = false }
                    SegButton("Object", objOnly) { objOnly = true }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(36.dp).shadow(2.dp, CircleShape).clip(CircleShape).background(c.card).clickable { fitTick++ }
                        .semantics { contentDescription = "Re-centre" },
                    contentAlignment = Alignment.Center,
                ) { Text("⟲", fontSize = 18.sp, color = c.fg) }
            }
        }
    }
    Text("Drag to rotate · Pinch to zoom", Modifier.fillMaxWidth().padding(top = 8.dp), textAlign = TextAlign.Center, fontSize = 13.sp, color = c.muted)

    // View more details
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).clickable { more = !more }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("View more details", fontSize = 17.sp, color = c.acc)
        Spacer(Modifier.width(6.dp))
        Text("›", Modifier.rotate(if (more) 90f else 0f), fontSize = 20.sp, color = c.acc)
    }
    AnimatedVisibility(more) {
        Column(Modifier.padding(top = 6.dp)) {
            Text(r.metaLine, fontSize = 14.sp, color = c.muted)
            Text(if (s.devMode) r.gtNote else ScanResult.DIMS_NOTE, Modifier.padding(top = 6.dp), fontSize = 14.sp, color = c.muted)
            if (r.warnings.isNotEmpty()) Text(r.warnings.joinToString("\n") { "⚠ $it" }, Modifier.padding(top = 6.dp), fontSize = 14.sp, color = c.warn)
            DetailHeading("Top and front view")
            RemoteImage(vm.client, vm.client.jobFileUrl(r.jobId, "preview.jpg"), Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), ContentScale.FillWidth)
            DetailHeading("Frames used")
            RemoteImage(vm.client, vm.client.jobFileUrl(r.jobId, "frames.jpg"), Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), ContentScale.FillWidth)
            DetailHeading("Downloads")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                r.downloads.forEach { (f, t) -> TintedButton(t) { act.openLink(vm.client.jobFileUrl(r.jobId, f)) } }
            }
        }
    }
}

@Composable
private fun DetailHeading(t: String) =
    Text(t, Modifier.padding(top = 14.dp, bottom = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = LocalIos.current.muted)

@Composable
private fun SegButton(text: String, on: Boolean, onClick: () -> Unit) {
    val c = LocalIos.current
    val m = if (on) Modifier.shadow(2.dp, RoundedCornerShape(7.dp)).clip(RoundedCornerShape(7.dp)).background(c.segOn) else Modifier.clip(RoundedCornerShape(7.dp))
    Box(m.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(text, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = c.fg)
    }
}

// -------------------------------------------------------------------- Try an example
@Composable
private fun ExamplesCard(s: UiState, vm: SpaceWiseViewModel) {
    val c = LocalIos.current
    var open by rememberSaveable { mutableStateOf(false) }
    val busy = s.phase is Phase.Working
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.card)) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Try an example", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.fg)
            Text("›", Modifier.rotate(if (open) 90f else 0f), fontSize = 22.sp, color = c.muted)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                val list = s.samples
                when {
                    list == null && s.samplesError -> Text("Examples unavailable.", color = c.muted, fontSize = 15.sp)
                    list == null -> Text("Loading…", color = c.muted, fontSize = 15.sp)
                    list.isEmpty() -> Text("No examples available.", color = c.muted, fontSize = 15.sp)
                    else -> list.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { smp -> SampleTile(smp, vm, busy, s.devMode, Modifier.weight(1f)) }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SampleTile(smp: Sample, vm: SpaceWiseViewModel, busy: Boolean, devMode: Boolean, modifier: Modifier) {
    val c = LocalIos.current
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(c.bg)) {
        RemoteImage(vm.client, vm.client.url(smp.thumbUrl), Modifier.fillMaxWidth().aspectRatio(4f / 3f))
        Text(smp.title, Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.fg)
        smp.gt?.takeIf { devMode }?.let { Text("Actual ${it.asText()}", Modifier.padding(horizontal = 12.dp, vertical = 2.dp), fontSize = 13.sp, color = c.muted) }
        TintedButton("Measure", Modifier.padding(12.dp), enabled = !busy) { vm.measureSample(smp.id) }
    }
}

// -------------------------------------------------------------------- History sheet
@Composable
private fun HistorySheet(s: UiState, onOpen: (JobSummary) -> Unit, onDone: () -> Unit) {
    val c = LocalIos.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
        Text("History", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.fg)
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).clip(RoundedCornerShape(12.dp)).background(c.bg).verticalScroll(rememberScrollState())) {
            val list = s.history
            when {
                list == null && s.historyError -> Empty("Recent scans unavailable.")
                list == null -> Empty("Loading…")
                list.isEmpty() -> Empty("No scans yet.")
                else -> list.forEachIndexed { i, j ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 14.dp), color = c.sep, thickness = 0.5.dp)
                    val clickable = j.status in setOf("done", "running", "queued")
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = clickable) { onOpen(j) }.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            if (j.status == "done" && j.dims != null) Text(j.dims.asText(), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.fg)
                            else Text(mapOf("error" to "Couldn't measure", "running" to "Measuring…", "queued" to "Waiting…")[j.status] ?: j.status, fontSize = 17.sp, color = c.muted)
                            Text(j.displayName, fontSize = 14.sp, color = c.muted)
                        }
                        Text(j.shortTime, fontSize = 14.sp, color = c.muted)
                        Text("  ›", fontSize = 18.sp, color = c.muted)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        FilledButton("Done", onClick = onDone)
    }
}

@Composable
private fun Empty(t: String) = Text(t, Modifier.fillMaxWidth().padding(20.dp), textAlign = TextAlign.Center, color = LocalIos.current.muted, fontSize = 15.sp)

// -------------------------------------------------------------------- Server address
@Composable
private fun ServerDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val c = LocalIos.current
    var text by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.card,
        title = { Text("Server address", color = c.fg, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text("The PC running the scan server. In the emulator: http://10.0.2.2:8787. On a phone: the Tailscale https address.",
                    fontSize = 14.sp, color = c.muted)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(text, { text = it }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = Onest, fontSize = 15.sp, color = c.fg))
            }
        },
        confirmButton = { TextButton({ onSave(text) }) { Text("Save", color = c.acc, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = c.acc) } },
    )
}
