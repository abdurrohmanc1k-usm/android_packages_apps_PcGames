package org.lineageos.pcgames.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The hub is always dark: it is made to be looked at from the couch, with the games' art in front. */
object HubColors {
    val night = Color(0xFF0B0D12)
    val panel = Color(0xFF161A22)
    val ember = Color(0xFFFF8A3D)
    val tide = Color(0xFF3DD6C6)
    val text = Color(0xFFF2F4F8)
    val muted = Color(0xFF9AA3B2)
}

private val SCHEME = darkColorScheme(
    primary = HubColors.ember,
    onPrimary = HubColors.night,
    secondary = HubColors.tide,
    onSecondary = HubColors.night,
    background = HubColors.night,
    onBackground = HubColors.text,
    surface = HubColors.panel,
    onSurface = HubColors.text,
    onSurfaceVariant = HubColors.muted,
)

@Composable
fun GamesTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SCHEME, content = content)
}
