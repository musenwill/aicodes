package io.github.musenwill.calc24.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Primary blue matches the launcher icon background (promote.md 5.6).
private val Blue = Color(0xFF1976D2)
private val BlueLight = Color(0xFF9ECBFF)
private val OnBlueLight = Color(0xFF003356)

private val LightColors = lightColorScheme(primary = Blue, onPrimary = Color.White)
private val DarkColors = darkColorScheme(primary = BlueLight, onPrimary = OnBlueLight)

/** Material 3 with the icon blue as primary color; everything else is the default palette. */
@Composable
fun Calc24Theme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
}
