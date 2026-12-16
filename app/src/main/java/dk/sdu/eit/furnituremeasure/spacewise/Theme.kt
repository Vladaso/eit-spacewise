package dk.sdu.eit.furnituremeasure.spacewise

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dk.sdu.eit.furnituremeasure.R

/** iOS system colours, the same values as the CSS variables in scan/web/index.html. */
data class IosColors(
    val bg: Color, val card: Color, val fg: Color, val muted: Color, val sep: Color, val fill: Color,
    val acc: Color, val tint: Color, val brand: Color, val ok: Color, val warn: Color, val err: Color,
    val viewer: Color, val record: Color, val onRecord: Color, val segOn: Color, val dark: Boolean,
)

val LightIos = IosColors(
    bg = Color(0xFFF2F2F7), card = Color.White, fg = Color(0xFF000000), muted = Color(0x993C3C43), sep = Color(0x4D3C3C43),
    fill = Color(0x1F767680), acc = Color(0xFF007AFF), tint = Color(0x1F007AFF), brand = Color(0xFF038DFE),
    ok = Color(0xFF34C759), warn = Color(0xFFFF9500), err = Color(0xFFFF3B30),
    viewer = Color.White, record = Color.Black, onRecord = Color.White, segOn = Color.White, dark = false,
)
val DarkIos = IosColors(
    bg = Color(0xFF000000), card = Color(0xFF1C1C1E), fg = Color.White, muted = Color(0x99EBEBF5), sep = Color(0x5C545458),
    fill = Color(0x3D767680), acc = Color(0xFF0A84FF), tint = Color(0x330A84FF), brand = Color(0xFF038DFE),
    ok = Color(0xFF30D158), warn = Color(0xFFFF9F0A), err = Color(0xFFFF453A),
    viewer = Color(0xFF1C1C1E), record = Color.White, onRecord = Color.Black, segOn = Color(0xFF636366), dark = true,
)

val LocalIos = staticCompositionLocalOf { LightIos }

@OptIn(ExperimentalTextApi::class)
private fun onest(w: Int) = Font(R.font.onest_variable, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

/** Onest variable font (OFL), the same body font as the web page. */
val Onest = FontFamily(onest(400), onest(500), onest(600), onest(700))

@Composable
fun SpaceWiseTheme(dark: Boolean, content: @Composable () -> Unit) {
    val c = if (dark) DarkIos else LightIos
    val scheme = if (dark) darkColorScheme(primary = c.acc, background = c.bg, surface = c.card, onSurface = c.fg, onBackground = c.fg, surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerLow = c.card)
    else lightColorScheme(primary = c.acc, background = c.bg, surface = c.card, onSurface = c.fg, onBackground = c.fg, surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerLow = c.card)
    val base = TextStyle(fontFamily = Onest, color = c.fg)
    val typo = Typography(
        bodyLarge = base.copy(fontSize = 17.sp), bodyMedium = base.copy(fontSize = 15.sp), bodySmall = base.copy(fontSize = 13.sp),
        titleLarge = base.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold), titleMedium = base.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
        labelLarge = base.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), labelMedium = base.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    )
    CompositionLocalProvider(LocalIos provides c) {
        MaterialTheme(colorScheme = scheme, typography = typo, content = content)
    }
}
