package dev.matrixportalx.picast

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Tasarim yonu: "gece salonu" — TV karsisinda, aksam, isiklar kisik.
 *  - Yalnizca koyu tema (bilerek): karanlik odada parlak ekran goz alir.
 *  - Sicak, katmanli koyu yuzeyler; mercan vurgu YALNIZCA "TV'ye gonder / oynat" ve
 *    simdi-oynayan icin. Kehribar canli yayin icin. Geri kalan her sey notr.
 *  - Basliklar Bricolage Grotesque (karakterli, sinema afisi havasi), metin Manrope;
 *    sayilar tabular (sure, sayac kipirdamasin).
 *  - Sekil dili: buyuk yumusak kahraman kartlari, kucuk keskin etiketler.
 */

private val Display = FontFamily(
    Font(R.font.bricolage_semibold, FontWeight.SemiBold),
    Font(R.font.bricolage_bold, FontWeight.Bold),
    Font(R.font.bricolage_extrabold, FontWeight.ExtraBold),
)

private val TextFamily = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
)

private val Colors = darkColorScheme(
    primary = Color(0xFFFF6B5E),            // mercan: oynat / TV
    onPrimary = Color(0xFF2A0703),
    primaryContainer = Color(0xFF4D1D18),
    onPrimaryContainer = Color(0xFFFFDAD4),
    secondary = Color(0xFFC9B79C),          // ikinci, sessiz ses: kum
    onSecondary = Color(0xFF2B2213),
    secondaryContainer = Color(0xFF332B22),
    onSecondaryContainer = Color(0xFFEDE0CB),
    tertiary = Color(0xFFFFB547),           // kehribar: canli
    onTertiary = Color(0xFF2A1800),
    background = Color(0xFF0D0C0B),         // sicak siyaha yakin
    onBackground = Color(0xFFEDE7E1),
    surface = Color(0xFF0D0C0B),
    onSurface = Color(0xFFEDE7E1),
    surfaceVariant = Color(0xFF2A2623),
    onSurfaceVariant = Color(0xFFA9A097),
    surfaceContainerLowest = Color(0xFF080707),
    surfaceContainerLow = Color(0xFF141210),
    surfaceContainer = Color(0xFF1A1715),   // belirgin parlaklik adimlari
    surfaceContainerHigh = Color(0xFF23201D),
    surfaceContainerHighest = Color(0xFF2E2A26),
    outline = Color(0xFF6F6760),
    outlineVariant = Color(0xFF34302C),
    error = Color(0xFFFF7A70),
)

/** Material rollerinin karsilamadigi renkler. */
@Immutable
data class ExtraColors(
    val live: Color,
    val online: Color,
    val warning: Color,
    val scrim: Color,             // kucuk resim ustundeki etiket zemini
    val glow: Brush,              // ekranin ustundeki sicak isik
)

private val Extra = ExtraColors(
    live = Color(0xFFFFB547),
    online = Color(0xFF6FD39B),
    warning = Color(0xFFFFB547),
    scrim = Color(0xD9000000),
    glow = Brush.verticalGradient(listOf(Color(0x33FF6B5E), Color(0x0DFF6B5E), Color.Transparent)),
)

val LocalExtra = staticCompositionLocalOf { Extra }

object PiCast {
    val extra: ExtraColors
        @Composable get() = LocalExtra.current
}

/** Sure / sayac gibi degisen sayilar kipirdamasin. */
val Tabular = TextStyle(fontFeatureSettings = "tnum")

private val AppType = Typography(
    displaySmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, lineHeight = 38.sp, letterSpacing = (-0.8).sp),
    headlineMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = (-0.6).sp),
    headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 27.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 25.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = TextFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 21.sp),
    titleSmall = TextStyle(fontFamily = TextFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = TextFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = TextFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = TextFamily, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = TextFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = TextFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    // Ust baslik (eyebrow): kucuk, aralikli, buyuk harf
    labelSmall = TextStyle(fontFamily = TextFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 1.2.sp),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),     // sure / CANLI etiketleri: keskin
    small = RoundedCornerShape(10.dp),         // cipler, kucuk resimler (kompakt)
    medium = RoundedCornerShape(16.dp),        // video kartlari
    large = RoundedCornerShape(26.dp),         // kahraman kart, sayfalar
    extraLarge = RoundedCornerShape(32.dp),    // arama kutusu, alt cubuk
)

@Composable
fun PiCastTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalExtra provides Extra) {
        MaterialTheme(colorScheme = Colors, typography = AppType, shapes = AppShapes, content = content)
    }
}
