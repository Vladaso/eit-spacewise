package dk.sdu.eit.furnituremeasure.spacewise

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.util.LruCache
import android.view.MotionEvent
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dk.sdu.eit.furnituremeasure.R

/** SpaceWise wordmark: two alpha masks from scan/web/brand, "Space" in the text colour and "Wise" in brand blue. */
@Composable
fun Logo(modifier: Modifier = Modifier, height: Dp = 34.dp) {
    val c = LocalIos.current
    Box(modifier.height(height).aspectRatio(906f / 160f).semantics { contentDescription = "SpaceWise" }) {
        Image(painterResource(R.drawable.logo_space), null, Modifier.fillMaxSize(), colorFilter = ColorFilter.tint(c.fg))
        Image(painterResource(R.drawable.logo_wise), null, Modifier.fillMaxSize(), colorFilter = ColorFilter.tint(c.brand))
    }
}

/** White rounded card, like .card on the web page. */
@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalIos.current
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.card).padding(16.dp), content = content)
}

@Composable
fun SectionTitle(text: String) =
    Text(text, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = LocalIos.current.fg, letterSpacing = (-0.3).sp)

/** Grey pill (Upload file / Options / Tips). */
@Composable
fun Chip(text: String, active: Boolean = false, onClick: () -> Unit) {
    val c = LocalIos.current
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(c.fill).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    ) { Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (active) c.fg else c.muted) }
}

/** Blue tinted pill button (.btn.tinted.small). */
@Composable
fun TintedButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val c = LocalIos.current
    Box(
        modifier.clip(RoundedCornerShape(50)).background(c.tint).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
    ) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.acc.copy(alpha = if (enabled) 1f else 0.35f)) }
}

/** Full-width filled button (.btn). */
@Composable
fun FilledButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val c = LocalIos.current
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.acc.copy(alpha = if (enabled) 1f else 0.35f))
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
}

/** The video camera glyph of the record button (same path as the web SVG, 24x24 viewBox). */
@Composable
fun VideoIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val k = size.minDimension / 24f
        val st = Stroke(width = 1.8f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(color, Offset(3 * k, 6 * k), Size(12 * k, 12 * k), CornerRadius(2 * k), style = st)
        val p = Path().apply {
            moveTo(15 * k, 10 * k); lineTo(19.55f * k, 7.72f * k)
            quadraticTo(21 * k, 7.2f * k, 21 * k, 8.62f * k); lineTo(21 * k, 15.38f * k)
            quadraticTo(21 * k, 16.8f * k, 19.55f * k, 16.28f * k); lineTo(15 * k, 14 * k)
        }
        drawPath(p, color, style = st)
    }
}

fun Modifier.noRippleClick(onClick: () -> Unit): Modifier =
    this.clickable(interactionSource = MutableInteractionSource(), indication = null, onClick = onClick)

private object BitmapCache : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/** Image from the scan server, cached in memory. */
@Composable
fun RemoteImage(client: ScanClient, url: String, modifier: Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val c = LocalIos.current
    val bmp by produceState(BitmapCache.get(url), url) {
        if (value == null) value = client.bitmap(url)?.also { BitmapCache.put(url, it) }
    }
    val b = bmp
    if (b != null) Image(b.asImageBitmap(), null, modifier, contentScale = contentScale)
    else Box(modifier.background(c.fill))
}

/**
 * The server's 3D viewer (scan/web/viewer.html) in a WebView, with the Scene/Object switch and re-centre
 * button drawn natively on top. Touches go to the viewer, not to the page scroll.
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun Viewer3D(url: String, dark: Boolean, objOnly: Boolean, fitTick: Int, modifier: Modifier, overlay: @Composable BoxScope.() -> Unit) {
    val c = LocalIos.current
    val holder = remember { arrayOfNulls<WebView>(1) }
    val current by rememberUpdatedState(dark to objOnly)
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(c.viewer)) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    setBackgroundColor(c.viewer.toArgb())
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, u: String?) {
                            // state changed while the page was loading
                            view.evaluateJavascript("window.spacewise&&(spacewise.setDark(${current.first}),spacewise.setObjOnly(${current.second}))", null)
                        }
                    }
                    setOnTouchListener { v, e ->
                        if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                        false
                    }
                    loadUrl(url)
                    holder[0] = this
                }
            },
            // one WebView per scan: callers wrap this in key(jobId); theme changes go through JS, not a reload
            update = {},
            onRelease = { it.destroy() },
            modifier = Modifier.fillMaxSize(),
        )
        overlay()
    }
    LaunchedEffect(dark) { holder[0]?.let { it.setBackgroundColor(c.viewer.toArgb()); it.evaluateJavascript("window.spacewise&&spacewise.setDark($dark)", null) } }
    LaunchedEffect(objOnly) { holder[0]?.evaluateJavascript("window.spacewise&&spacewise.setObjOnly($objOnly)", null) }
    LaunchedEffect(fitTick) { if (fitTick > 0) holder[0]?.evaluateJavascript("window.spacewise&&spacewise.fit()", null) }
}
