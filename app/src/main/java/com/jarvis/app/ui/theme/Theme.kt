package com.jarvis.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

data class JColors(
    val bg: Color,
    val bg2: Color,
    val card: Color,
    val card2: Color,
    val accent: Color,
    val accent2: Color,
    val text: Color,
    val muted: Color,
    val ok: Color,
    val warn: Color,
    val bad: Color,
    val line: Color,
    val onAccent: Color,
    val dark: Boolean
)

val JarvisBg = Color(0xFF061018)
val JarvisBg2 = Color(0xFF0A1824)
val JarvisCard = Color(0xFF102233)
val JarvisCard2 = Color(0xFF163044)
val JarvisNeon = Color(0xFF3EE0FF)
val JarvisBlue = Color(0xFF6AA8FF)
val JarvisText = Color(0xFFE7F6FF)
val JarvisMuted = Color(0xFF8EABC0)
val JarvisOk = Color(0xFF3DFFC4)
val JarvisWarn = Color(0xFFFFC857)
val JarvisBad = Color(0xFFFF5D73)
val JarvisLine = Color(0xFF1E3C52)

fun arcColors() = JColors(
    bg = JarvisBg,
    bg2 = JarvisBg2,
    card = JarvisCard,
    card2 = JarvisCard2,
    accent = JarvisNeon,
    accent2 = JarvisBlue,
    text = JarvisText,
    muted = JarvisMuted,
    ok = JarvisOk,
    warn = JarvisWarn,
    bad = JarvisBad,
    line = JarvisLine,
    onAccent = Color(0xFF04141C),
    dark = true
)

fun starkColors() = JColors(
    bg = Color(0xFF14080B),
    bg2 = Color(0xFF1C0C10),
    card = Color(0xFF2A1218),
    card2 = Color(0xFF3A1820),
    accent = Color(0xFFE5394A),
    accent2 = Color(0xFFE6C27A),
    text = Color(0xFFFFF4F2),
    muted = Color(0xFFC9A3A8),
    ok = Color(0xFF7DFFB3),
    warn = Color(0xFFFFD36A),
    bad = Color(0xFFFF8A80),
    line = Color(0xFF5A2A32),
    onAccent = Color(0xFF1A0508),
    dark = true
)

fun matrixColors() = JColors(
    bg = Color(0xFF000000),
    bg2 = Color(0xFF001206),
    card = Color(0xFF04150C),
    card2 = Color(0xFF082414),
    accent = Color(0xFF39FF6A),
    accent2 = Color(0xFF1FA84A),
    text = Color(0xFFD8FFE4),
    muted = Color(0xFF6FBF86),
    ok = Color(0xFF39FF6A),
    warn = Color(0xFFD6FF4A),
    bad = Color(0xFFFF5A5A),
    line = Color(0xFF134D24),
    onAccent = Color(0xFF001205),
    dark = true
)

fun neonNightColors() = JColors(
    bg = Color(0xFF120816),
    bg2 = Color(0xFF1A0C22),
    card = Color(0xFF261433),
    card2 = Color(0xFF331A44),
    accent = Color(0xFFE85DFF),
    accent2 = Color(0xFFFF4FA3),
    text = Color(0xFFF8E9FF),
    muted = Color(0xFFC3A0D4),
    ok = Color(0xFF7DFFC4),
    warn = Color(0xFFFFC857),
    bad = Color(0xFFFF6B8A),
    line = Color(0xFF4A2860),
    onAccent = Color(0xFF1A0618),
    dark = true
)

fun amoledColors() = JColors(
    bg = Color(0xFF000000),
    bg2 = Color(0xFF000000),
    card = Color(0xFF0C0C0C),
    card2 = Color(0xFF161616),
    accent = Color(0xFF3EE0FF),
    accent2 = Color(0xFF9AA4AD),
    text = Color(0xFFF2F2F2),
    muted = Color(0xFF8A8A8A),
    ok = Color(0xFF3DFFC4),
    warn = Color(0xFFFFC857),
    bad = Color(0xFFFF5D73),
    line = Color(0xFF2A2A2A),
    onAccent = Color(0xFF001018),
    dark = true
)

fun dayColors() = JColors(
    bg = Color(0xFFF3F6FA),
    bg2 = Color(0xFFE7EEF5),
    card = Color(0xFFFFFFFF),
    card2 = Color(0xFFE3F4F8),
    accent = Color(0xFF007C99),
    accent2 = Color(0xFF2458C5),
    text = Color(0xFF12202B),
    muted = Color(0xFF5C7080),
    ok = Color(0xFF0E8A55),
    warn = Color(0xFF9A6B00),
    bad = Color(0xFFC62828),
    line = Color(0xFFD3DEE8),
    onAccent = Color.White,
    dark = false
)

fun paletteById(id: String): JColors = when (id) {
    "stark" -> starkColors()
    "matrix" -> matrixColors()
    "neon" -> neonNightColors()
    "amoled" -> amoledColors()
    "day" -> dayColors()
    else -> arcColors()
}

fun withAccent(base: JColors, accent: Color?): JColors {
    if (accent == null) return base
    return base.copy(accent = accent)
}

