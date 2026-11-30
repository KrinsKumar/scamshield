package app.scamshield

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.scamshield.core.Label
import app.scamshield.core.Source

/** Brand colours come from the app icon: forest green on cream. */
@Immutable
data class Palette(
    val bg: Color, val card: Color, val sunk: Color, val line: Color,
    val ink: Color, val muted: Color,
    val brand: Color, val onBrand: Color, val brandSoft: Color,
    val safe: Color, val safeBg: Color,
    val careful: Color, val carefulBg: Color,
    val scam: Color, val scamBg: Color,
    val cloud: Color, val cloudBg: Color,
)

val LightPalette = Palette(
    bg = Color(0xFFF3EEE4), card = Color(0xFFFFFDF9), sunk = Color(0xFFEDE7DA), line = Color(0xFFE0D8C8),
    ink = Color(0xFF1C211E), muted = Color(0xFF5B625D),
    brand = Color(0xFF1E4D3A), onBrand = Color(0xFFF3EEE4), brandSoft = Color(0xFFDCE9E1),
    safe = Color(0xFF1E6B45), safeBg = Color(0xFFDFF0E5),
    careful = Color(0xFF8A5300), carefulBg = Color(0xFFFBEBCB),
    scam = Color(0xFFB3261E), scamBg = Color(0xFFFBE1DD),
    cloud = Color(0xFF3150B8), cloudBg = Color(0xFFE3E9FA),
)

val DarkPalette = Palette(
    bg = Color(0xFF121614), card = Color(0xFF1B201D), sunk = Color(0xFF232925), line = Color(0xFF2E3530),
    ink = Color(0xFFEEE9DF), muted = Color(0xFFA5ADA7),
    brand = Color(0xFF8FD1AE), onBrand = Color(0xFF0E2A1E), brandSoft = Color(0xFF1D3328),
    safe = Color(0xFF7FD3A2), safeBg = Color(0xFF173023),
    careful = Color(0xFFF2BE63), carefulBg = Color(0xFF362811),
    scam = Color(0xFFFF8E82), scamBg = Color(0xFF3D1915),
    cloud = Color(0xFF9DB2FF), cloudBg = Color(0xFF1D2648),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }
val P: Palette @Composable get() = LocalPalette.current

@Composable
fun ScamShieldTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val p = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) darkColorScheme(
        primary = p.brand, onPrimary = p.onBrand, background = p.bg, surface = p.card, onSurface = p.ink, onBackground = p.ink,
        surfaceVariant = p.sunk, outline = p.line, secondaryContainer = p.brandSoft, onSecondaryContainer = p.ink,
    ) else lightColorScheme(
        primary = p.brand, onPrimary = p.onBrand, background = p.bg, surface = p.card, onSurface = p.ink, onBackground = p.ink,
        surfaceVariant = p.sunk, outline = p.line, secondaryContainer = p.brandSoft, onSecondaryContainer = p.ink,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp)),
            content = content,
        )
    }
}

/** Plain-language verdict, its colours and a glyph that reads without colour too. */
data class VerdictStyle(val title: String, val glyph: String, val fg: Color, val bg: Color)

@Composable
fun verdictStyle(l: Label?): VerdictStyle = when (l) {
    Label.SAFE -> VerdictStyle("Looks safe", "✓", P.safe, P.safeBg)
    Label.SUSPICIOUS -> VerdictStyle("Be careful", "!", P.careful, P.carefulBg)
    Label.SCAM -> VerdictStyle("Scam", "✕", P.scam, P.scamBg)
    null -> VerdictStyle("Checking…", "…", P.muted, P.sunk)
}

@Composable
fun GlyphCircle(glyph: String, fg: Color, bg: Color, size: Dp = 44.dp, fontSize: Int = 20) {
    Box(Modifier.size(size).background(bg, CircleShape), contentAlignment = Alignment.Center) {
        Text(glyph, color = fg, fontSize = fontSize.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
fun Chip(text: String, fg: Color, bg: Color, big: Boolean = false) {
    Text(
        text, color = fg, fontWeight = FontWeight.Bold, fontSize = if (big) 16.sp else 13.sp,
        modifier = Modifier.background(bg, RoundedCornerShape(99.dp))
            .padding(horizontal = if (big) 12.dp else 10.dp, vertical = if (big) 5.dp else 3.dp),
    )
}

@Composable
fun SourceChip(s: Source) {
    when (s) {
        Source.ON_DEVICE -> Chip("● On this phone", P.safe, P.safeBg)
        Source.RULES -> Chip("● Built-in rules", P.muted, P.sunk)
        Source.CLOUD -> Chip("↗ Cloud", P.cloud, P.cloudBg)
    }
}
