package org.lineageos.pcgames.ui

import android.app.Activity
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.lineageos.pcgames.CardArt
import org.lineageos.pcgames.GameAction
import org.lineageos.pcgames.GameActions
import org.lineageos.pcgames.HubViewModel
import org.lineageos.pcgames.Page
import org.lineageos.pcgames.R
import org.lineageos.pcgames.core.Game
import org.lineageos.pcgames.core.GameSource
import org.lineageos.pcgames.core.Shelf
import org.lineageos.pcui.scroll.desktopScroll

private val SHELF_TITLES = mapOf(GameSource.ANDROID to R.string.shelf_android, GameSource.LINUX to R.string.shelf_linux)

/**
 * The games: the focused one large at the top over its own art, blurred, and the shelves below, one per
 * source. A opens the game, X its options, Y the search, B closes what is open. The activity turns the
 * controller's A and B into the confirm and back keys, so the D-pad, a mouse and touch all work the same.
 */
@Composable
fun GamesPage(model: HubViewModel) {
    val activity = LocalContext.current as Activity
    val shelves by model.shelves.collectAsState()
    val query by model.query.collectAsState()
    var focused by remember { mutableStateOf<Game?>(null) }
    var optionsFor by remember { mutableStateOf<Game?>(null) }
    var isSearching by remember { mutableStateOf(false) }
    val play = { game: Game -> GameActions.run(activity, game, GameAction.PLAY) }

    BackHandler(enabled = optionsFor != null) { optionsFor = null }
    BackHandler(enabled = optionsFor == null && isSearching) {
        isSearching = false
        model.setQuery("")
    }

    val buttons: Map<Int, () -> Unit> = mapOf(
        KeyEvent.KEYCODE_BUTTON_X to { optionsFor = focused },
        KeyEvent.KEYCODE_BUTTON_Y to { isSearching = true },
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(HubColors.night)
            .onPreviewKeyEvent { event ->
                val press = buttons[event.nativeKeyEvent.keyCode]?.takeIf { optionsFor == null && !isSearching }
                    ?: return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) press()
                true
            },
    ) {
        Backdrop(focused, model)
        Column(Modifier.fillMaxSize()) {
            TopBar(model)
            Hero(focused)
            if (isSearching) SearchBar(query, model::setQuery, onDone = { isSearching = false })
            Library(shelves, query, model, onFocused = { focused = it }, onOpen = play)
        }
        optionsFor?.let { game ->
            OptionsPanel(game, onAction = { action ->
                optionsFor = null
                GameActions.run(activity, game, action)
            })
        }
    }
}

@Composable
private fun Backdrop(focused: Game?, model: HubViewModel) {
    var art by remember { mutableStateOf<CardArt?>(null) }
    LaunchedEffect(focused?.key) { art = focused?.let { model.artOf(it) } }
    Crossfade(targetState = art, label = "backdrop") { shown ->
        val picture = shown?.art?.banner ?: shown?.art?.icon
        Box(Modifier.fillMaxSize()) {
            picture?.let {
                Image(
                    it.asImageBitmap(), null,
                    Modifier.fillMaxSize().blur(56.dp).alpha(0.5f),
                    contentScale = ContentScale.Crop,
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0x660B0D12), HubColors.night), startY = 200f)),
            )
        }
    }
}

@Composable
private fun TopBar(model: HubViewModel) {
    Row(
        Modifier.fillMaxWidth().padding(start = 56.dp, end = 40.dp, top = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = HubColors.text)
        Spacer(Modifier.weight(1f))
        HudChip(onOpen = { model.show(Page.HUD) })
        Spacer(Modifier.width(12.dp))
        ReplayChip(onOpen = { model.show(Page.REPLAY) })
    }
}

@Composable
private fun Hero(focused: Game?) {
    Column(Modifier.padding(start = 56.dp, top = 48.dp, bottom = 24.dp).height(150.dp)) {
        focused ?: return@Column
        Text(
            focused.label,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = HubColors.text,
            maxLines = 1,
        )
        Text(sourceLine(focused), style = MaterialTheme.typography.titleMedium, color = HubColors.muted)
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            ButtonHint("A", R.string.action_play)
            ButtonHint("X", R.string.hint_options)
            ButtonHint("Y", R.string.hint_search)
        }
    }
}

@Composable
private fun sourceLine(game: Game): String = when (game.source) {
    GameSource.ANDROID -> stringResource(R.string.source_android)
    GameSource.LINUX -> stringResource(R.string.source_linux, game.detail)
}

@Composable
private fun ButtonHint(button: String, label: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(HubColors.text), contentAlignment = Alignment.Center) {
            Text(button, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = HubColors.night)
        }
        Spacer(Modifier.width(8.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = HubColors.text)
    }
}

@Composable
private fun Library(shelves: List<Shelf>?, query: String, model: HubViewModel, onFocused: (Game) -> Unit, onOpen: (Game) -> Unit) {
    shelves ?: return
    if (shelves.isEmpty()) return EmptyLibrary(query)
    val first = remember { FocusRequester() }
    var hasFocused by remember { mutableStateOf(false) }
    LaunchedEffect(shelves) {
        if (hasFocused) return@LaunchedEffect
        hasFocused = runCatching { first.requestFocus() }.isSuccess
    }
    val shelfList = rememberLazyListState()
    LazyColumn(Modifier.desktopScroll(shelfList), state = shelfList, contentPadding = PaddingValues(bottom = 48.dp)) {
        items(shelves, key = { it.source }) { shelf ->
            Text(
                stringResource(SHELF_TITLES.getValue(shelf.source)),
                style = MaterialTheme.typography.titleLarge,
                color = HubColors.text,
                modifier = Modifier.padding(start = 56.dp, top = 12.dp),
            )
            val gameRow = rememberLazyListState()
            LazyRow(
                modifier = Modifier.desktopScroll(gameRow, Orientation.Horizontal),
                state = gameRow,
                contentPadding = PaddingValues(horizontal = 56.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                items(shelf.games, key = { it.key }) { game ->
                    val isFirst = shelf == shelves.first() && game == shelf.games.first()
                    GameCard(
                        game, model, onFocused, onOpen,
                        if (isFirst) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibrary(query: String) {
    val text = if (query.isBlank()) stringResource(R.string.empty_library) else stringResource(R.string.empty_search, query)
    Text(text, style = MaterialTheme.typography.titleMedium, color = HubColors.muted, modifier = Modifier.padding(start = 56.dp, top = 24.dp))
}
