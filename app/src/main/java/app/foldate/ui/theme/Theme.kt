// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.foldate.fit.FitVerdict

private val LightColors = lightColorScheme(
    primary = Color(0xFF006A7A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB4ECF5),
    onPrimaryContainer = Color(0xFF001F25),
    secondary = Color(0xFF4A6268),
    secondaryContainer = Color(0xFFCDE7EE),
    onSecondaryContainer = Color(0xFF051F24),
    tertiary = Color(0xFF5A5C7E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4FD8EB),
    onPrimary = Color(0xFF00363F),
    primaryContainer = Color(0xFF004F5B),
    onPrimaryContainer = Color(0xFFB4ECF5),
    secondary = Color(0xFFB1CBD2),
    secondaryContainer = Color(0xFF334A50),
    onSecondaryContainer = Color(0xFFCDE7EE),
    tertiary = Color(0xFFC3C3EB),
)

@Composable
fun FoldateTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
}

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
