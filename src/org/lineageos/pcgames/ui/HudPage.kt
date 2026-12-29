package org.lineageos.pcgames.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.lineageos.pcgames.HubViewModel
import org.lineageos.pcgames.Page
import org.lineageos.pcgames.R
import org.lineageos.pcgames.core.HudDetail
import org.lineageos.pcgames.core.HudPosition
import org.lineageos.pcgames.core.HudScope
import org.lineageos.pcgames.core.HudSize
import org.lineageos.pcgames.hud.HudState

private val SCOPE_LABELS = mapOf(HudScope.GAMES to R.string.hud_scope_games, HudScope.EVERY_APP to R.string.hud_scope_every_app)

private val POSITION_LABELS = mapOf(
    HudPosition.TOP_LEFT to R.string.hud_position_top_left,
    HudPosition.TOP_RIGHT to R.string.hud_position_top_right,
    HudPosition.BOTTOM_LEFT to R.string.hud_position_bottom_left,
    HudPosition.BOTTOM_RIGHT to R.string.hud_position_bottom_right,
)

private val SIZE_LABELS = mapOf(HudSize.SMALL to R.string.hud_size_small, HudSize.MEDIUM to R.string.hud_size_medium, HudSize.LARGE to R.string.hud_size_large)

private val DETAIL_LABELS = mapOf(HudDetail.FPS to R.string.hud_detail_fps, HudDetail.COMPACT to R.string.hud_detail_compact, HudDetail.FULL to R.string.hud_detail_full)

/** The chip at the top of the games: whether the performance overlay is on, and the way to its page. */
@Composable
fun HudChip(onOpen: () -> Unit) {
    val context = LocalContext.current
    val isOn by HudState.enabled(context).collectAsState()
    StatusChip(isOn == true, stringResource(if (isOn == true) R.string.hud_chip_on else R.string.hud_chip_off), onOpen)
}

/**
 * The performance overlay: turning it on and off, over which apps it shows, its corner, its text size and how much it
 * shows. A change applies at once while it runs. B goes back to the games.
 */
@Composable
fun HudPage(model: HubViewModel) {
    val context = LocalContext.current
    val isOn by HudState.enabled(context).collectAsState()
    val settings by HudState.settings(context).collectAsState()
    val first = remember { FocusRequester() }
    BackHandler { model.show(Page.GAMES) }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val current = settings ?: return

    Box(Modifier.fillMaxSize().background(HubColors.night)) {
        Column(
            Modifier.padding(horizontal = 56.dp, vertical = 40.dp).width(600.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.hud_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = HubColors.text)
            Text(stringResource(R.string.hud_summary), style = MaterialTheme.typography.bodyLarge, color = HubColors.muted)
            Spacer(Modifier.height(8.dp))
            OptionRow(
                stringResource(if (isOn == true) R.string.hud_turn_off else R.string.hud_turn_on),
                { HudState.setEnabled(context, isOn != true) },
                Modifier.focusRequester(first),
            )
            Choices(R.string.hud_scope, SCOPE_LABELS, current.scope) { HudState.setScope(context, it) }
            Text(stringResource(R.string.hud_scope_summary), style = MaterialTheme.typography.bodyMedium, color = HubColors.muted)
            Choices(R.string.hud_position, POSITION_LABELS, current.position) { HudState.setPosition(context, it) }
            Choices(R.string.hud_size, SIZE_LABELS, current.size) { HudState.setSize(context, it) }
            Choices(R.string.hud_detail, DETAIL_LABELS, current.detail) { HudState.setDetail(context, it) }
        }
    }
}

/** A titled group of choices, the chosen one outlined. */
@Composable
private fun <T> Choices(title: Int, labels: Map<T, Int>, chosen: T, onChoose: (T) -> Unit) {
    Spacer(Modifier.height(8.dp))
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = HubColors.text)
    labels.forEach { (choice, label) ->
        OptionRow(stringResource(label), { onChoose(choice) }, isSelected = choice == chosen)
    }
}