private fun schemeOf(c: JColors): ColorScheme {
    val builder = if (c.dark) {
        darkColorScheme(
            primary = c.accent,
            onPrimary = c.onAccent,
            secondary = c.accent2,
            onSecondary = c.onAccent,
            background = c.bg,
            onBackground = c.text,
            surface = c.card,
            onSurface = c.text,
            surfaceVariant = c.card2,
            onSurfaceVariant = c.muted,
            error = c.bad,
            onError = Color.White,
            outline = c.line
        )
    } else {
        lightColorScheme(
            primary = c.accent,
            onPrimary = c.onAccent,
            secondary = c.accent2,
            onSecondary = Color.White,
            background = c.bg,
            onBackground = c.text,
            surface = c.card,
            onSurface = c.text,
            surfaceVariant = c.card2,
            onSurfaceVariant = c.muted,
            error = c.bad,
            onError = Color.White,
            outline = c.line
        )
    }
    return builder
}

private fun fromDynamic(s: ColorScheme, dark: Boolean) = JColors(
    bg = s.background,
    bg2 = s.surface,
    card = s.surfaceVariant,
    card2 = s.secondaryContainer,
    accent = s.primary,
    accent2 = s.secondary,
    text = s.onBackground,
    muted = s.onSurfaceVariant,
    ok = if (dark) Color(0xFF3DFFC4) else Color(0xFF0E8A55),
    warn = if (dark) Color(0xFFFFC857) else Color(0xFF9A6B00),
    bad = s.error,
    line = s.outline,
    onAccent = s.onPrimary,
    dark = dark
)

val LocalJColors = staticCompositionLocalOf { arcColors() }
val LocalSurface = staticCompositionLocalOf { "solid" }

@Composable
fun J(): JColors = LocalJColors.current

@Composable
fun surfaceId(): String = LocalSurface.current

private fun typeFor(c: JColors) = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Light, fontSize = 28.sp, letterSpacing = 6.sp, color = c.accent),
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 18.sp, color = c.text),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, color = c.text),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, color = c.text),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = c.muted),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.text)
)

@Composable

fun appTypography(fontStyle: Int, base: Typography = Typography()): Typography {
    if (fontStyle == 0) return base
    val ctx = androidx.compose.ui.platform.LocalContext.current
    @Suppress("UNUSED_VARIABLE")
    val fontVersion = com.jarvis.app.ui.dotify.JarvisFonts.version // пересборка при смене/импорте .ttf
    val family = when (fontStyle) {
        1 -> FontFamily.Monospace
        2 -> com.jarvis.app.ui.dotify.JarvisFonts.pixelFamily(ctx)
        3 -> FontFamily.Serif
        else -> FontFamily.Default
    }
    val ls = if (fontStyle == 2) 0.2.sp else 0.sp
    return Typography(
        displayLarge = base.displayLarge.copy(fontFamily = family, letterSpacing = ls),
        displayMedium = base.displayMedium.copy(fontFamily = family, letterSpacing = ls),
        displaySmall = base.displaySmall.copy(fontFamily = family, letterSpacing = ls),
        headlineLarge = base.headlineLarge.copy(fontFamily = family, letterSpacing = ls),
        headlineMedium = base.headlineMedium.copy(fontFamily = family, letterSpacing = ls),
        headlineSmall = base.headlineSmall.copy(fontFamily = family, letterSpacing = ls),
        titleLarge = base.titleLarge.copy(fontFamily = family, letterSpacing = ls),
        titleMedium = base.titleMedium.copy(fontFamily = family, letterSpacing = ls),
        titleSmall = base.titleSmall.copy(fontFamily = family, letterSpacing = ls),
        bodyLarge = base.bodyLarge.copy(fontFamily = family, letterSpacing = ls),
        bodyMedium = base.bodyMedium.copy(fontFamily = family, letterSpacing = ls),
        bodySmall = base.bodySmall.copy(fontFamily = family, letterSpacing = ls),
        labelLarge = base.labelLarge.copy(fontFamily = family, letterSpacing = ls),
        labelMedium = base.labelMedium.copy(fontFamily = family, letterSpacing = ls),
        labelSmall = base.labelSmall.copy(fontFamily = family, letterSpacing = ls)
    )
}

@Composable
fun JarvisTheme(
    look: String,
    accentArgb: Int,
    surface: String = "solid",
    fontStyle: Int = 0,
    content: @Composable () -> Unit
) {
    val override = if (accentArgb == 0) null else Color(accentArgb)
    val dynamic = look == "you" && Build.VERSION.SDK_INT >= 31
    val darkSystem = isSystemInDarkTheme()
    val colors = if (dynamic) {
        val ctx = LocalContext.current
        val scheme = if (darkSystem) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        withAccent(fromDynamic(scheme, darkSystem), override)
    } else {
        withAccent(paletteById(look), override)
    }
    val scheme = schemeOf(colors).let { base ->
        when (surface) {
            "glass" -> base.copy(
                surface = colors.card.copy(alpha = 0.58f),
                surfaceVariant = colors.card2.copy(alpha = 0.42f),
                outline = if (colors.dark) Color.White.copy(alpha = 0.22f) else Color(0xFF12202B).copy(alpha = 0.18f)
            )
            "neon" -> base.copy(
                surface = colors.bg,
                outline = colors.accent
            )
            else -> base
        }
    }
    CompositionLocalProvider(LocalJColors provides colors, LocalSurface provides surface) {
        MaterialTheme(
            colorScheme = scheme,
            typography = appTypography(fontStyle, typeFor(colors)),
            content = content
        )
    }
}

fun Color.pack(): Int = toArgb()
