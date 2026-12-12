// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.foldate.fit.FitVerdict

/*
 * Foldate's look: quiet, cool neutrals with one indigo accent and a glass cyan beside it. Pages are a soft grey
 * (near-black in the dark) and settings sit on them in rounded white (charcoal) groups, so the eye goes to what
 * you can change. The same accent marks everything you can tap.
 */

private val LightColors = lightColorScheme(
    primary = Color(0xFF3B4CE0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE1E4FF),
    onPrimaryContainer = Color(0xFF0E1564),
    inversePrimary = Color(0xFFB4BCFF),
    secondary = Color(0xFF5A5E78),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE3E4F4),
    onSecondaryContainer = Color(0xFF181B30),
    tertiary = Color(0xFF00788C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCBF0F8),
    onTertiaryContainer = Color(0xFF002E37),
    error = Color(0xFFC0263D),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDADC),
    onErrorContainer = Color(0xFF40000D),
    background = Color(0xFFF2F3F7),
    onBackground = Color(0xFF121319),
    surface = Color(0xFFF2F3F7),
    onSurface = Color(0xFF121319),
    surfaceVariant = Color(0xFFE2E3EC),
    onSurfaceVariant = Color(0xFF5B5E6F),
    surfaceTint = Color(0xFF3B4CE0),
    inverseSurface = Color(0xFF2B2D35),
    inverseOnSurface = Color(0xFFF0F0F6),
    outline = Color(0xFFB9BBC9),
    outlineVariant = Color(0xFFE0E1E9),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE4E5EB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF7F8FB),
    surfaceContainerHigh = Color(0xFFEBECF2),
    surfaceContainerHighest = Color(0xFFE3E4EC),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFAFB8FF),
    onPrimary = Color(0xFF17207A),
    primaryContainer = Color(0xFF2A37B4),
    onPrimaryContainer = Color(0xFFE1E4FF),
    inversePrimary = Color(0xFF3B4CE0),
    secondary = Color(0xFFC3C5DD),
    onSecondary = Color(0xFF2C2F45),
    secondaryContainer = Color(0xFF2E3149),
    onSecondaryContainer = Color(0xFFE3E4F4),
    tertiary = Color(0xFF72D8EB),
    onTertiary = Color(0xFF00363F),
    tertiaryContainer = Color(0xFF004F5C),
    onTertiaryContainer = Color(0xFFCBF0F8),
    error = Color(0xFFFFB2B8),
    onError = Color(0xFF670019),
    errorContainer = Color(0xFF8E1129),
    onErrorContainer = Color(0xFFFFDADC),
    background = Color(0xFF0B0C10),
    onBackground = Color(0xFFE6E7EE),
    surface = Color(0xFF0B0C10),
    onSurface = Color(0xFFE6E7EE),
    surfaceVariant = Color(0xFF2A2C36),
    onSurfaceVariant = Color(0xFFA4A7B9),
    surfaceTint = Color(0xFFAFB8FF),
    inverseSurface = Color(0xFFE6E7EE),
    inverseOnSurface = Color(0xFF1B1C22),
    outline = Color(0xFF4A4D5D),
    outlineVariant = Color(0xFF262833),
    surfaceBright = Color(0xFF2A2C35),
    surfaceDim = Color(0xFF0B0C10),
    surfaceContainerLowest = Color(0xFF07080B),
    surfaceContainerLow = Color(0xFF16171E),
    surfaceContainer = Color(0xFF121319),
    surfaceContainerHigh = Color(0xFF20222B),
    surfaceContainerHighest = Color(0xFF2A2C36),
)

private val Base = Typography()

/** The system font, set tighter and a little heavier at the top, as premium apps do. */
private val FoldateType = Typography(
    displaySmall = Base.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em),
    headlineLarge = Base.headlineLarge.copy(fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.025).em),
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.015).em),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, letterSpacing = 0.sp),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    bodyLarge = Base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
    bodyMedium = Base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
    bodySmall = Base.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    labelMedium = Base.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.02.em),
    labelSmall = Base.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.04.em),
)

private val FoldateShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun FoldateTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = FoldateType,
        shapes = FoldateShapes,
        content = content,
    )
}

/** The brand gradient: indigo into glass cyan. For the app mark and the one hero surface on each page. */
fun brandBrush(dark: Boolean): Brush = Brush.linearGradient(
    if (dark) listOf(Color(0xFF3240C8), Color(0xFF14798C)) else listOf(Color(0xFF4353F0), Color(0xFF1597B0)),
)

/** Small caps-style section label. */
val SectionLabel: TextStyle
    @Composable get() = MaterialTheme.typography.labelMedium

/** Teal = fits, claret = boxed in. Same pair as the research charts. Always paired with a text label. */
@Composable
fun verdictColor(v: FitVerdict): Color {
    val dark = isSystemInDarkTheme()
    return when (v) {
        FitVerdict.FILLS -> if (dark) Color(0xFF14A5B8) else Color(0xFF007A90)
        FitVerdict.LIKELY_BOXED -> if (dark) Color(0xFFE0607F) else Color(0xFF990F3D)
        FitVerdict.MAY_BE_BOXED -> if (dark) Color(0xFFE2B45A) else Color(0xFF8A5A00)
        FitVerdict.PROBABLY_FILLS -> MaterialTheme.colorScheme.outline
        FitVerdict.GAME -> MaterialTheme.colorScheme.tertiary
    }
}
