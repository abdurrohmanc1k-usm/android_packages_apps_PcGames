package org.lineageos.pcgames.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.lineageos.pcgames.CardArt
import org.lineageos.pcgames.HubViewModel
import org.lineageos.pcgames.core.Game

private val CARD_SHAPE = RoundedCornerShape(16.dp)
val CARD_WIDTH = 248.dp
val CARD_HEIGHT = 140.dp
private const val FOCUSED_SCALE = 1.08f

/**
 * One game: its cover with its name over the bottom edge. The focused card grows a little and gets a light
 * frame, which is all the D-pad needs to show where it is.
 */
@Composable
fun GameCard(game: Game, model: HubViewModel, onFocused: (Game) -> Unit, onOpen: (Game) -> Unit, modifier: Modifier = Modifier) {
    var art by remember(game.key) { mutableStateOf<CardArt?>(null) }
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) FOCUSED_SCALE else 1f, label = "card scale")
    LaunchedEffect(game.key) { art = model.artOf(game) }
    Box(
        modifier
            .size(CARD_WIDTH, CARD_HEIGHT)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused(game)
            }
            .clip(CARD_SHAPE)
            .border(if (isFocused) 3.dp else 0.dp, if (isFocused) HubColors.text else Color.Transparent, CARD_SHAPE)
            .clickable { onOpen(game) },
    ) {
        Cover(art)
        Box(
            Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                game.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = HubColors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The app's banner when it has one; else a cover made from its icon's colors, with the icon on a glow. */
@Composable
private fun Cover(art: CardArt?) {
    val banner = art?.art?.banner
    if (banner != null) {
        Image(banner.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        return
    }
    val colors = art?.colors
    val base = colors?.let { Color(it.base) } ?: HubColors.panel
    val glow = colors?.let { Color(it.glow) } ?: HubColors.panel
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(glow.copy(alpha = 0.75f), base), radius = 420f)),
        contentAlignment = Alignment.Center,
    ) {
        art?.art?.icon?.let { Image(it.asImageBitmap(), null, Modifier.size(76.dp).padding(bottom = 18.dp)) }
    }
}
