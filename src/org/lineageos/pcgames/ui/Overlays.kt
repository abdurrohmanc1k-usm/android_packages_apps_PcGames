package org.lineageos.pcgames.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import org.lineageos.pcgames.GameAction
import org.lineageos.pcgames.GameActions
import org.lineageos.pcgames.core.Game

/** The search: it filters the shelves while typing; Enter keeps the filter and goes back to the games. */
@Composable
fun SearchBar(query: String, onQuery: (String) -> Unit, onDone: () -> Unit) {
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        placeholder = { Text(stringResource(org.lineageos.pcgames.R.string.search_hint)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }),
        modifier = Modifier.padding(horizontal = 56.dp).width(520.dp).focusRequester(field),
    )
}

/** A game's options, in a panel on the right: the first one has the focus, A runs it, B closes the panel. */
@Composable
fun OptionsPanel(game: Game, onAction: (GameAction) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(game.key) { runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.fillMaxHeight().width(380.dp).background(HubColors.panel).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(game.label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = HubColors.text)
            GameActions.actionsOf(game).forEachIndexed { index, action ->
                OptionRow(stringResource(action.label), { onAction(action) }, if (index == 0) Modifier.focusRequester(first) else Modifier)
            }
        }
    }
}

/** A row that shows its focus with the accent color, for lists walked with the D-pad. */
@Composable
fun OptionRow(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, isSelected: Boolean = false) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .clip(shape)
            .background(if (isFocused) HubColors.ember else Color(0x14FFFFFF))
            .border(if (isSelected && !isFocused) 2.dp else 0.dp, if (isSelected) HubColors.tide else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = if (isFocused) HubColors.night else HubColors.text)
    }
}

/** A chip at the top of the games: a dot lit while the feature runs, its state, and the way to its page. */
@Composable
fun StatusChip(isOn: Boolean, text: String, onOpen: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(HubColors.panel)
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (isOn) HubColors.ember else HubColors.muted))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = HubColors.text)
    }
}
